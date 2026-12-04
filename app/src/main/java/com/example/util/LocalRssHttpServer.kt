package com.example.util

import com.example.data.local.AutomationRepository
import com.example.domain.model.HashtagPost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Lightweight embedded HTTP server serving both RSS XML feeds (/rss/<tag>.xml),
 * live JSON API (/api/posts.json), and an interactive live HTML+CSS+JS web dashboard.
 */
class LocalRssHttpServer(
    private val automationRepo: AutomationRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    var boundPort: Int = 0
        private set

    fun startIfNeeded(): Int {
        if (boundPort > 0 && serverSocket?.isClosed == false) return boundPort
        val portsToTry = (8765..8775).toList() + 0
        for (candidate in portsToTry) {
            val socket = runCatching { ServerSocket(candidate) }.getOrNull() ?: continue
            serverSocket = socket
            boundPort = socket.localPort
            acceptJob?.cancel()
            acceptJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
            AppLogger.info("RSS-Server", "سرور آنلاین RSS فعال شد روی پورت $boundPort")
            return boundPort
        }
        return 0
    }

    fun stop() {
        acceptJob?.cancel()
        runCatching { serverSocket?.close() }
        serverSocket = null
        boundPort = 0
    }

    fun getFeedXmlUrl(tagName: String? = null): String {
        val port = startIfNeeded().takeIf { it > 0 } ?: 8765
        val path = if (tagName.isNullOrBlank()) {
            "/rss/all.xml"
        } else {
            val encoded = URLEncoder.encode(InstagramUrlParser.normalizeHashtag(tagName), "UTF-8")
            "/rss/$encoded.xml"
        }
        return "http://127.0.0.1:$port$path"
    }

    fun getLiveHtmlUrl(tagName: String? = null): String {
        val port = startIfNeeded().takeIf { it > 0 } ?: 8765
        return if (tagName.isNullOrBlank()) {
            "http://127.0.0.1:$port/"
        } else {
            val encoded = URLEncoder.encode(InstagramUrlParser.normalizeHashtag(tagName), "UTF-8")
            "http://127.0.0.1:$port/live/$encoded"
        }
    }

    fun getLanXmlUrl(tagName: String? = null): String? {
        val port = startIfNeeded().takeIf { it > 0 } ?: return null
        val ip = findLocalIpv4() ?: return null
        val path = if (tagName.isNullOrBlank()) {
            "/rss/all.xml"
        } else {
            val encoded = URLEncoder.encode(InstagramUrlParser.normalizeHashtag(tagName), "UTF-8")
            "/rss/$encoded.xml"
        }
        return "http://$ip:$port$path"
    }

    private fun findLocalIpv4(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        return@runCatching addr.hostAddress
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun parseQueryParam(queryRaw: String, key: String): String {
        if (queryRaw.isBlank()) return ""
        return queryRaw.split("&")
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            .orEmpty()
    }

    private suspend fun handleClient(client: Socket) {
        client.use { socket ->
            socket.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine()?.trim().orEmpty()
            if (requestLine.isBlank()) return
            val fullTarget = requestLine.split(" ").getOrNull(1).orEmpty()
            val pathRaw = fullTarget.substringBefore("?")
            val queryRaw = fullTarget.substringAfter("?", "")
            val path = runCatching { URLDecoder.decode(pathRaw, "UTF-8") }.getOrDefault(pathRaw)

            val refreshCfg = automationRepo.getRssRefreshConfig()
            val allPosts = automationRepo.allHashtagPostsFlow.first()
            val ttlMinutes = (refreshCfg.intervalMillis() / 60_000L).toInt().coerceAtLeast(1)
            val refreshSeconds = (refreshCfg.intervalMillis() / 1000L).toInt().coerceIn(5, 3600)

            val (contentType, bodyBytes) = when {
                path.equals("/api/posts.json", ignoreCase = true) -> {
                    val rawTagParam = parseQueryParam(queryRaw, "tag")
                    val cleanTag = if (rawTagParam.equals("all", ignoreCase = true)) {
                        ""
                    } else {
                        InstagramUrlParser.normalizeHashtag(rawTagParam)
                    }
                    val posts = if (cleanTag.isBlank()) {
                        allPosts
                    } else {
                        automationRepo.getPostsForHashtag(cleanTag)
                    }
                    val sorted = posts.sortedWith(
                        compareByDescending<HashtagPost> { it.discoveredAtMillis }
                            .thenByDescending { it.takenAtUtc },
                    )
                    val availableTags = allPosts.map { it.tagName }.distinct().sorted()
                    val payload = JSONObject().apply {
                        put("updatedAtMillis", System.currentTimeMillis())
                        put("refreshSeconds", refreshSeconds)
                        put("refreshLabel", refreshCfg.formatFa())
                        put("activeTag", cleanTag.ifBlank { "all" })
                        put("tags", JSONArray(availableTags))
                        put(
                            "posts",
                            JSONArray().apply {
                                sorted.take(200).forEach { p ->
                                    put(
                                        JSONObject().apply {
                                            put("id", p.id)
                                            put("tagName", p.tagName)
                                            put("shortcode", p.shortcode)
                                            put("postUrl", p.postUrl)
                                            put("ownerUsername", p.ownerUsername)
                                            put("ownerFullName", p.ownerFullName)
                                            put("caption", p.caption)
                                            put("thumbnailUrl", p.thumbnailUrl)
                                            put("takenAtUtc", p.takenAtUtc)
                                            put("likeCount", p.likeCount)
                                            put("commentCount", p.commentCount)
                                            put("discoveredAtMillis", p.discoveredAtMillis)
                                            put("isNew", p.isNew)
                                        },
                                    )
                                }
                            },
                        )
                    }.toString()
                    "application/json; charset=utf-8" to payload.toByteArray(Charsets.UTF_8)
                }

                path.startsWith("/rss/") && path.endsWith(".xml", ignoreCase = true) -> {
                    val rawName = path.removePrefix("/rss/").removeSuffix(".xml")
                    val filtered: List<HashtagPost>
                    val feedTag: String
                    if (rawName.equals("all", ignoreCase = true) || rawName.isBlank()) {
                        filtered = allPosts
                        feedTag = "all"
                    } else {
                        val norm = InstagramUrlParser.normalizeHashtag(rawName)
                        filtered = automationRepo.getPostsForHashtag(norm)
                        feedTag = norm
                    }
                    val xml = RssFeedExporter.toRssXml(
                        tagName = feedTag,
                        posts = filtered,
                        refreshIntervalLabel = refreshCfg.formatFa(),
                        ttlMinutes = ttlMinutes,
                    )
                    "application/rss+xml; charset=utf-8" to xml.toByteArray(Charsets.UTF_8)
                }

                path.startsWith("/live/") -> {
                    val norm = InstagramUrlParser.normalizeHashtag(path.removePrefix("/live/"))
                    val filtered = automationRepo.getPostsForHashtag(norm)
                    val html = RssFeedExporter.toLiveHtmlPage(
                        tagName = norm,
                        posts = filtered,
                        rssUrl = getFeedXmlUrl(norm),
                        refreshSeconds = refreshSeconds,
                    )
                    "text/html; charset=utf-8" to html.toByteArray(Charsets.UTF_8)
                }

                else -> {
                    val html = RssFeedExporter.toLiveHtmlPage(
                        tagName = "",
                        posts = allPosts,
                        rssUrl = getFeedXmlUrl(null),
                        refreshSeconds = refreshSeconds,
                    )
                    "text/html; charset=utf-8" to html.toByteArray(Charsets.UTF_8)
                }
            }

            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $contentType\r\n")
                append("Content-Length: ${bodyBytes.size}\r\n")
                append("Cache-Control: no-cache, no-store, must-revalidate\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }.toByteArray(Charsets.US_ASCII)

            val out = socket.getOutputStream()
            out.write(headers)
            out.write(bodyBytes)
            out.flush()
        }
    }
}
