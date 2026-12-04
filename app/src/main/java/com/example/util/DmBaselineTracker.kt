package com.example.util

import com.example.data.remote.DmSharedPostMessage
import com.example.domain.model.PairedDmPartner
import org.json.JSONArray
import org.json.JSONObject

data class DmBaselineState(
    val initialized: Boolean = false,
    val webInitialized: Boolean = false,
    val sequence: Long = 0L,
    val seenRestIds: List<String> = emptyList(),
    val webDomTail: List<String> = emptyList(),
)

data class DmDeltaResult(
    val updatedPartner: PairedDmPartner,
    val newPostsToEnqueue: List<DmSharedPostMessage>,
)

object DmBaselineTracker {

    private const val MAX_REST_IDS = 150
    private const val MAX_DOM_TAIL = 60
    private const val VERIFY_TIME_GRACE_MILLIS = 2_000L

    fun isPreApprovalTaggedItem(dmItemId: String): Boolean {
        return dmItemId.startsWith("webdm_pre_")
    }

    fun parse(raw: String): DmBaselineState {
        if (raw.isBlank()) return DmBaselineState()
        return runCatching {
            val obj = JSONObject(raw)
            val restArr = obj.optJSONArray("rest") ?: JSONArray()
            val tailArr = obj.optJSONArray("tail") ?: JSONArray()
            val initFlag = obj.optBoolean("init", false)
            val tailList = buildList {
                for (i in 0 until tailArr.length()) {
                    val v = tailArr.optString(i)
                    if (v.isNotBlank()) add(v)
                }
            }
            DmBaselineState(
                initialized = initFlag,
                // Backwards compatibility: if older saved state already had webDomTail entries, webInitialized = true
                webInitialized = obj.optBoolean("winit", tailList.isNotEmpty() || initFlag),
                sequence = obj.optLong("seq", 0L),
                seenRestIds = buildList {
                    for (i in 0 until restArr.length()) {
                        val v = restArr.optString(i)
                        if (v.isNotBlank()) add(v)
                    }
                },
                webDomTail = tailList,
            )
        }.getOrDefault(DmBaselineState())
    }

    fun serialize(state: DmBaselineState): String {
        return JSONObject().apply {
            put("init", state.initialized)
            put("winit", state.webInitialized)
            put("seq", state.sequence)
            put("rest", JSONArray(state.seenRestIds.takeLast(MAX_REST_IDS)))
            put("tail", JSONArray(state.webDomTail.takeLast(MAX_DOM_TAIL)))
        }.toString()
    }

    /**
     * Snapshots all shared posts currently visible in a partner's DM thread at verification time
     * so pre-approval historical posts are NEVER enqueued afterwards.
     */
    fun captureBaseline(
        partner: PairedDmPartner,
        currentThreadPosts: List<DmSharedPostMessage>,
        scanSucceededForThread: Boolean,
        verifiedAtMillis: Long,
        webScanAttemptedForThread: Boolean = false,
    ): PairedDmPartner {
        val existing = parse(partner.baselinePostKeys)
        val restIds = LinkedHashSet<String>(existing.seenRestIds)
        val domStream = mutableListOf<String>()
        val gqlStream = mutableListOf<String>()

        currentThreadPosts.forEach { msg ->
            when {
                msg.dmItemId.startsWith("webdm_") -> domStream.add(msg.parsedUrl.shortcode)
                msg.dmItemId.startsWith("webgql_") -> gqlStream.add(msg.parsedUrl.shortcode)
                msg.dmItemId.isNotBlank() -> restIds.add(msg.dmItemId)
            }
        }

        val sawWebStream = domStream.isNotEmpty() || gqlStream.isNotEmpty() || webScanAttemptedForThread
        val activeTail = when {
            domStream.isNotEmpty() -> domStream.takeLast(MAX_DOM_TAIL)
            gqlStream.isNotEmpty() -> gqlStream.takeLast(MAX_DOM_TAIL)
            else -> existing.webDomTail.takeLast(MAX_DOM_TAIL)
        }

        val nextState = DmBaselineState(
            initialized = existing.initialized || scanSucceededForThread || currentThreadPosts.isNotEmpty(),
            webInitialized = existing.webInitialized || sawWebStream,
            sequence = existing.sequence,
            seenRestIds = restIds.toList().takeLast(MAX_REST_IDS),
            webDomTail = activeTail,
        )
        return partner.copy(
            isVerified = true,
            verifiedAtMillis = if (partner.verifiedAtMillis > 0L) partner.verifiedAtMillis else verifiedAtMillis,
            baselinePostKeys = serialize(nextState),
        )
    }

    /**
     * Extracts ONLY posts shared strictly after the partner's verification baseline and previous scan.
     */
    fun extractNewPostsForVerifiedPartner(
        partner: PairedDmPartner,
        currentThreadPosts: List<DmSharedPostMessage>,
        scanSucceededForThread: Boolean,
        approvalAnchorFound: Boolean = false,
        serverApprovalTsMillis: Long = 0L,
    ): DmDeltaResult {
        if (!partner.isVerified) {
            return DmDeltaResult(partner, emptyList())
        }

        val effectiveVerifiedAt = partner.verifiedAtMillis
        val effectiveApprovalCutoff = maxOf(
            if (effectiveVerifiedAt > 0L) effectiveVerifiedAt - VERIFY_TIME_GRACE_MILLIS else 0L,
            serverApprovalTsMillis,
        )
        val state = parse(partner.baselinePostKeys)
        val nextRest = LinkedHashSet<String>(state.seenRestIds)
        var nextSeq = state.sequence
        var nextInit = state.initialized
        var nextWebInit = state.webInitialized
        var nextTail = state.webDomTail

        val toEnqueue = mutableListOf<DmSharedPostMessage>()
        val restEnqueuedCounts = mutableMapOf<String, Int>()

        val restMsgs = mutableListOf<DmSharedPostMessage>()
        val webDomPreMsgs = mutableListOf<DmSharedPostMessage>()
        val webDomPostMsgs = mutableListOf<DmSharedPostMessage>()
        val webGqlMsgs = mutableListOf<DmSharedPostMessage>()

        currentThreadPosts.forEach { msg ->
            when {
                isPreApprovalTaggedItem(msg.dmItemId) -> webDomPreMsgs.add(msg)
                msg.dmItemId.startsWith("webdm_") -> webDomPostMsgs.add(msg)
                msg.dmItemId.startsWith("webgql_") -> webGqlMsgs.add(msg)
                msg.dmItemId.isNotBlank() -> restMsgs.add(msg)
            }
        }

        // 1. REST / GraphQL messages with genuine server item_id and timestampMicros
        for (msg in restMsgs.sortedBy { it.timestampMicros }) {
            val isAlreadySeen = msg.dmItemId in nextRest
            nextRest.add(msg.dmItemId)
            if (isAlreadySeen) continue

            val msgTsMillis = when {
                msg.timestampMicros > 1_000_000_000_000_000_000L -> msg.timestampMicros / 1_000_000L
                msg.timestampMicros > 1_000_000_000_000_000L -> msg.timestampMicros / 1000L
                msg.timestampMicros in 1_000_000_000L..9_999_999_999L -> msg.timestampMicros * 1000L
                else -> msg.timestampMicros
            }
            if (msgTsMillis <= 0L) {
                // Untimestamped REST/GraphQL payloads must NEVER be enqueued
                continue
            }
            if (effectiveApprovalCutoff > 0L) {
                if (msgTsMillis < effectiveApprovalCutoff) {
                    continue
                }
            } else if (!nextInit) {
                continue
            }
            toEnqueue.add(msg)
            val code = msg.parsedUrl.shortcode
            restEnqueuedCounts[code] = (restEnqueuedCounts[code] ?: 0) + 1
        }
        if (restMsgs.isNotEmpty() || scanSucceededForThread) {
            nextInit = true
        }

        // 2. WebView DOM messages
        // Pre-approval items detected chronologically before the approval bubble are ALWAYS absorbed as baseline.
        if (webDomPreMsgs.isNotEmpty() || webDomPostMsgs.isNotEmpty()) {
            val allDomCodes = (webDomPreMsgs + webDomPostMsgs).map { it.parsedUrl.shortcode }
            val hasTrustedApprovalSplit = approvalAnchorFound || webDomPreMsgs.isNotEmpty()
            if (!nextWebInit && !hasTrustedApprovalSplit) {
                // First time WebView sees this thread's DOM without an explicit confirmation bubble split:
                // snapshot all currently visible history as baseline so old posts are NEVER dumped.
                nextWebInit = true
                nextTail = allDomCodes.takeLast(MAX_DOM_TAIL)
            } else {
                val eligibleTail = if (hasTrustedApprovalSplit && nextTail.isEmpty()) {
                    webDomPreMsgs.map { it.parsedUrl.shortcode }.takeLast(MAX_DOM_TAIL)
                } else {
                    nextTail
                }
                val sourceForDiff = if (webDomPreMsgs.isNotEmpty()) {
                    webDomPreMsgs + webDomPostMsgs
                } else {
                    webDomPostMsgs
                }
                val newItems = diffStreamAfterTail(
                    previousTail = eligibleTail,
                    currentStream = sourceForDiff,
                    allowDisjointEnqueue = false,
                    disjointFallbackStream = emptyList(),
                    codeSelector = { it.parsedUrl.shortcode },
                ).filter { !isPreApprovalTaggedItem(it.dmItemId) }

                newItems.forEach { msg ->
                    val code = msg.parsedUrl.shortcode
                    val alreadyQueuedByRest = restEnqueuedCounts[code] ?: 0
                    if (alreadyQueuedByRest > 0) {
                        restEnqueuedCounts[code] = alreadyQueuedByRest - 1
                    } else {
                        nextSeq += 1L
                        val tid = msg.threadId.ifBlank { partner.threadId.ifBlank { "web_${partner.username}" } }
                        toEnqueue.add(
                            msg.copy(
                                dmItemId = "webdm_${tid}_seq${nextSeq}_${msg.parsedUrl.shortcode}",
                            ),
                        )
                    }
                }
                nextWebInit = true
                nextTail = allDomCodes.takeLast(MAX_DOM_TAIL)
            }
        } else if (webGqlMsgs.isNotEmpty()) {
            val currentCodes = webGqlMsgs.map { it.parsedUrl.shortcode }
            if (!nextWebInit) {
                nextWebInit = true
                nextTail = currentCodes.takeLast(MAX_DOM_TAIL)
            } else {
                val newItems = diffStreamAfterTail(
                    previousTail = nextTail,
                    currentStream = webGqlMsgs,
                    allowDisjointEnqueue = false,
                    codeSelector = { it.parsedUrl.shortcode },
                )
                newItems.forEach { msg ->
                    nextSeq += 1L
                    val tid = msg.threadId.ifBlank { partner.threadId.ifBlank { "web_${partner.username}" } }
                    toEnqueue.add(
                        msg.copy(
                            dmItemId = "webdm_${tid}_seq${nextSeq}_${msg.parsedUrl.shortcode}",
                        ),
                    )
                }
                nextTail = currentCodes.takeLast(MAX_DOM_TAIL)
            }
        } else if (!nextInit && scanSucceededForThread) {
            nextInit = true
        }

        val updatedState = DmBaselineState(
            initialized = nextInit,
            webInitialized = nextWebInit,
            sequence = nextSeq,
            seenRestIds = nextRest.toList().takeLast(MAX_REST_IDS),
            webDomTail = nextTail.takeLast(MAX_DOM_TAIL),
        )
        val serialized = serialize(updatedState)
        val updatedPartner = if (serialized != partner.baselinePostKeys) {
            partner.copy(baselinePostKeys = serialized)
        } else {
            partner
        }
        return DmDeltaResult(
            updatedPartner = updatedPartner,
            newPostsToEnqueue = toEnqueue,
        )
    }

    /**
     * Finds the longest suffix of [previousTail] that matches a contiguous prefix of [currentStream],
     * or aligns on the last known occurrence. Returns only elements strictly AFTER the aligned baseline.
     * When [previousTail] is completely disjoint from [currentStream], returns empty so historical posts
     * are NEVER dumped.
     */
    internal fun <T> diffStreamAfterTail(
        previousTail: List<String>,
        currentStream: List<T>,
        allowDisjointEnqueue: Boolean = false,
        disjointFallbackStream: List<T> = currentStream,
        codeSelector: (T) -> String,
    ): List<T> {
        if (currentStream.isEmpty()) return emptyList()
        if (previousTail.isEmpty()) return currentStream

        val currentCodes = currentStream.map(codeSelector)
        if (currentCodes == previousTail ||
            (currentCodes.size <= previousTail.size && previousTail.takeLast(currentCodes.size) == currentCodes)
        ) {
            return emptyList()
        }

        // Case 1: Longest suffix of previousTail matching prefix of currentCodes
        val maxPrefixOverlap = minOf(previousTail.size, currentCodes.size)
        for (overlap in maxPrefixOverlap downTo 1) {
            val tailSuffix = previousTail.subList(previousTail.size - overlap, previousTail.size)
            val currentPrefix = currentCodes.subList(0, overlap)
            if (tailSuffix == currentPrefix) {
                return currentStream.drop(overlap)
            }
        }

        // Case 2: previousTail appears inside currentCodes at some offset (window scrolled slightly)
        val maxSubOverlap = minOf(previousTail.size, currentCodes.size)
        for (len in maxSubOverlap downTo 1) {
            val tailSuffix = previousTail.subList(previousTail.size - len, previousTail.size)
            for (startIdx in currentCodes.size - len downTo 0) {
                if (currentCodes.subList(startIdx, startIdx + len) == tailSuffix) {
                    return currentStream.drop(startIdx + len)
                }
            }
        }

        // Case 3: Last known item alignment (try newest -> older items in previousTail)
        for (tailIdx in previousTail.indices.reversed()) {
            val knownCode = previousTail[tailIdx]
            val idx = currentCodes.lastIndexOf(knownCode)
            if (idx >= 0) {
                return currentStream.drop(idx + 1)
            }
        }

        // Disjoint window: re-anchor silently unless explicitly allowed
        return if (allowDisjointEnqueue) {
            disjointFallbackStream
        } else {
            emptyList()
        }
    }
}
