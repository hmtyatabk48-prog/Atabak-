package com.example.util

import com.example.domain.model.HashtagPost
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object RssFeedExporter {

    private fun rfc822Date(epochMillis: Long): String {
        val safeMillis = if (epochMillis > 0L) epochMillis else System.currentTimeMillis()
        val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(safeMillis))
    }

    fun toRssXml(
        tagName: String,
        posts: List<HashtagPost>,
        refreshIntervalLabel: String = "هر ۲ ساعت",
        ttlMinutes: Int = 120,
    ): String {
        val cleanTag = InstagramUrlParser.normalizeHashtag(tagName).ifBlank { "instagram" }
        val channelLink = "https://www.instagram.com/explore/tags/$cleanTag/"
        val sb = StringBuilder(posts.size * 512 + 512)
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" xmlns:atom=\"http://www.w3.org/2005/Atom\">")
        sb.appendLine("  <channel>")
        sb.appendLine("    <title>${xmlEscape("#$cleanTag • فید آنلاین RSS اینستاکامینت")}</title>")
        sb.appendLine("    <link>${xmlEscape(channelLink)}</link>")
        sb.appendLine("    <description>${xmlEscape("پست‌های پایش‌شده برای هشتگ #$cleanTag (بروزرسانی خودکار $refreshIntervalLabel)")}</description>")
        sb.appendLine("    <language>fa-IR</language>")
        sb.appendLine("    <lastBuildDate>${rfc822Date(System.currentTimeMillis())}</lastBuildDate>")
        sb.appendLine("    <ttl>${ttlMinutes.coerceAtLeast(1)}</ttl>")

        posts.forEach { post ->
            val titleSnippet = post.caption.lineSequence().firstOrNull()?.take(90)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "پست جدید از @${post.ownerUsername}"
            val itemDateMillis = if (post.takenAtUtc > 0L) post.takenAtUtc * 1000L else post.discoveredAtMillis
            val descHtml = buildString {
                if (post.ownerUsername.isNotBlank()) {
                    append("کاربر: @").append(post.ownerUsername)
                    if (post.ownerFullName.isNotBlank()) append(" (${post.ownerFullName})")
                    append("\n")
                }
                if (post.caption.isNotBlank()) {
                    append(post.caption).append("\n\n")
                }
                append("لایک: ").append(post.likeCount)
                append(" | کامنت: ").append(post.commentCount)
                append("\nلینک: ").append(post.postUrl)
            }
            sb.appendLine("    <item>")
            sb.appendLine("      <title>${xmlEscape("@${post.ownerUsername}: $titleSnippet")}</title>")
            sb.appendLine("      <link>${xmlEscape(post.postUrl)}</link>")
            sb.appendLine("      <guid isPermaLink=\"true\">${xmlEscape(post.postUrl)}</guid>")
            sb.appendLine("      <pubDate>${rfc822Date(itemDateMillis)}</pubDate>")
            sb.appendLine("      <description>${xmlEscape(descHtml)}</description>")
            if (post.thumbnailUrl.isNotBlank()) {
                sb.appendLine("      <media:content url=\"${xmlEscape(post.thumbnailUrl)}\" medium=\"image\"/>")
            }
            sb.appendLine("    </item>")
        }

        sb.appendLine("  </channel>")
        sb.append("</rss>")
        return sb.toString()
    }

    /**
     * Generates a complete live HTML5 + CSS3 + vanilla JavaScript RSS web viewer that polls
     * /api/posts.json without full-page refresh flicker, supports tag filtering, search, and theme switching.
     */
    fun toLiveHtmlPage(
        tagName: String,
        posts: List<HashtagPost>,
        rssUrl: String,
        refreshSeconds: Int = 30,
    ): String {
        val cleanTag = InstagramUrlParser.normalizeHashtag(tagName)
        val title = if (cleanTag.isBlank()) "فید زنده RSS اینستاکامینت" else "#$cleanTag • فید زنده RSS"
        val pollSeconds = refreshSeconds.coerceIn(5, 3600)
        val sortedInitial = posts.sortedWith(
            compareByDescending<HashtagPost> { it.discoveredAtMillis }
                .thenByDescending { it.takenAtUtc },
        )
        val initialTags = sortedInitial.map { it.tagName }.distinct().sorted()
        val initialPayloadJson = JSONObject().apply {
            put("updatedAtMillis", System.currentTimeMillis())
            put("refreshSeconds", pollSeconds)
            put("activeTag", cleanTag.ifBlank { "all" })
            put("tags", JSONArray(initialTags))
            put(
                "posts",
                JSONArray().apply {
                    sortedInitial.take(150).forEach { p ->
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
        }.toString().replace("</", "<\\/")

        return """
            <!DOCTYPE html>
            <html lang="fa" dir="rtl">
            <head>
              <meta charset="UTF-8"/>
              <meta name="viewport" content="width=device-width,initial-scale=1"/>
              <title>${xmlEscape(title)}</title>
              <style>
                :root {
                  --bg: #f4f6fb;
                  --card: #ffffff;
                  --text: #111827;
                  --muted: #6b7280;
                  --border: #e5e7eb;
                  --accent: #0ea5e9;
                  --accent-soft: rgba(14, 165, 233, 0.12);
                  --live: #10b981;
                  --new-bg: rgba(244, 63, 94, 0.12);
                  --new-fg: #e11d48;
                }
                [data-theme="dark"] {
                  --bg: #0b1120;
                  --card: #111827;
                  --text: #f3f4f6;
                  --muted: #9ca3af;
                  --border: #1f2937;
                  --accent: #38bdf8;
                  --accent-soft: rgba(56, 189, 248, 0.16);
                  --live: #34d399;
                  --new-bg: rgba(251, 113, 133, 0.18);
                  --new-fg: #fb7185;
                }
                * { box-sizing: border-box; }
                body {
                  margin: 0;
                  padding: 16px;
                  font-family: system-ui, -apple-system, "Segoe UI", Roboto, Tahoma, sans-serif;
                  background: var(--bg);
                  color: var(--text);
                  transition: background 0.2s ease, color 0.2s ease;
                }
                .wrap { max-width: 820px; margin: 0 auto; }
                .hero {
                  background: var(--card);
                  border: 1px solid var(--border);
                  border-radius: 18px;
                  padding: 16px 18px;
                  margin-bottom: 14px;
                  box-shadow: 0 4px 18px rgba(0, 0, 0, 0.04);
                }
                .hero-top {
                  display: flex;
                  justify-content: space-between;
                  align-items: center;
                  gap: 10px;
                  flex-wrap: wrap;
                }
                .title-row { display: flex; align-items: center; gap: 10px; }
                .pulse {
                  width: 10px;
                  height: 10px;
                  border-radius: 50%;
                  background: var(--live);
                  box-shadow: 0 0 0 0 rgba(16, 185, 129, 0.7);
                  animation: pulseAnim 1.8s infinite;
                }
                @keyframes pulseAnim {
                  0% { box-shadow: 0 0 0 0 rgba(16, 185, 129, 0.7); }
                  70% { box-shadow: 0 0 0 9px rgba(16, 185, 129, 0); }
                  100% { box-shadow: 0 0 0 0 rgba(16, 185, 129, 0); }
                }
                h1 { margin: 0; font-size: 19px; font-weight: 800; }
                .controls { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
                .btn {
                  border: 1px solid var(--border);
                  background: var(--bg);
                  color: var(--text);
                  padding: 7px 12px;
                  border-radius: 10px;
                  font-size: 12px;
                  font-weight: 600;
                  cursor: pointer;
                }
                .btn-primary {
                  background: var(--accent);
                  color: #fff;
                  border-color: var(--accent);
                }
                .meta-bar {
                  margin-top: 10px;
                  font-size: 12px;
                  color: var(--muted);
                  display: flex;
                  justify-content: space-between;
                  flex-wrap: wrap;
                  gap: 8px;
                }
                .progress-track {
                  height: 3px;
                  width: 100%;
                  background: var(--border);
                  border-radius: 4px;
                  margin-top: 10px;
                  overflow: hidden;
                }
                .progress-fill {
                  height: 100%;
                  background: var(--live);
                  width: 100%;
                  transition: width 0.5s linear;
                }
                .toolbar {
                  display: flex;
                  gap: 10px;
                  flex-wrap: wrap;
                  margin-bottom: 12px;
                  align-items: center;
                }
                .search-input {
                  flex: 1;
                  min-width: 200px;
                  padding: 10px 14px;
                  border-radius: 12px;
                  border: 1px solid var(--border);
                  background: var(--card);
                  color: var(--text);
                  font-size: 13px;
                }
                .tags-row {
                  display: flex;
                  gap: 6px;
                  flex-wrap: wrap;
                  margin-bottom: 14px;
                }
                .chip {
                  padding: 5px 12px;
                  border-radius: 999px;
                  font-size: 12px;
                  border: 1px solid var(--border);
                  background: var(--card);
                  color: var(--text);
                  cursor: pointer;
                }
                .chip.active {
                  background: var(--accent-soft);
                  border-color: var(--accent);
                  color: var(--accent);
                  font-weight: 700;
                }
                .post-card {
                  background: var(--card);
                  border: 1px solid var(--border);
                  border-radius: 16px;
                  padding: 14px;
                  margin-bottom: 11px;
                  display: flex;
                  gap: 14px;
                  align-items: flex-start;
                  transition: transform 0.15s ease, border-color 0.2s ease;
                }
                .post-card.fresh { border-color: var(--live); }
                .thumb {
                  width: 84px;
                  height: 84px;
                  border-radius: 12px;
                  object-fit: cover;
                  background: var(--border);
                  flex-shrink: 0;
                }
                .post-body { flex: 1; min-width: 0; }
                .post-head {
                  display: flex;
                  align-items: center;
                  gap: 8px;
                  flex-wrap: wrap;
                  margin-bottom: 6px;
                }
                .uname { font-weight: 800; font-size: 14px; direction: ltr; unicode-bidi: embed; }
                .tag-badge {
                  font-size: 11px;
                  background: var(--accent-soft);
                  color: var(--accent);
                  padding: 2px 8px;
                  border-radius: 999px;
                  font-weight: 700;
                }
                .new-badge {
                  font-size: 11px;
                  background: var(--new-bg);
                  color: var(--new-fg);
                  padding: 2px 8px;
                  border-radius: 999px;
                  font-weight: 700;
                }
                .caption {
                  margin: 0 0 8px;
                  font-size: 13.5px;
                  line-height: 1.6;
                  white-space: pre-line;
                  word-break: break-word;
                }
                .post-foot {
                  font-size: 12px;
                  color: var(--muted);
                  display: flex;
                  gap: 12px;
                  flex-wrap: wrap;
                  align-items: center;
                }
                .post-link {
                  color: var(--accent);
                  text-decoration: none;
                  font-weight: 700;
                }
                .empty {
                  text-align: center;
                  padding: 36px 16px;
                  background: var(--card);
                  border: 1px dashed var(--border);
                  border-radius: 16px;
                  color: var(--muted);
                }
              </style>
            </head>
            <body>
              <div class="wrap">
                <header class="hero">
                  <div class="hero-top">
                    <div class="title-row">
                      <span class="pulse" title="Live Feed"></span>
                      <h1 id="pageTitle">${xmlEscape(title)}</h1>
                    </div>
                    <div class="controls">
                      <button class="btn btn-primary" id="refreshBtn" type="button">بروزرسانی فوری</button>
                      <button class="btn" id="copyRssBtn" type="button">کپی لینک XML</button>
                      <button class="btn" id="themeBtn" type="button">تغییر تم</button>
                    </div>
                  </div>
                  <div class="meta-bar">
                    <span id="statusText">در حال پایش زنده…</span>
                    <span id="countdownText">بروزرسانی بعدی تا <b id="secLeft">$pollSeconds</b> ثانیه</span>
                    <span>فید XML: <a class="post-link" href="${xmlEscape(rssUrl)}" dir="ltr" target="_blank">${xmlEscape(rssUrl)}</a></span>
                  </div>
                  <div class="progress-track"><div class="progress-fill" id="progressBar"></div></div>
                </header>

                <div class="toolbar">
                  <input class="search-input" id="searchInput" type="search" placeholder="جستجو در نام کاربری، متن کپشن یا کد پست…"/>
                </div>
                <div class="tags-row" id="tagsRow"></div>
                <main id="feedContainer"></main>
              </div>

              <script id="initial-data" type="application/json">$initialPayloadJson</script>
              <script>
                (function() {
                  var initialRaw = document.getElementById('initial-data').textContent || '{}';
                  var state = JSON.parse(initialRaw);
                  var selectedTag = state.activeTag || 'all';
                  var searchTerm = '';
                  var pollPeriod = Math.max(5, Number(state.refreshSeconds || 30));
                  var secondsLeft = pollPeriod;
                  var knownIds = {};
                  (state.posts || []).forEach(function(p) { knownIds[p.id] = true; });

                  var savedTheme = localStorage.getItem('ic_rss_theme') || 'light';
                  document.documentElement.setAttribute('data-theme', savedTheme);

                  function esc(s) {
                    return String(s || '')
                      .replace(/&/g, '&amp;')
                      .replace(/</g, '&lt;')
                      .replace(/>/g, '&gt;')
                      .replace(/"/g, '&quot;');
                  }

                  function formatTime(secOrMs) {
                    if (!secOrMs) return '';
                    var ms = secOrMs < 1e12 ? secOrMs * 1000 : secOrMs;
                    try {
                      return new Date(ms).toLocaleString('fa-IR');
                    } catch (e) {
                      return '';
                    }
                  }

                  function renderTags() {
                    var tagsRow = document.getElementById('tagsRow');
                    var allTags = ['all'].concat(state.tags || []);
                    tagsRow.innerHTML = allTags.map(function(t) {
                      var label = t === 'all' ? 'همه هشتگ‌ها' : '#' + t;
                      var cls = t === selectedTag ? 'chip active' : 'chip';
                      return '<button type="button" class="' + cls + '" data-tag="' + esc(t) + '">' + esc(label) + '</button>';
                    }).join('');
                  }

                  function renderPosts() {
                    var container = document.getElementById('feedContainer');
                    var q = searchTerm.trim().toLowerCase();
                    var list = (state.posts || []).filter(function(p) {
                      if (selectedTag !== 'all' && p.tagName !== selectedTag) return false;
                      if (!q) return true;
                      return (p.ownerUsername || '').toLowerCase().indexOf(q) >= 0 ||
                        (p.caption || '').toLowerCase().indexOf(q) >= 0 ||
                        (p.shortcode || '').toLowerCase().indexOf(q) >= 0;
                    });
                    if (list.length === 0) {
                      container.innerHTML = '<div class="empty">هنوز پستی مطابق فیلتر فعلی ثبت نشده است.</div>';
                      return;
                    }
                    container.innerHTML = list.map(function(p) {
                      var thumb = p.thumbnailUrl
                        ? '<img class="thumb" loading="lazy" src="' + esc(p.thumbnailUrl) + '" alt="post"/>'
                        : '';
                      var freshBadge = (p.isNew || p.__fresh) ? '<span class="new-badge">جدید</span>' : '';
                      var cardCls = p.__fresh ? 'post-card fresh' : 'post-card';
                      var timeTxt = formatTime(p.takenAtUtc || p.discoveredAtMillis);
                      return '<article class="' + cardCls + '">' +
                        thumb +
                        '<div class="post-body">' +
                          '<div class="post-head">' +
                            '<span class="uname">@' + esc(p.ownerUsername || 'instagram') + '</span>' +
                            '<span class="tag-badge">#' + esc(p.tagName) + '</span>' +
                            freshBadge +
                          '</div>' +
                          '<p class="caption">' + esc((p.caption || '').slice(0, 340)) + '</p>' +
                          '<div class="post-foot">' +
                            '<span>❤️ ' + Number(p.likeCount || 0) + '</span>' +
                            '<span>💬 ' + Number(p.commentCount || 0) + '</span>' +
                            (timeTxt ? '<span>🕒 ' + esc(timeTxt) + '</span>' : '') +
                            '<a class="post-link" href="' + esc(p.postUrl) + '" target="_blank" rel="noopener">مشاهده پست در اینستاگرام ↗</a>' +
                          '</div>' +
                        '</div>' +
                      '</article>';
                    }).join('');
                  }

                  function fetchLiveUpdates() {
                    var statusEl = document.getElementById('statusText');
                    statusEl.textContent = 'در حال دریافت جدیدترین پست‌ها…';
                    var tagParam = (selectedTag && selectedTag !== 'all') ? '?tag=' + encodeURIComponent(selectedTag) : '';
                    fetch('/api/posts.json' + tagParam, { cache: 'no-store' })
                      .then(function(r) { return r.json(); })
                      .then(function(data) {
                        var freshPosts = (data.posts || []).map(function(p) {
                          if (!knownIds[p.id]) {
                            p.__fresh = true;
                            knownIds[p.id] = true;
                          }
                          return p;
                        });
                        if (selectedTag === 'all' || !data.posts) {
                          state.tags = data.tags || state.tags;
                        }
                        state.posts = freshPosts;
                        if (data.refreshSeconds) {
                          pollPeriod = Math.max(5, Number(data.refreshSeconds));
                        }
                        secondsLeft = pollPeriod;
                        renderTags();
                        renderPosts();
                        statusEl.textContent = 'زنده • ' + freshPosts.length + ' پست • آخرین بروزرسانی: ' + formatTime(data.updatedAtMillis || Date.now());
                      })
                      .catch(function() {
                        statusEl.textContent = 'در انتظار برقراری مجدد ارتباط…';
                      });
                  }

                  document.getElementById('tagsRow').addEventListener('click', function(ev) {
                    var btn = ev.target.closest('button[data-tag]');
                    if (!btn) return;
                    selectedTag = btn.getAttribute('data-tag') || 'all';
                    renderTags();
                    renderPosts();
                    fetchLiveUpdates();
                  });

                  document.getElementById('searchInput').addEventListener('input', function(ev) {
                    searchTerm = ev.target.value || '';
                    renderPosts();
                  });

                  document.getElementById('refreshBtn').addEventListener('click', function() {
                    fetchLiveUpdates();
                  });

                  document.getElementById('themeBtn').addEventListener('click', function() {
                    var next = document.documentElement.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
                    document.documentElement.setAttribute('data-theme', next);
                    localStorage.setItem('ic_rss_theme', next);
                  });

                  document.getElementById('copyRssBtn').addEventListener('click', function() {
                    var url = ${JSONObject.quote(rssUrl)};
                    if (navigator.clipboard && navigator.clipboard.writeText) {
                      navigator.clipboard.writeText(url);
                    }
                    this.textContent = 'کپی شد ✓';
                    var self = this;
                    setTimeout(function() { self.textContent = 'کپی لینک XML'; }, 1500);
                  });

                  renderTags();
                  renderPosts();
                  document.getElementById('statusText').textContent = 'زنده • ' + (state.posts || []).length + ' پست آماده نمایش';

                  setInterval(function() {
                    secondsLeft -= 1;
                    if (secondsLeft <= 0) {
                      secondsLeft = pollPeriod;
                      fetchLiveUpdates();
                    }
                    document.getElementById('secLeft').textContent = String(secondsLeft);
                    var pct = Math.max(0, Math.min(100, Math.round((secondsLeft / pollPeriod) * 100)));
                    document.getElementById('progressBar').style.width = pct + '%';
                  }, 1000);
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun xmlEscape(value: String): String {
        val sb = StringBuilder(value.length + 16)
        for (ch in value) {
            val code = ch.code
            val validXmlChar = code == 0x9 || code == 0xA || code == 0xD ||
                (code in 0x20..0xD7FF) || (code in 0xE000..0xFFFD)
            if (!validXmlChar) continue
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
