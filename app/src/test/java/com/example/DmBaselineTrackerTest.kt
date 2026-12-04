package com.example

import com.example.data.remote.DmSharedPostMessage
import com.example.domain.model.PairedDmPartner
import com.example.domain.model.ParsedInstagramUrl
import com.example.domain.model.RefreshIntervalUnit
import com.example.domain.model.RssRefreshConfig
import com.example.util.DmBaselineTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DmBaselineTrackerTest {

    private fun fakePost(
        shortcode: String,
        dmItemId: String,
        threadId: String = "th_1",
        timestampMicros: Long = 0L,
    ): DmSharedPostMessage {
        return DmSharedPostMessage(
            dmItemId = dmItemId,
            threadId = threadId,
            senderUserId = "1001",
            senderUsername = "partner_page",
            parsedUrl = ParsedInstagramUrl(
                postType = "p",
                shortcode = shortcode,
                mediaId = "media_$shortcode",
                canonicalPostUrl = "https://www.instagram.com/p/$shortcode/",
            ),
            textSnippet = "",
            timestampMicros = timestampMicros,
        )
    }

    private fun basePartner(): PairedDmPartner {
        return PairedDmPartner(
            userId = "1001",
            username = "partner_page",
            fullName = "Partner",
            profilePicUrl = "",
            pairingCode = "IC-123456",
            isVerified = false,
            dmSent = true,
            threadId = "th_1",
            lastSeenItemId = "",
            createdAtMillis = 1_700_000_000_000L,
        )
    }

    @Test
    fun preApprovalHistoricalPostsAreCapturedAsBaselineAndNeverQueued() {
        val verifiedAt = 1_700_000_100_000L
        val historical = listOf(
            fakePost("OLD_1", "webdm_th_1_pos0_OLD_1"),
            fakePost("OLD_2", "webdm_th_1_pos1_OLD_2"),
        )
        val verified = DmBaselineTracker.captureBaseline(
            partner = basePartner(),
            currentThreadPosts = historical,
            scanSucceededForThread = true,
            verifiedAtMillis = verifiedAt,
        )
        assertTrue(verified.isVerified)

        // Scanning again with only historical posts returns ZERO posts to queue
        val firstScan = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = verified,
            currentThreadPosts = historical,
            scanSucceededForThread = true,
        )
        assertTrue(firstScan.newPostsToEnqueue.isEmpty())

        // Sending a brand new post AFTER verification queues ONLY that new post
        val withNew = historical + listOf(fakePost("NEW_1", "webdm_th_1_pos2_NEW_1"))
        val secondScan = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = firstScan.updatedPartner,
            currentThreadPosts = withNew,
            scanSucceededForThread = true,
        )
        assertEquals(1, secondScan.newPostsToEnqueue.size)
        assertEquals("NEW_1", secondScan.newPostsToEnqueue[0].parsedUrl.shortcode)

        // Repeating the exact same shortcode again later creates a new queue entry with a unique seq ID
        val withRepeated = withNew + listOf(fakePost("NEW_1", "webdm_th_1_pos3_NEW_1"))
        val thirdScan = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = secondScan.updatedPartner,
            currentThreadPosts = withRepeated,
            scanSucceededForThread = true,
        )
        assertEquals(1, thirdScan.newPostsToEnqueue.size)
        assertEquals("NEW_1", thirdScan.newPostsToEnqueue[0].parsedUrl.shortcode)
        assertTrue(thirdScan.newPostsToEnqueue[0].dmItemId != secondScan.newPostsToEnqueue[0].dmItemId)
    }

    @Test
    fun restMessagesOlderThanVerificationGracePeriodAreSkipped() {
        val verifiedAt = 1_700_000_500_000L
        val verified = DmBaselineTracker.captureBaseline(
            partner = basePartner(),
            currentThreadPosts = emptyList(),
            scanSucceededForThread = true,
            verifiedAtMillis = verifiedAt,
        )
        val oldRest = fakePost(
            shortcode = "PAST_REST",
            dmItemId = "rest_item_1",
            timestampMicros = (verifiedAt - 120_000L) * 1000L,
        )
        val freshRest = fakePost(
            shortcode = "FRESH_REST",
            dmItemId = "rest_item_2",
            timestampMicros = (verifiedAt + 5_000L) * 1000L,
        )
        val res = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = verified,
            currentThreadPosts = listOf(oldRest, freshRest),
            scanSucceededForThread = true,
        )
        assertEquals(1, res.newPostsToEnqueue.size)
        assertEquals("FRESH_REST", res.newPostsToEnqueue[0].parsedUrl.shortcode)
    }

    @Test
    fun rssRefreshConfigClampsSecondsMinutesHoursAccurately() {
        val secLow = RssRefreshConfig(amount = 3, unit = RefreshIntervalUnit.SECONDS)
        assertEquals(10, secLow.safeAmount)
        assertEquals(10_000L, secLow.intervalMillis())

        val mins = RssRefreshConfig(amount = 15, unit = RefreshIntervalUnit.MINUTES)
        assertEquals(15 * 60_000L, mins.intervalMillis())
        assertEquals("هر 15 دقیقه", mins.formatFa())

        val hrs = RssRefreshConfig(amount = 2, unit = RefreshIntervalUnit.HOURS)
        assertEquals(2 * 3600_000L, hrs.intervalMillis())
        assertEquals("هر 2 ساعت", hrs.formatFa())
    }

    @Test
    fun preApprovalTaggedItemsAndUninitializedWebDomNeverDumpOldPosts() {
        // Case 1: Partner verified before web scan ran (webInitialized == false, initialized == true)
        val alreadyVerifiedWithoutWeb = DmBaselineTracker.captureBaseline(
            partner = basePartner(),
            currentThreadPosts = emptyList(),
            scanSucceededForThread = true,
            verifiedAtMillis = 1_700_000_200_000L,
            webScanAttemptedForThread = false,
        )
        // First time WebView scans without explicit anchor, old posts are captured as baseline and NOT queued
        val firstWebSighting = listOf(
            fakePost("OLD_WEB_1", "webdm_th_1_pos0_OLD_WEB_1"),
            fakePost("OLD_WEB_2", "webdm_th_1_pos1_OLD_WEB_2"),
        )
        val scan1 = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = alreadyVerifiedWithoutWeb,
            currentThreadPosts = firstWebSighting,
            scanSucceededForThread = true,
        )
        assertTrue(scan1.newPostsToEnqueue.isEmpty())

        // Case 2: Explicit pre-approval anchor split (webdm_pre_* before approval bubble, webdm_* after)
        val scanWithSplit = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = alreadyVerifiedWithoutWeb,
            currentThreadPosts = listOf(
                fakePost("PRE_1", "webdm_pre_th_1_pos0_PRE_1"),
                fakePost("PRE_2", "webdm_pre_th_1_pos1_PRE_2"),
                fakePost("POST_NEW_1", "webdm_th_1_pos2_POST_NEW_1"),
            ),
            scanSucceededForThread = true,
        )
        assertEquals(1, scanWithSplit.newPostsToEnqueue.size)
        assertEquals("POST_NEW_1", scanWithSplit.newPostsToEnqueue[0].parsedUrl.shortcode)

        // Subsequent scan with same posts yields 0 new items
        val repeatScan = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = scanWithSplit.updatedPartner,
            currentThreadPosts = listOf(
                fakePost("PRE_1", "webdm_pre_th_1_pos0_PRE_1"),
                fakePost("PRE_2", "webdm_pre_th_1_pos1_PRE_2"),
                fakePost("POST_NEW_1", "webdm_th_1_pos2_POST_NEW_1"),
            ),
            scanSucceededForThread = true,
            approvalAnchorFound = true,
        )
        assertTrue(repeatScan.newPostsToEnqueue.isEmpty())
    }

    @Test
    fun untimestampedAndPreServerApprovalRestItemsNeverQueue() {
        val verifiedAt = 1_700_000_500_000L
        val serverApprovalTs = 1_700_000_510_000L
        val verified = DmBaselineTracker.captureBaseline(
            partner = basePartner(),
            currentThreadPosts = emptyList(),
            scanSucceededForThread = true,
            verifiedAtMillis = verifiedAt,
            webScanAttemptedForThread = false,
        )

        val untimestamped = fakePost("UNTS_1", "rest_untrusted_0", timestampMicros = 0L)
        val preServerConfirm = fakePost(
            shortcode = "BEFORE_CONFIRM",
            dmItemId = "rest_item_before",
            timestampMicros = (serverApprovalTs - 500L) * 1000L,
        )
        val afterServerConfirm = fakePost(
            shortcode = "AFTER_CONFIRM",
            dmItemId = "rest_item_after",
            timestampMicros = (serverApprovalTs + 2_000L) * 1000L,
        )

        val res = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = verified,
            currentThreadPosts = listOf(untimestamped, preServerConfirm, afterServerConfirm),
            scanSucceededForThread = true,
            serverApprovalTsMillis = serverApprovalTs,
        )
        assertEquals(1, res.newPostsToEnqueue.size)
        assertEquals("AFTER_CONFIRM", res.newPostsToEnqueue[0].parsedUrl.shortcode)
    }

    @Test
    fun disjointDomWithoutApprovalAnchorNeverDumpsHistoricalPosts() {
        val verified = DmBaselineTracker.captureBaseline(
            partner = basePartner(),
            currentThreadPosts = listOf(
                fakePost("HIST_1", "webdm_th_1_pos0_HIST_1"),
                fakePost("HIST_2", "webdm_th_1_pos1_HIST_2"),
            ),
            scanSucceededForThread = true,
            verifiedAtMillis = 1_700_000_200_000L,
            webScanAttemptedForThread = true,
        )

        // Window scrolled completely to an older/different unanchored window -> MUST NOT dump takeLast(3)
        val disjointWithoutAnchor = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = verified,
            currentThreadPosts = listOf(
                fakePost("HIST_A", "webdm_th_1_pos0_HIST_A"),
                fakePost("HIST_B", "webdm_th_1_pos1_HIST_B"),
                fakePost("HIST_C", "webdm_th_1_pos2_HIST_C"),
                fakePost("HIST_D", "webdm_th_1_pos3_HIST_D"),
            ),
            scanSucceededForThread = true,
            approvalAnchorFound = false,
        )
        assertTrue(disjointWithoutAnchor.newPostsToEnqueue.isEmpty())

        // Adding a post right after re-anchored tail queues ONLY the newly appended post
        val appendedAfterReanchor = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = disjointWithoutAnchor.updatedPartner,
            currentThreadPosts = listOf(
                fakePost("HIST_B", "webdm_th_1_pos0_HIST_B"),
                fakePost("HIST_C", "webdm_th_1_pos1_HIST_C"),
                fakePost("HIST_D", "webdm_th_1_pos2_HIST_D"),
                fakePost("BRAND_NEW", "webdm_th_1_pos3_BRAND_NEW"),
            ),
            scanSucceededForThread = true,
            approvalAnchorFound = false,
        )
        assertEquals(1, appendedAfterReanchor.newPostsToEnqueue.size)
        assertEquals("BRAND_NEW", appendedAfterReanchor.newPostsToEnqueue[0].parsedUrl.shortcode)
    }

    @Test
    fun samePostInRestAndWebDomOnlyEnqueuesOnce() {
        val verifiedAt = 1_700_000_500_000L
        val verified = DmBaselineTracker.captureBaseline(
            partner = basePartner(),
            currentThreadPosts = listOf(
                fakePost("OLD_1", "webdm_pre_th_1_pos0_OLD_1"),
            ),
            scanSucceededForThread = true,
            verifiedAtMillis = verifiedAt,
            webScanAttemptedForThread = true,
        )

        val newRest = fakePost(
            shortcode = "FRESH_1",
            dmItemId = "31234567890",
            timestampMicros = (verifiedAt + 5_000L) * 1000L,
        )
        val newWeb = fakePost(
            shortcode = "FRESH_1",
            dmItemId = "webdm_th_1_pos1_FRESH_1",
        )
        val scan = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = verified,
            currentThreadPosts = listOf(
                fakePost("OLD_1", "webdm_pre_th_1_pos0_OLD_1"),
                newWeb,
                newRest,
            ),
            scanSucceededForThread = true,
            approvalAnchorFound = true,
        )
        assertEquals(1, scan.newPostsToEnqueue.size)
        assertEquals("FRESH_1", scan.newPostsToEnqueue[0].parsedUrl.shortcode)

        // Next scan with same state queues nothing
        val repeat = DmBaselineTracker.extractNewPostsForVerifiedPartner(
            partner = scan.updatedPartner,
            currentThreadPosts = listOf(
                fakePost("OLD_1", "webdm_pre_th_1_pos0_OLD_1"),
                newWeb,
                newRest,
            ),
            scanSucceededForThread = true,
            approvalAnchorFound = true,
        )
        assertTrue(repeat.newPostsToEnqueue.isEmpty())
    }
}
