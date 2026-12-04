package com.example.data.remote

import android.content.Context
import android.util.Base64
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.example.data.local.ServerConfigRepository
import com.example.domain.model.ServerConnectionConfig
import com.example.domain.model.ServerModeChoice
import com.example.domain.model.ServerStatusSnapshot
import com.example.util.AppLogger
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.Executor

class PersonalServerManager private constructor(private val appContext: Context) {

    private val repo = ServerConfigRepository(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    @Volatile
    private var sshSession: Session? = null

    @Volatile
    var activeLocalProxyPort: Int = 0
        private set

    @Volatile
    var latestConfig: ServerConnectionConfig = ServerConnectionConfig()
        private set

    private val _status = MutableStateFlow(ServerStatusSnapshot())
    val status: StateFlow<ServerStatusSnapshot> = _status.asStateFlow()

    val okHttpProxySelector: ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host.orEmpty().lowercase()
            if (host == "127.0.0.1" || host == "localhost" || host == "::1") {
                return listOf(Proxy.NO_PROXY)
            }
            val port = activeLocalProxyPort
            return if (latestConfig.isPersonalServerEnabled && port > 0 && sshSession?.isConnected == true) {
                listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)))
            } else {
                listOf(Proxy.NO_PROXY)
            }
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            AppLogger.warn("VPS-Proxy", "خطا در عبور ترافیک از تونل لوکال", ioe?.message.orEmpty())
        }
    }

    init {
        scope.launch {
            val cfg = repo.getConfigOnce()
            latestConfig = cfg
            _status.update {
                it.copy(
                    modeChoice = cfg.modeChoice,
                    remoteIpCountry = cfg.remoteIpCountry,
                    statusDetail = when (cfg.modeChoice) {
                        ServerModeChoice.UNDECIDED -> "حالت اتصال هنوز انتخاب نشده است"
                        ServerModeChoice.DIRECT_DEVICE -> "اتصال مستقیم گوشی (بدون سرور شخصی)"
                        ServerModeChoice.PERSONAL_SERVER -> if (cfg.hasValidCredentials) {
                            "سرور شخصی پیکربندی شده (${cfg.sshHost}) • در انتظار اتصال تونل"
                        } else {
                            "سرور شخصی انتخاب شده (نیاز به اطلاعات SSH)"
                        }
                    },
                )
            }
            if (cfg.isPersonalServerEnabled && cfg.hasValidCredentials && cfg.remoteProxyDeployed) {
                runCatching { ensureTunnelReadyIfPersonalMode(forceInstallIfMissing = false) }
            }
        }
    }

    suspend fun getSavedConfig(): ServerConnectionConfig {
        val cfg = repo.getConfigOnce()
        latestConfig = cfg
        return cfg
    }

    suspend fun switchToDirectDeviceMode() = mutex.withLock {
        disconnectTunnelInternal()
        repo.chooseDirectDeviceMode()
        latestConfig = repo.getConfigOnce()
        applyWebViewProxyOverride(port = 0)
        _status.value = ServerStatusSnapshot(
            modeChoice = ServerModeChoice.DIRECT_DEVICE,
            isConnecting = false,
            isTunnelActive = false,
            localTunnelPort = 0,
            statusDetail = "اتصال مستقیم گوشی (بدون سرور شخصی)",
        )
        AppLogger.info("VPS", "حالت اتصال به «نسخه بدون سرور شخصی (مستقیم)» تغییر کرد")
    }

    suspend fun setupAndConnectPersonalServer(
        host: String,
        port: Int,
        username: String,
        password: String,
    ): Result<ServerConnectionConfig> = mutex.withLock {
        val cleanHost = host.trim()
        val cleanPort = port.coerceIn(1, 65535)
        val cleanUser = username.trim().ifBlank { "root" }
        val cleanPass = password
        if (cleanHost.isBlank() || cleanPass.isBlank()) {
            return@withLock Result.failure(IllegalArgumentException("آدرس سرور (IP) و رمز عبور SSH الزامی هستند."))
        }

        val logs = mutableListOf<String>()
        fun pushLog(stepTitle: String, detail: String) {
            val line = "[$stepTitle] $detail"
            logs.add(line)
            AppLogger.info("VPS", "$stepTitle: $detail")
            _status.update {
                it.copy(
                    modeChoice = ServerModeChoice.PERSONAL_SERVER,
                    isConnecting = true,
                    currentStepTitle = stepTitle,
                    progressLogs = logs.toList(),
                    statusDetail = detail,
                    lastError = null,
                )
            }
        }

        return@withLock withContext(Dispatchers.IO) {
            try {
                disconnectTunnelInternal()
                pushLog("اتصال SSH", "در حال برقراری ارتباط امن با $cleanHost:$cleanPort با نام کاربری $cleanUser…")
                val session = openSshSession(cleanHost, cleanPort, cleanUser, cleanPass)
                sshSession = session
                pushLog("تأیید SSH", "اتصال SSH برقرار شد؛ در حال بررسی سیستم‌عامل و ابزارهای لینوکس…")

                val osInfo = execRemote(session, "uname -srm && (grep -m1 PRETTY_NAME /etc/os-release 2>/dev/null | cut -d= -f2 | tr -d '\"' || true)")
                pushLog("سیستم‌عامل سرور", osInfo.output.trim().ifBlank { "Linux VPS" })

                val privPrefix = resolvePrivilegePrefix(session, cleanUser, cleanPass)
                pushLog("نصب پیش‌نیازها", "بررسی gcc، python3 و curl و نصب خودکار در صورت نیاز…")
                val depsCmd = """
                    $privPrefix sh -c '
                    if command -v apt-get >/dev/null 2>&1; then
                      export DEBIAN_FRONTEND=noninteractive
                      (command -v gcc >/dev/null 2>&1 && command -v curl >/dev/null 2>&1) || (apt-get update -qq && apt-get install -y -qq gcc libc6-dev python3 curl)
                    elif command -v dnf >/dev/null 2>&1; then
                      (command -v gcc >/dev/null 2>&1 && command -v curl >/dev/null 2>&1) || dnf install -y -q gcc python3 curl
                    elif command -v yum >/dev/null 2>&1; then
                      (command -v gcc >/dev/null 2>&1 && command -v curl >/dev/null 2>&1) || yum install -y -q gcc python3 curl
                    elif command -v apk >/dev/null 2>&1; then
                      (command -v gcc >/dev/null 2>&1 && command -v curl >/dev/null 2>&1) || apk add --no-cache gcc musl-dev python3 curl
                    fi
                    '
                """.trimIndent()
                execRemote(session, depsCmd, timeoutMs = 120_000)

                pushLog("انتقال و کامپایل هسته پروکسی", "ایجاد /opt/instacomment و کامپایل سرویس اختصاصی C/Python…")
                deployRemoteProxyService(session, privPrefix)

                pushLog("راه‌اندازی تونل", "تست دسترسی سرور به اینستاگرام و تلگرام و باز کردن تونل رمزنگاری‌شده…")
                val verifyCmd = """
                    curl -sS -m 10 -x http://127.0.0.1:$REMOTE_PROXY_PORT -o /dev/null -w "IG:%{http_code}" https://www.instagram.com/accounts/login/ || echo "IG:FAIL"
                    echo ""
                    curl -sS -m 10 -x http://127.0.0.1:$REMOTE_PROXY_PORT -o /dev/null -w "TG:%{http_code}" https://api.telegram.org/ || echo "TG:FAIL"
                    echo ""
                    (curl -sS -m 6 "http://ip-api.com/line/?fields=country,city,query" | tr '\n' ' ') || true
                """.trimIndent()
                val verifyRes = execRemote(session, verifyCmd, timeoutMs = 30_000).output.trim()
                val verifyLines = verifyRes.lines().map { it.trim() }.filter { it.isNotBlank() }
                val igLine = verifyLines.firstOrNull { it.startsWith("IG:") }.orEmpty()
                val tgLine = verifyLines.firstOrNull { it.startsWith("TG:") }.orEmpty()
                val geoLine = verifyLines.lastOrNull { !it.startsWith("IG:") && !it.startsWith("TG:") }.orEmpty()
                pushLog("نتیجه تست سرور", "اینستاگرام=$igLine • تلگرام=$tgLine • موقعیت=$geoLine")

                val boundLocalPort = session.setPortForwardingL("127.0.0.1", 0, "127.0.0.1", REMOTE_PROXY_PORT)
                activeLocalProxyPort = boundLocalPort
                pushLog("تونل فعال شد", "پورت محلی رمزنگاری‌شده 127.0.0.1:$boundLocalPort به سرور $cleanHost متصل شد.")

                val saved = ServerConnectionConfig(
                    modeChoice = ServerModeChoice.PERSONAL_SERVER,
                    sshHost = cleanHost,
                    sshPort = cleanPort,
                    sshUsername = cleanUser,
                    sshPassword = cleanPass,
                    remoteProxyDeployed = true,
                    remoteOsSummary = osInfo.output.trim().lineSequence().firstOrNull().orEmpty(),
                    remoteIpCountry = geoLine.ifBlank { cleanHost },
                    lastConfiguredMillis = System.currentTimeMillis(),
                )
                repo.saveConfig(saved)
                latestConfig = saved
                applyWebViewProxyOverride(boundLocalPort)

                _status.value = ServerStatusSnapshot(
                    modeChoice = ServerModeChoice.PERSONAL_SERVER,
                    isConnecting = false,
                    isTunnelActive = true,
                    localTunnelPort = boundLocalPort,
                    currentStepTitle = "متصل به سرور شخصی",
                    progressLogs = logs.toList(),
                    statusDetail = "متصل به سرور شخصی (${saved.remoteIpCountry}) • بدون نیاز به فیلترشکن",
                    remoteIpCountry = saved.remoteIpCountry,
                    lastError = null,
                )
                AppLogger.success("VPS", "سرور شخصی آماده و متصل شد ($cleanHost -> 127.0.0.1:$boundLocalPort)", verifyRes)
                Result.success(saved)
            } catch (e: Exception) {
                disconnectTunnelInternal()
                val msg = e.message?.ifBlank { e.javaClass.simpleName } ?: "خطای نامشخص در اتصال SSH"
                AppLogger.error("VPS", "خطا در راه‌اندازی سرور شخصی $cleanHost", msg)
                _status.update {
                    it.copy(
                        isConnecting = false,
                        isTunnelActive = false,
                        localTunnelPort = 0,
                        progressLogs = (logs + "[خطا] $msg").toList(),
                        statusDetail = "خطا در اتصال به سرور شخصی: $msg",
                        lastError = msg,
                    )
                }
                Result.failure(Exception(msg, e))
            }
        }
    }

    suspend fun ensureTunnelReadyIfPersonalMode(forceInstallIfMissing: Boolean = false): Boolean {
        val cfg = getSavedConfig()
        if (!cfg.isPersonalServerEnabled || !cfg.hasValidCredentials) {
            return true
        }
        val currentSession = sshSession
        if (currentSession != null && currentSession.isConnected && activeLocalProxyPort > 0) {
            return true
        }
        return mutex.withLock {
            val recheck = sshSession
            if (recheck != null && recheck.isConnected && activeLocalProxyPort > 0) {
                return@withLock true
            }
            withContext(Dispatchers.IO) {
                try {
                    _status.update {
                        it.copy(
                            modeChoice = ServerModeChoice.PERSONAL_SERVER,
                            isConnecting = true,
                            statusDetail = "در حال اتصال مجدد تونل SSH به ${cfg.sshHost}…",
                            lastError = null,
                        )
                    }
                    val session = openSshSession(cfg.sshHost, cfg.sshPort, cfg.sshUsername, cfg.sshPassword)
                    sshSession = session
                    val portCheck = execRemote(
                        session,
                        "ss -lnt 2>/dev/null | grep -q ':$REMOTE_PROXY_PORT ' || netstat -lnt 2>/dev/null | grep -q ':$REMOTE_PROXY_PORT ' || echo MISSING",
                        timeoutMs = 10_000,
                    ).output
                    if (forceInstallIfMissing || portCheck.contains("MISSING") || !cfg.remoteProxyDeployed) {
                        val privPrefix = resolvePrivilegePrefix(session, cfg.sshUsername, cfg.sshPassword)
                        deployRemoteProxyService(session, privPrefix)
                    }
                    val bound = session.setPortForwardingL("127.0.0.1", 0, "127.0.0.1", REMOTE_PROXY_PORT)
                    activeLocalProxyPort = bound
                    applyWebViewProxyOverride(bound)
                    _status.update {
                        it.copy(
                            modeChoice = ServerModeChoice.PERSONAL_SERVER,
                            isConnecting = false,
                            isTunnelActive = true,
                            localTunnelPort = bound,
                            remoteIpCountry = cfg.remoteIpCountry,
                            statusDetail = "متصل به سرور شخصی (${cfg.remoteIpCountry.ifBlank { cfg.sshHost }})",
                            lastError = null,
                        )
                    }
                    AppLogger.info("VPS", "تونل SSH به سرور شخصی مجدداً برقرار شد (127.0.0.1:$bound)")
                    true
                } catch (e: Exception) {
                    disconnectTunnelInternal()
                    val msg = e.message ?: "خطا در برقراری تونل SSH"
                    AppLogger.error("VPS", "عدم موفقیت در اتصال مجدد به سرور شخصی", msg)
                    _status.update {
                        it.copy(
                            isConnecting = false,
                            isTunnelActive = false,
                            localTunnelPort = 0,
                            statusDetail = "خطای اتصال به سرور شخصی: $msg",
                            lastError = msg,
                        )
                    }
                    false
                }
            }
        }
    }

    private fun openSshSession(
        host: String,
        port: Int,
        username: String,
        password: String,
    ): Session {
        val jsch = JSch()
        val session = jsch.getSession(username, host, port)
        session.setPassword(password)
        session.userInfo = object : UserInfo {
            override fun getPassphrase(): String = ""
            override fun getPassword(): String = password
            override fun promptPassword(message: String?): Boolean = true
            override fun promptPassphrase(message: String?): Boolean = false
            override fun promptYesNo(message: String?): Boolean = true
            override fun showMessage(message: String?) {}
        }
        session.setConfig("StrictHostKeyChecking", "no")
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive,publickey")
        session.serverAliveInterval = 20_000
        session.serverAliveCountMax = 3
        session.connect(18_000)
        return session
    }

    private fun resolvePrivilegePrefix(session: Session, username: String, password: String): String {
        val uid = execRemote(session, "id -u", timeoutMs = 8_000).output.trim()
        if (uid == "0" || username == "root") return ""
        val escapedPass = password.replace("'", "'\"'\"'")
        return "echo '$escapedPass' | sudo -S -p ''"
    }

    private fun deployRemoteProxyService(session: Session, privPrefix: String) {
        val cSourceB64 = Base64.encodeToString(REMOTE_C_PROXY_SOURCE.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val pySourceB64 = Base64.encodeToString(REMOTE_PY_PROXY_SOURCE.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val script = """
            $privPrefix sh -c '
            mkdir -p /opt/instacomment
            echo "$cSourceB64" | base64 -d > /opt/instacomment/ic_proxy.c
            echo "$pySourceB64" | base64 -d > /opt/instacomment/ic_proxy.py
            chmod +x /opt/instacomment/ic_proxy.py
            TARGET_CMD=""
            if command -v gcc >/dev/null 2>&1 && gcc -O2 -pthread /opt/instacomment/ic_proxy.c -o /opt/instacomment/ic_proxy 2>/opt/instacomment/build.log; then
              chmod +x /opt/instacomment/ic_proxy
              TARGET_CMD="/opt/instacomment/ic_proxy $REMOTE_PROXY_PORT"
            elif command -v python3 >/dev/null 2>&1; then
              TARGET_CMD="/usr/bin/python3 /opt/instacomment/ic_proxy.py $REMOTE_PROXY_PORT"
            else
              echo "NO_RUNTIME_FOUND"
              exit 1
            fi
            if command -v systemctl >/dev/null 2>&1 && [ -d /run/systemd/system ]; then
              cat <<EOF >/etc/systemd/system/instacomment-proxy.service
[Unit]
Description=InstaComment Personal Tunnel Proxy
After=network.target

[Service]
Type=simple
ExecStart=${'$'}TARGET_CMD
Restart=always
RestartSec=2
LimitNOFILE=65535

[Install]
WantedBy=multi-user.target
EOF
              systemctl daemon-reload
              systemctl enable instacomment-proxy >/dev/null 2>&1 || true
              systemctl restart instacomment-proxy
            else
              pkill -f "ic_proxy" >/dev/null 2>&1 || true
              nohup ${'$'}TARGET_CMD </dev/null >/opt/instacomment/proxy.log 2>&1 &
            fi
            sleep 1
            '
        """.trimIndent()
        val res = execRemote(session, script, timeoutMs = 45_000)
        if (res.exitStatus != 0 && res.output.contains("NO_RUNTIME_FOUND")) {
            throw IllegalStateException("سرور فاقد gcc و python3 است و نصب خودکار ناموفق بود.")
        }
    }

    private data class RemoteExecResult(val exitStatus: Int, val output: String)

    private fun execRemote(session: Session, command: String, timeoutMs: Int = 25_000): RemoteExecResult {
        val channel = session.openChannel("exec") as ChannelExec
        val out = ByteArrayOutputStream()
        channel.setCommand(command)
        channel.inputStream = null
        channel.outputStream = out
        channel.setErrStream(out)
        channel.connect(12_000)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!channel.isClosed && System.currentTimeMillis() < deadline) {
            Thread.sleep(60L)
        }
        val code = if (channel.isClosed) channel.exitStatus else -1
        val text = out.toString(Charsets.UTF_8.name())
        channel.disconnect()
        return RemoteExecResult(code, text)
    }

    private fun disconnectTunnelInternal() {
        activeLocalProxyPort = 0
        runCatching { sshSession?.disconnect() }
        sshSession = null
    }

    private suspend fun applyWebViewProxyOverride(port: Int) {
        withContext(Dispatchers.Main) {
            runCatching {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return@runCatching
                val executor = Executor { cmd -> cmd.run() }
                if (port > 0) {
                    val config = ProxyConfig.Builder()
                        .addProxyRule("127.0.0.1:$port")
                        .addBypassRule("127.0.0.1")
                        .addBypassRule("localhost")
                        .addBypassRule("<-loopback>")
                        .build()
                    ProxyController.getInstance().setProxyOverride(config, executor) {}
                } else {
                    ProxyController.getInstance().clearProxyOverride(executor) {}
                }
            }.onFailure { err ->
                AppLogger.warn("VPS-WebView", "عدم امکان اعمال پروکسی روی WebView", err.message.orEmpty())
            }
        }
    }

    companion object {
        private const val REMOTE_PROXY_PORT = 18888

        @Volatile
        private var INSTANCE: PersonalServerManager? = null

        fun getInstance(context: Context): PersonalServerManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: PersonalServerManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        private val REMOTE_C_PROXY_SOURCE = """
            #include <arpa/inet.h>
            #include <errno.h>
            #include <netdb.h>
            #include <netinet/in.h>
            #include <netinet/tcp.h>
            #include <poll.h>
            #include <pthread.h>
            #include <signal.h>
            #include <stdio.h>
            #include <stdlib.h>
            #include <string.h>
            #include <sys/socket.h>
            #include <unistd.h>

            static int connect_host(const char *host, const char *port) {
                struct addrinfo hints, *res = NULL, *p = NULL;
                memset(&hints, 0, sizeof(hints));
                hints.ai_family = AF_UNSPEC;
                hints.ai_socktype = SOCK_STREAM;
                if (getaddrinfo(host, port, &hints, &res) != 0) return -1;
                int fd = -1;
                for (p = res; p != NULL; p = p->ai_next) {
                    fd = socket(p->ai_family, p->ai_socktype, p->ai_protocol);
                    if (fd < 0) continue;
                    int one = 1;
                    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));
                    if (connect(fd, p->ai_addr, p->ai_addrlen) == 0) break;
                    close(fd);
                    fd = -1;
                }
                freeaddrinfo(res);
                return fd;
            }

            static void relay_both(int cfd, int rfd) {
                struct pollfd fds[2];
                fds[0].fd = cfd; fds[0].events = POLLIN;
                fds[1].fd = rfd; fds[1].events = POLLIN;
                char buf[32768];
                while (1) {
                    int rc = poll(fds, 2, 120000);
                    if (rc <= 0) break;
                    for (int i = 0; i < 2; i++) {
                        if (fds[i].revents & (POLLIN | POLLHUP | POLLERR)) {
                            ssize_t n = recv(fds[i].fd, buf, sizeof(buf), 0);
                            if (n <= 0) return;
                            int dst = (i == 0) ? rfd : cfd;
                            ssize_t off = 0;
                            while (off < n) {
                                ssize_t w = send(dst, buf + off, (size_t)(n - off), MSG_NOSIGNAL);
                                if (w <= 0) return;
                                off += w;
                            }
                        }
                    }
                }
            }

            static void *handle_client(void *arg) {
                int cfd = *(int *)arg;
                free(arg);
                char req[16384];
                ssize_t total = 0;
                while (total < (ssize_t)sizeof(req) - 1) {
                    ssize_t n = recv(cfd, req + total, (size_t)(sizeof(req) - 1 - total), 0);
                    if (n <= 0) { close(cfd); return NULL; }
                    total += n;
                    req[total] = '\0';
                    if (strstr(req, "\r\n\r\n") != NULL) break;
                }
                char method[32] = {0}, target[4096] = {0}, proto[32] = {0};
                if (sscanf(req, "%31s %4095s %31s", method, target, proto) != 3) {
                    close(cfd);
                    return NULL;
                }
                if (strcasecmp(method, "CONNECT") == 0) {
                    char host[512] = {0}, port[16] = "443";
                    char *colon = strrchr(target, ':');
                    if (colon && strlen(colon + 1) < sizeof(port)) {
                        size_t hlen = (size_t)(colon - target);
                        if (hlen >= sizeof(host)) hlen = sizeof(host) - 1;
                        memcpy(host, target, hlen);
                        snprintf(port, sizeof(port), "%s", colon + 1);
                    } else {
                        snprintf(host, sizeof(host), "%s", target);
                    }
                    int rfd = connect_host(host, port);
                    if (rfd < 0) {
                        const char *err = "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n";
                        send(cfd, err, strlen(err), MSG_NOSIGNAL);
                        close(cfd);
                        return NULL;
                    }
                    const char *ok = "HTTP/1.1 200 Connection Established\r\nProxy-Agent: InstaComment/2.1\r\n\r\n";
                    send(cfd, ok, strlen(ok), MSG_NOSIGNAL);
                    relay_both(cfd, rfd);
                    close(rfd);
                    close(cfd);
                    return NULL;
                }
                char *p = strstr(target, "://");
                char host[512] = {0}, port[16] = "80";
                const char *path = "/";
                if (p) {
                    char *hstart = p + 3;
                    char *pend = strchr(hstart, '/');
                    size_t hlen = pend ? (size_t)(pend - hstart) : strlen(hstart);
                    if (hlen >= sizeof(host)) hlen = sizeof(host) - 1;
                    memcpy(host, hstart, hlen);
                    if (pend) path = pend;
                }
                char *colon = strrchr(host, ':');
                if (colon) {
                    *colon = '\0';
                    snprintf(port, sizeof(port), "%s", colon + 1);
                }
                int rfd = connect_host(host, port);
                if (rfd < 0) {
                    close(cfd);
                    return NULL;
                }
                char *hdr_end = strstr(req, "\r\n");
                char out_hdr[4608];
                snprintf(out_hdr, sizeof(out_hdr), "%s %s %s\r\n", method, path, proto);
                send(rfd, out_hdr, strlen(out_hdr), MSG_NOSIGNAL);
                if (hdr_end) {
                    ssize_t rest = total - (hdr_end + 2 - req);
                    if (rest > 0) send(rfd, hdr_end + 2, (size_t)rest, MSG_NOSIGNAL);
                }
                relay_both(cfd, rfd);
                close(rfd);
                close(cfd);
                return NULL;
            }

            int main(int argc, char **argv) {
                signal(SIGPIPE, SIG_IGN);
                int port = (argc > 1) ? atoi(argv[1]) : 18888;
                int sfd = socket(AF_INET, SOCK_STREAM, 0);
                int yes = 1;
                setsockopt(sfd, SOL_SOCKET, SO_REUSEADDR, &yes, sizeof(yes));
                struct sockaddr_in addr;
                memset(&addr, 0, sizeof(addr));
                addr.sin_family = AF_INET;
                addr.sin_addr.s_addr = inet_addr("127.0.0.1");
                addr.sin_port = htons((uint16_t)port);
                if (bind(sfd, (struct sockaddr *)&addr, sizeof(addr)) != 0 || listen(sfd, 256) != 0) {
                    return 1;
                }
                while (1) {
                    int *cfd = malloc(sizeof(int));
                    *cfd = accept(sfd, NULL, NULL);
                    if (*cfd < 0) { free(cfd); continue; }
                    pthread_t tid;
                    pthread_attr_t attr;
                    pthread_attr_init(&attr);
                    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
                    if (pthread_create(&tid, &attr, handle_client, cfd) != 0) {
                        close(*cfd);
                        free(cfd);
                    }
                    pthread_attr_destroy(&attr);
                }
                return 0;
            }
        """.trimIndent()

        private val REMOTE_PY_PROXY_SOURCE = """
            import asyncio, sys

            async def pipe(r, w):
                try:
                    while True:
                        d = await r.read(32768)
                        if not d:
                            break
                        w.write(d)
                        await w.drain()
                except Exception:
                    pass
                finally:
                    w.close()

            async def handle(cr, cw):
                try:
                    head = await cr.readuntil(b"\r\n\r\n")
                    line = head.split(b"\r\n", 1)[0].decode("latin1")
                    method, target, proto = line.split(" ", 2)
                    if method.upper() == "CONNECT":
                        h, p = (target.rsplit(":", 1) if ":" in target else (target, "443"))
                        rr, rw = await asyncio.open_connection(h, int(p))
                        cw.write(b"HTTP/1.1 200 Connection Established\r\n\r\n")
                        await cw.drain()
                        await asyncio.gather(pipe(cr, rw), pipe(rr, cw))
                    else:
                        cw.close()
                except Exception:
                    cw.close()

            async def main(port):
                srv = await asyncio.start_server(handle, "127.0.0.1", port)
                async with srv:
                    await srv.serve_forever()

            if __name__ == "__main__":
                asyncio.run(main(int(sys.argv[1]) if len(sys.argv) > 1 else 18888))
        """.trimIndent()
    }
}
