package com.example.ativador_unitvfree

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.util.Base64
import android.util.Log
import androidx.core.app.ServiceCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/* ============================ diagnóstico ============================ */
object LrmDiag {
    fun log(context: Context, message: String) {
        runCatching {
            val file = File(Environment.getExternalStorageDirectory(), "Download/remote_manager.log")
            file.appendText("${System.currentTimeMillis()} $message\n")
        }
    }
}

/* ============================ util ============================ */
object Crypto {
    fun sha256(bytes: ByteArray): String = sha256Bytes(bytes).hex()
    fun sha256Bytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)
    fun hmac(secret: ByteArray, data: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).hex()
    }
    fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
    fun token(bytes: Int = 32): String = Base64.encodeToString(
        ByteArray(bytes).also { SecureRandom().nextBytes(it) },
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    )
    fun safeFile(root: File, requested: String?): File? {
        val r = root.canonicalFile
        val p = if (requested.isNullOrBlank() || requested == "/") r
        else File(if (requested.startsWith("/")) requested else File(r, requested).absolutePath)
        val f = p.canonicalFile
        return if (f == r || f.path.startsWith(r.path + File.separator)) f else null
    }
    fun mime(name: String): String = when (name.substringAfterLast('.').lowercase()) {
        "html" -> "text/html; charset=UTF-8"
        "js" -> "application/javascript; charset=UTF-8"
        "css" -> "text/css; charset=UTF-8"
        "json" -> "application/json; charset=UTF-8"
        "txt", "md", "kt", "java", "xml" -> "text/plain; charset=UTF-8"
        "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "gif" -> "image/gif"
        "pdf" -> "application/pdf"; "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}

/* ============================ http ============================ */
data class Req(
    val method: String, val path: String, val query: Map<String, String>,
    val headers: Map<String, String>, val body: ByteArray,
    val target: String = path,
) {
    fun h(name: String): String? = headers[name.lowercase()]
    fun text(): String = String(body, Charsets.UTF_8)
}

class Resp(var status: Int = 200, var body: ByteArray = ByteArray(0)) {
    val headers = LinkedHashMap<String, String>()
    fun h(k: String, v: String): Resp { headers[k] = v; return this }
    fun json(s: String, code: Int = 200): Resp =
        h("Content-Type", "application/json; charset=UTF-8").also { status = code; body = s.toByteArray() }
    fun text(s: String, code: Int = 200): Resp =
        h("Content-Type", "text/plain; charset=UTF-8").also { status = code; body = s.toByteArray() }
    fun bytes(b: ByteArray, type: String, code: Int = 200): Resp =
        h("Content-Type", type).also { status = code; body = b }
    companion object {
        fun reason(s: Int) = when (s) {
            200 -> "OK"; 201 -> "Created"; 204 -> "No Content"; 206 -> "Partial Content"
            304 -> "Not Modified"; 400 -> "Bad Request"; 401 -> "Unauthorized"
            403 -> "Forbidden"; 404 -> "Not Found"; 405 -> "Method Not Allowed"
            409 -> "Conflict"; 416 -> "Range Not Satisfiable"; 500 -> "Internal Server Error"
            else -> "Unknown"
        }
    }
}

class HttpServer(private val context: Context, private val port: Int, private val handler: (Req) -> Resp) {
    private val running = AtomicBoolean(false)
    private var socket: ServerSocket? = null
    private val pool = Executors.newFixedThreadPool(4) { r ->
        Thread(r, "lrm-http-${System.identityHashCode(r)}").apply { isDaemon = true }
    }
    private var acceptThread: Thread? = null
    val isRunning get() = running.get()
    @Volatile var isBound: Boolean = false
        private set
    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptThread = Thread({
            try {
                val ss = ServerSocket().apply { bind(InetSocketAddress(port)) }
                socket = ss
                isBound = true
                LrmDiag.log(context, "HTTP bound on port $port")
                Thread {
                    while (running.get()) {
                        LrmDiag.log(context, "heartbeat port=$port")
                        try { Thread.sleep(10_000) } catch (_: InterruptedException) { break }
                    }
                }.apply { isDaemon = true }.start()
                pool.execute {
                    try {
                        Socket("127.0.0.1", port).use { s ->
                            s.soTimeout = 2_000
                            s.getOutputStream().write(
                                "GET / HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray()
                            )
                            s.getOutputStream().flush()
                            val first = s.getInputStream().bufferedReader().readLine()
                            LrmDiag.log(context, "selftest response: $first")
                        }
                    } catch (e: Exception) {
                        LrmDiag.log(context, "selftest fail: ${e.javaClass.simpleName}: ${e.message}")
                    }
                }
                while (running.get()) {
                    try {
                        val client = ss.accept()
                        pool.execute {
                            try { handle(client) }
                            catch (e: Exception) { if (running.get()) Log.w(TAG, "conn: ${e.message}") }
                        }
                    } catch (e: Exception) {
                        if (running.get()) Log.w(TAG, "accept: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "start", e)
                LrmDiag.log(context, "HTTP bind failed: ${e.message}")
                isBound = false
                running.set(false)
            }
        }, "lrm-accept").apply { isDaemon = true }.also { it.start() }
    }
    fun stop() {
        running.set(false)
        isBound = false
        LrmDiag.log(context, "HTTP stop requested")
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        acceptThread?.interrupt()
        acceptThread = null
        pool.shutdownNow()
    }
    private fun handle(s: Socket) {
        try {
            s.soTimeout = 30_000
            val input = BufferedInputStream(s.getInputStream())
            val line = readLine(input) ?: return
            val parts = line.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val target = parts[1]
            val headers = HashMap<String, String>()
            while (true) {
                val l = readLine(input) ?: break
                if (l.isEmpty()) break
                val i = l.indexOf(':')
                if (i > 0) headers[l.substring(0, i).lowercase()] = l.substring(i + 1).trim()
            }
            val len = headers["content-length"]?.toIntOrNull() ?: 0
            val buf = ByteArray(len.coerceAtMost(64 * 1024 * 1024))
            var n = 0
            while (n < buf.size) {
                val k = input.read(buf, n, buf.size - n)
                if (k <= 0) break
                n += k
            }
            val body = if (n == buf.size) buf else buf.copyOf(n)
            val qi = target.indexOf('?')
            val rawPath = if (qi >= 0) target.substring(0, qi) else target
            val query = HashMap<String, String>()
            if (qi >= 0) target.substring(qi + 1).split('&').filter { it.isNotEmpty() }.forEach {
                val kv = it.split('=', limit = 2)
                query[dec(kv[0])] = if (kv.size > 1) dec(kv[1]) else ""
            }
            val req = Req(method, dec(rawPath), query, headers, body, target)
            var res = try { handler(req) }
            catch (e: Exception) { Resp(500).text("error: ${e.message}", 500) }
            if (method == "OPTIONS") res = Resp(204)
            cors(res)
            write(s, res)
        } catch (e: Exception) { Log.w(TAG, "conn: ${e.message}") }
        finally { try { s.close() } catch (_: Exception) {} }
    }
    private fun readLine(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() > 0) out.toString("ISO-8859-1") else null
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString("ISO-8859-1")
    }
    private fun dec(s: String) = try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }
    private fun cors(r: Resp) {
        r.h("Access-Control-Allow-Origin", "*")
        r.h("Access-Control-Allow-Methods", "GET, HEAD, POST, PUT, DELETE, OPTIONS")
        r.h("Access-Control-Allow-Headers",
            "Content-Type, If-None-Match, Range, X-MT-Auth-Device, X-MT-Auth-Timestamp, " +
            "X-MT-Auth-Nonce, X-MT-Auth-Content-SHA256, X-MT-Auth-Signature, X-MT-Text-Parameters-Token")
        r.h("Access-Control-Expose-Headers",
            "ETag, X-MT-Icon-State, Accept-Ranges, Content-Disposition, Content-Range, " +
            "X-MT-Preview-Time, Content-Length, X-MT-Auth-Error-Code, Date")
    }
    private fun write(s: Socket, r: Resp) {
        val out = BufferedOutputStream(s.getOutputStream())
        out.write("HTTP/1.1 ${r.status} ${Resp.reason(r.status)}\r\n".toByteArray(Charsets.ISO_8859_1))
        r.headers.putIfAbsent("Content-Length", r.body.size.toString())
        val df = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        df.timeZone = TimeZone.getTimeZone("GMT")
        r.headers.putIfAbsent("Date", df.format(Date()))
        r.headers.putIfAbsent("Connection", "close")
        r.headers.putIfAbsent("Cache-Control", "no-store")
        r.headers.forEach { (k, v) -> out.write("$k: $v\r\n".toByteArray(Charsets.ISO_8859_1)) }
        out.write("\r\n".toByteArray(Charsets.ISO_8859_1))
        out.write(r.body); out.flush()
    }
    private companion object { const val TAG = "LrmHttp" }
}

/* ============================ auth ============================ */
data class Device(
    val id: String, val name: String, val x: String, val y: String,
    val secretB64: String, val created: Long, val expires: Long, val trust: Boolean
) {
    val secret: ByteArray get() = Base64.decode(secretB64, Base64.URL_SAFE)
}

class AuthManager(private val ctx: Context) {
    companion object {
        const val KEY_CUSTOM_CODE = "custom_pairing_code"
        const val KEY_AUTO_START = "auto_start"
        const val KEY_INITIAL_PATH = "initial_path"
        private const val AUTH_PREFIX = "MT-REMOTE-AUTH-v1"
    }
    private val prefs = ctx.getSharedPreferences("lrm_auth", Context.MODE_PRIVATE)
    private val settings = ctx.getSharedPreferences("lrm_settings", Context.MODE_PRIVATE)
    private val devices = ConcurrentHashMap<String, Device>()
    private val nonces = ConcurrentHashMap<String, Long>()
    @Volatile var pairingCode: String? = null
    @Volatile var pairingUntil = 0L

    init {
        try {
            JSONArray(prefs.getString("devices", "[]") ?: "[]").let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val d = Device(
                        o.getString("id"), o.optString("name", "browser"),
                        o.getString("x"), o.getString("y"),
                        o.getString("secret"), o.getLong("created"),
                        o.getLong("expires"), o.optBoolean("trust", false)
                    )
                    devices[d.id] = d
                }
            }
        } catch (_: Exception) {}
    }

    private fun save() {
        val arr = JSONArray()
        devices.values.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("name", it.name); put("x", it.x); put("y", it.y)
                put("secret", it.secretB64); put("created", it.created)
                put("expires", it.expires); put("trust", it.trust)
            })
        }
        prefs.edit().putString("devices", arr.toString()).apply()
    }

    fun newCode(): JSONObject {
        val custom = settings.getString(KEY_CUSTOM_CODE, "").orEmpty().trim()
        val code = if (custom.isNotEmpty()) custom else (100000..999999).random().toString()
        pairingCode = code
        pairingUntil = if (custom.isNotEmpty()) Long.MAX_VALUE
        else System.currentTimeMillis() + 300_000L
        return JSONObject().put("code", code).put("expiresAt", pairingUntil)
    }

    fun status(): JSONObject = JSONObject().apply {
        put("paired", devices.isNotEmpty())
        put("deviceCount", devices.size)
        put("pairingExpiresInMs", maxOf(0L, pairingUntil - System.currentTimeMillis()))
        put("pairingActive", pairingCode != null && System.currentTimeMillis() < pairingUntil)
        put("pairingExpiresAt", pairingUntil)
    }

    fun pair(body: JSONObject): JSONObject? {
        val code = body.optString("code", "")
        val now = System.currentTimeMillis()
        if (code.isEmpty() || code != pairingCode || now > pairingUntil) return null
        val pk = body.optJSONObject("publicKey") ?: return null
        val x = pk.optString("x", "")
        val y = pk.optString("y", "")
        if (x.isBlank() || y.isBlank()) return null
        val hints = body.optJSONObject("clientHints")
        val name = hints?.optString("platform", "")?.ifEmpty { "browser" } ?: "browser"
        val id = Crypto.token(12)
        val d = Device(id, name, x, y, Crypto.token(32), now, now + 86_400_000L,
            body.optBoolean("trust", false))
        devices[id] = d
        val custom = settings.getString(KEY_CUSTOM_CODE, "").orEmpty().trim()
        if (custom.isEmpty()) {
            pairingCode = null
            pairingUntil = 0
        }
        save()
        return JSONObject().put("deviceId", id).put("expiresAt", d.expires)
    }

    fun devicesJson(): JSONArray {
        val a = JSONArray()
        devices.values.sortedBy { it.created }.forEach {
            a.put(JSONObject().put("deviceId", it.id).put("name", it.name)
                .put("createdAt", it.created).put("expiresAt", it.expires))
        }
        return a
    }

    fun revoke(id: String) { devices.remove(id); save() }

    private fun publicKey(d: Device): java.security.PublicKey? = try {
        val xb = BigInteger(1, Base64.decode(d.x, Base64.URL_SAFE))
        val yb = BigInteger(1, Base64.decode(d.y, Base64.URL_SAFE))
        val spec = java.security.spec.ECGenParameterSpec("secp256r1")
        val params = java.security.AlgorithmParameters.getInstance("EC")
        params.init(spec)
        val ec = params.getParameterSpec(java.security.spec.ECParameterSpec::class.java)
        val kf = java.security.KeyFactory.getInstance("EC")
        kf.generatePublic(java.security.spec.ECPublicKeySpec(java.security.spec.ECPoint(xb, yb), ec))
    } catch (e: Exception) {
        LrmDiag.log(ctx, "publicKey fail: ${e.message}")
        null
    }

    fun verify(req: Req): Boolean {
        fun fail(reason: String): Boolean {
            LrmDiag.log(ctx, "verify fail [$reason] path=${req.target}")
            return false
        }
        val id = req.h("x-mt-auth-device") ?: return fail("no device header")
        val d = devices[id] ?: return fail("unknown device $id")
        val now = System.currentTimeMillis()
        if (now > d.expires) return fail("device expired")
        val ts = req.h("x-mt-auth-timestamp")?.toLongOrNull() ?: return fail("no timestamp")
        if (abs(now - ts) > 300_000L) return fail("clock skew now=$now ts=$ts")
        val nonce = req.h("x-mt-auth-nonce") ?: return fail("no nonce")
        val expired = nonces.entries.filter { it.value < now }.map { it.key }
        expired.forEach { nonces.remove(it) }
        if (nonces.putIfAbsent(nonce, now + 600_000L) != null) return fail("replay nonce")
        val contentHash = req.h("x-mt-auth-content-sha256")
            ?: Base64.encodeToString(Crypto.sha256Bytes(req.body), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val payload = listOf(
            AUTH_PREFIX, req.method.uppercase(), req.target, ts.toString(), nonce, contentHash
        ).joinToString("\n")
        val sig = req.h("x-mt-auth-signature") ?: return fail("no signature")
        val key = publicKey(d) ?: return fail("bad public key")
        return try {
            val verifier = java.security.Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(key)
            verifier.update(payload.toByteArray(Charsets.UTF_8))
            val ok = verifier.verify(Base64.decode(sig, Base64.URL_SAFE))
            if (!ok) LrmDiag.log(ctx, "verify fail [bad signature] payload=$payload sig=$sig hash=$contentHash dev=$id ts=$ts nonce=$nonce")
            ok
        } catch (e: Exception) {
            fail("exception ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    fun ticket(path: String, ttl: Long = 60_000L): JSONObject {
        val exp = System.currentTimeMillis() + ttl
        val secret = devices.values.firstOrNull()?.secret ?: ByteArray(0)
        return JSONObject().put("ticket", "$exp.${Crypto.hmac(secret, "$path\n$exp")}")
            .put("expiresAt", exp)
    }

    fun ticketOk(path: String, ticket: String): Boolean {
        val p = ticket.split(".", limit = 2)
        if (p.size != 2) return false
        val exp = p[0].toLongOrNull() ?: return false
        if (System.currentTimeMillis() > exp) return false
        val secret = devices.values.firstOrNull()?.secret ?: return false
        return Crypto.hmac(secret, "$path\n$exp").equals(p[1], true)
    }
}

/* ============================ api ============================ */
class Api(private val ctx: Context, private val auth: AuthManager) {
    val root: File = run {
        val settings = ctx.getSharedPreferences("lrm_settings", Context.MODE_PRIVATE)
        val configured = settings.getString(AuthManager.KEY_INITIAL_PATH, "").orEmpty()
        val fallback = Environment.getExternalStorageDirectory()
        if (configured.isBlank()) fallback
        else {
            val f = File(configured)
            if (f.exists() && f.isDirectory) f else fallback
        }
    }
    private val hidden = ctx.getSharedPreferences("lrm_hidden", Context.MODE_PRIVATE)
    private val sort = ctx.getSharedPreferences("lrm_sort", Context.MODE_PRIVATE)
    private data class UpEntry(
        val path: String, val size: Long = 0L, val time: Long = 0L, val isDirectory: Boolean = false
    )
    private data class Up(
        val id: String,
        val targetDir: File,
        val entries: MutableList<UpEntry>,
        var index: Int = 0,
        var armedPath: String = "",
        var armToken: String = "",
        var armSeq: Int = 0,
        var name: String = "",
        var uploaded: Long = 0L,
        var done: Boolean = false,
        var status: String = "running",
        var error: String = "",
        var cancelRequested: Boolean = false,
        val written: MutableList<String> = mutableListOf()
    ) {
        val total: Long get() = entries.fold(0L) { a, e -> a + if (e.isDirectory) 0L else e.size }
        val current: UpEntry? get() = entries.getOrNull(index)
        val nextPath: String get() = current?.takeIf { !it.isDirectory }?.path.orEmpty()
    }
    private val ups = ConcurrentHashMap<String, Up>()
    private val taskSeq = AtomicInteger()
    private data class Transfer(
        val id: String,
        val type: String,
        val paths: MutableList<String>,
        val sourcePath: String = "",
        val targetPath: String = "",
        val replacedName: String = "",
        var moveToRecycleBin: Boolean = false,
        var action: String = "replace",
        var applyAll: Boolean = false,
        var cancelRequested: Boolean = false,
        var done: Boolean = false,
        var status: String = "running",
        var name: String = "",
        var error: String = "",
        val refresh: MutableList<String> = mutableListOf(),
        val invalidate: MutableList<String> = mutableListOf(),
        val moves: MutableList<String> = mutableListOf(),
        val marked: MutableList<String> = mutableListOf()
    )
    private val transfers = ConcurrentHashMap<String, Transfer>()
    private val transferSeq = AtomicInteger()
    private data class ArchiveTicket(val paths: List<String>, val name: String, val exp: Long)
    private val archiveTickets = ConcurrentHashMap<String, ArchiveTicket>()

    fun handle(req: Req): Resp {
        LrmDiag.log(ctx, "API ${req.method} ${req.target}")
        return when (req.path) {
        "/api/debug-js" -> {
            LrmDiag.log(ctx, "JS ERROR ${req.query["msg"]}")
            Resp().json(JSONObject().toString())
        }
        "/api/auth/status" -> {
            val s = auth.status()
            s.put("authRequired", true)
            s.put("pairingAvailable", true)
            Resp().json(s.toString())
        }
        "/api/web-config" -> Resp().json(JSONObject()
            .put("initialPath", root.absolutePath)
            .put("language", "en").toString())
        "/api/auth/pair" -> {
            val body = runCatching { JSONObject(req.text()) }.getOrNull()
                ?: return Resp().json(JSONObject().put("error", "invalid json").put("code", "BAD_REQUEST").toString(), 400)
            LrmDiag.log(ctx, "pair attempt code=${body.optString("code")} expected=${auth.pairingCode} active=${auth.pairingUntil > System.currentTimeMillis()}")
            val device = auth.pair(body) ?: return Resp().json(
                JSONObject().put("error", "invalid code").put("code", "AUTH_PAIR_FAILED").toString(), 401)
            LrmDiag.log(ctx, "pair OK deviceId=${device.optString("deviceId")} x=${body.optJSONObject("publicKey")?.optString("x")} y=${body.optJSONObject("publicKey")?.optString("y")}")
            Resp().json(device.toString())
        }
        "/api/auth/session" -> {
            if (!auth.verify(req)) return Resp().json(
                JSONObject().put("error", "authentication required").put("code", "AUTH_REQUIRED").toString(), 401
            ).h("X-MT-Auth-Error-Code", "AUTH_REQUIRED")
            Resp().json(JSONObject().toString())
        }
        else -> {
            val ticket = req.query["ticket"]
            val ticketOk = when (req.path) {
                "/api/file-content" -> {
                    val f = resolve(p(req))
                    ticket != null && f != null && auth.ticketOk(f.canonicalPath, ticket)
                }
                "/api/file-archive" -> {
                    val t = ticket?.let { archiveTickets[it] }
                    t != null && t.exp > System.currentTimeMillis()
                }
                else -> false
            }
            LrmDiag.log(ctx, "AUTH path=${req.path} ticketOk=$ticketOk")
            if (!ticketOk && !auth.verify(req)) return Resp().json(
                JSONObject().put("error", "authentication required").put("code", "AUTH_REQUIRED").toString(), 401
            ).h("X-MT-Auth-Error-Code", "AUTH_REQUIRED")
            dispatch(req)
        }
        }
    }

    private fun bad(m: String) = Resp().json(JSONObject().put("error", m).put("code", "BAD_REQUEST").toString(), 400)
    private fun ok(o: JSONObject) = Resp().json(o.toString())
    private fun p(req: Req) = req.query["path"] ?: ""

    private val rootCanonical: File by lazy {
        runCatching { root.canonicalFile }.getOrDefault(root.absoluteFile)
    }

    /** Normaliza o caminho sem seguir symlinks; mantém "/" como raiz virtual. */
    private fun normPath(raw: String?): String {
        var s = (raw ?: "").replace('\\', '/')
        while (s.contains("//")) s = s.replace("//", "/")
        val absolute = s.startsWith("/")
        val parts = mutableListOf<String>()
        s.split('/').forEach { seg ->
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        val joined = parts.joinToString("/")
        return when {
            absolute && joined.isEmpty() -> "/"
            absolute -> "/$joined"
            else -> joined
        }
    }

    private fun under(file: File, base: File): Boolean {
        val b = runCatching { base.canonicalFile }.getOrNull() ?: return false
        return file == b || file.path.startsWith(b.path + File.separator)
    }

    /** Pastas que um app comum consegue ler sem root. */
    private val readableRoots: List<File> by lazy {
        listOf(
            File("/data/app"), File("/system"), File("/system_ext"), File("/etc"),
            File("/cust"), File("/mnt"), File("/proc"), File("/product"), File("/vendor"),
            rootCanonical, runCatching { ctx.dataDir.canonicalFile }.getOrDefault(ctx.dataDir)
        ).mapNotNull { runCatching { it.canonicalFile }.getOrNull() }.distinct()
    }

    /**
     * Resolve leitura: storage compartilhado + árvores legíveis pelo app.
     * Caminhos virtuais (/, /data, /data/app, /storage...) são tratados em virtualList().
     */
    private fun resolve(raw: String?): File? {
        val text = raw?.takeIf { it.isNotBlank() } ?: return rootCanonical
        val n = normPath(text)
        when (n) {
            "/", "/storage", "/storage/emulated", "/storage/self",
            "/data", "/data/app", "/data/data" -> return null
        }
        val effective = when (n) {
            "/sdcard", "/storage/self/primary" -> rootCanonical.absolutePath
            else -> n
        }
        val candidate = if (effective.startsWith("/")) File(effective) else File(root, effective)
        val f = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        return if (readableRoots.any { under(f, it) }) f else null
    }

    private fun file(req: Req): File? = resolve(p(req))

    /** Escrita continua restrita ao storage, mesmo quando a leitura é virtual. */
    private fun writable(raw: String?): File? {
        val f = resolve(raw) ?: return null
        return if (under(f, rootCanonical)) f else null
    }

    private fun fmtVirtualTime(t: Long): String =
        SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.getDefault()).format(Date(t))

    private fun virtualJson(
        name: String,
        path: String,
        isFile: Boolean = false,
        size: Long = -1L,
        typeIcon: String = "folder",
        mime: String = "*/*",
        time: Long = System.currentTimeMillis(),
        isLink: Boolean = false,
        linkPath: String? = null,
        recyclable: Boolean = false,
        dynamicCacheKey: String? = null
    ): JSONObject {
        val o = JSONObject()
            .put("isLink", isLink)
            .put("path", path)
            .put("isFile", isFile)
            .put("size", size)
            .put("recyclable", recyclable)
            .put("mime", mime)
            .put("name", name)
            .put("typeIcon", typeIcon)
            .put("time", fmtVirtualTime(time))
        if (linkPath != null) o.put("linkPath", linkPath)
        if (dynamicCacheKey != null) {
            o.put("dynamicIconHint", JSONObject()
                .put("mode", "badge")
                .put("cacheKey", dynamicCacheKey))
        }
        return o
    }

    private fun typeIcon(f: File): String {
        if (f.isDirectory) return "folder"
        return when (f.name.substringAfterLast('.').lowercase()) {
            in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp") -> "image"
            in setOf("mp3", "wav", "ogg", "m4a", "flac") -> "audio"
            in setOf("mp4", "mkv", "avi", "mov", "webm") -> "video"
            in setOf("zip", "rar", "7z", "tar", "gz", "apk") -> "compress"
            in setOf("txt", "json", "xml", "kt", "java", "md", "conf", "config", "properties", "html", "js", "css") -> "text"
            else -> "file"
        }
    }

    private fun itemJson(f: File, shownPath: String? = null, recyclable: Boolean? = null): JSONObject {
        val cp = runCatching { f.canonicalFile.absolutePath }.getOrDefault(f.absolutePath)
        val isLink = cp != f.absolutePath
        val path = shownPath?.let { if (f.isDirectory && !it.endsWith("/")) "$it/" else it }
            ?: (f.absolutePath + if (f.isDirectory) File.separator else "")
        return virtualJson(
            name = f.name,
            path = path,
            isFile = f.isFile,
            size = if (f.isDirectory) -1L else f.length(),
            typeIcon = typeIcon(f),
            mime = if (f.isDirectory) "*/*" else Crypto.mime(f.name),
            time = runCatching { f.lastModified() }.getOrDefault(System.currentTimeMillis()),
            isLink = isLink,
            linkPath = if (isLink) cp else null,
            recyclable = recyclable ?: under(f, rootCanonical)
        )
    }

    private fun boolOrNull(v: String?): Boolean? = when (v?.lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }

    private val sortMethods = setOf("name", "date", "size", "type")

    private fun sortState(key: String, req: Req? = null): Pair<String, Boolean> {
        val method = req?.query?.get("sortMethod")?.takeIf { it in sortMethods }
            ?: sort.getString("$key:method", sort.getString(key, "name")).takeIf { it in sortMethods }
            ?: "name"
        val reverse = boolOrNull(req?.query?.get("sortReverse"))
            ?: sort.getBoolean("$key:reverse", false)
        return method to reverse
    }

    private fun sortedFiles(dir: File, req: Req): List<File> {
        val key = normPath(p(req)).takeIf { it.isNotBlank() } ?: dir.canonicalPath
        val (method, reverse) = sortState(key, req)
        val items = (dir.listFiles() ?: emptyArray()).asList()
        val sorted = when (method) {
            "date" -> items.sortedBy { it.lastModified() }
            "size" -> items.sortedBy { if (it.isDirectory) -1L else it.length() }
            "type" -> items.sortedWith(compareBy<File>({ typeIcon(it) }, { it.name.lowercase() }))
            else -> items.sortedBy { it.name.lowercase() }
        }
        return if (reverse) sorted.asReversed() else sorted
    }

    private fun dirJson(
        dir: File,
        displayName: String = dir.name,
        pathPrefix: String? = null,
        recyclable: Boolean = false,
        dynamicHint: Boolean = false
    ): JSONObject {
        val base = pathPrefix?.trimEnd('/')
        val path = if (base.isNullOrEmpty()) {
            dir.absolutePath + if (dir.absolutePath.endsWith(File.separator)) "" else File.separator
        } else "$base/$displayName/"
        val cp = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        val isLink = cp != dir.absolutePath
        return virtualJson(
            name = displayName,
            path = path,
            time = runCatching { dir.lastModified() }.getOrDefault(System.currentTimeMillis()),
            isLink = isLink,
            linkPath = if (isLink) cp else null,
            recyclable = recyclable,
            dynamicCacheKey = if (dynamicHint) path.trimEnd('/') else null
        )
    }

    /** Árvore virtual estilo MT Manager, sem exigir root. */
    private fun virtualList(n: String, req: Req): Pair<String, JSONArray>? {
        val files = JSONArray()
        val links = mapOf("/etc" to "/system/etc", "/sdcard" to "/storage/self/primary")
        val (_, reverse) = sortState(n, req)
        when (n) {
            "/" -> {
                val known = arrayOf(
                    "/system", "/system_ext", "/etc", "/sdcard", "/storage",
                    "/data", "/cust", "/mnt", "/proc", "/product", "/vendor"
                ).filter { File(it).exists() }
                val ordered = if (reverse) known.sortedDescending() else known.sorted()
                ordered.forEach { item ->
                    val f = File(item)
                    val link = links[item]
                    files.put(virtualJson(
                        name = f.name,
                        path = "$item/",
                        time = runCatching { f.lastModified() }.getOrDefault(0L),
                        isLink = link != null,
                        linkPath = link,
                        recyclable = item == "/sdcard"
                    ))
                }
                return "/" to files
            }
            "/storage" -> {
                val f = File("/storage/emulated")
                if (f.exists()) files.put(dirJson(f, pathPrefix = "/storage"))
                return "/storage/" to files
            }
            "/storage/emulated" -> {
                if (rootCanonical.isDirectory) files.put(dirJson(rootCanonical, "0", "/storage/emulated", true))
                return "/storage/emulated/" to files
            }
            "/storage/self" -> {
                val f = File("/storage/self/primary")
                if (f.exists()) files.put(virtualJson(
                    name = "primary",
                    path = "/storage/self/primary/",
                    time = runCatching { f.lastModified() }.getOrDefault(System.currentTimeMillis())
                ))
                return "/storage/self/" to files
            }
            "/sdcard", "/storage/self/primary" -> return aliasList(n, req)
            "/data" -> {
                val f = File("/data/app")
                if (f.exists()) files.put(dirJson(f, pathPrefix = "/data"))
                return "/data/" to files
            }
            "/data/app" -> {
                val dirs = runCatching {
                    ctx.packageManager.getInstalledPackages(0)
                        .mapNotNull { info -> info.applicationInfo?.sourceDir?.let { File(it).parentFile } }
                        .filter { it.absolutePath.startsWith("/data/app/") }
                        .distinctBy { it.absolutePath }
                        .sortedBy { it.name }
                }.getOrDefault(emptyList())
                val ordered = if (reverse) dirs.asReversed() else dirs
                ordered.forEach { files.put(dirJson(it, pathPrefix = "/data/app", dynamicHint = true)) }
                return "/data/app/" to files
            }
            "/data/data" -> return "/data/data/" to files
        }
        return null
    }

    /** Lista o storage usando o prefixo virtual escolhido, como faz o MT. */
    private fun aliasList(prefix: String, req: Req): Pair<String, JSONArray>? {
        if (!rootCanonical.isDirectory) return null
        val files = JSONArray()
        sortedFiles(rootCanonical, req).forEach {
            files.put(itemJson(it, "${prefix.trimEnd('/')}/${it.name}", true))
        }
        return "${prefix.trimEnd('/')}/" to files
    }

    private fun sid(req: Req): String {
        req.query["taskId"]?.let { return it }
        req.query["sessionId"]?.let { return it }
        return runCatching {
            val b = JSONObject(req.text())
            b.optString("taskId").ifEmpty { b.optString("sessionId") }
        }.getOrDefault("")
    }

    private fun dispatch(req: Req): Resp {
        return when (req.path) {
        "/api/auth/devices" -> {
            if (req.method == "DELETE") {
                val id = req.query["deviceId"] ?: runCatching { JSONObject(req.text()).optString("deviceId") }.getOrDefault("")
                auth.revoke(id)
                ok(JSONObject())
            } else ok(JSONObject().put("devices", auth.devicesJson()))
        }
        "/api/auth/content-ticket" -> {
            val body = runCatching { JSONObject(req.text()) }.getOrNull()
            val path = body?.optString("path")?.ifEmpty { p(req) } ?: p(req)
            val f = resolve(path) ?: return bad("invalid path")
            ok(auth.ticket(f.canonicalPath))
        }
        "/api/auth/archive-ticket" -> {
            val body = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
            val base = body.optString("basePath", p(req))
            val arr = body.optJSONArray("paths") ?: return bad("missing paths")
            val paths = (0 until arr.length()).mapNotNull { i ->
                val v = arr.optString(i)
                val f = resolve(if (v.startsWith("/")) v else "$base/$v")
                f?.canonicalPath
            }
            if (paths.isEmpty()) return bad("missing paths")
            val token = Crypto.token(32)
            val exp = System.currentTimeMillis() + 60_000L
            archiveTickets[token] = ArchiveTicket(paths, body.optString("archiveName", "archive.zip"), exp)
            ok(JSONObject().put("ticket", token).put("expiresAt", exp))
        }
        "/api/files" -> list(req)
        "/api/file-content" -> content(req)
        "/api/file-archive" -> archive(req)
        "/api/file-icon" -> icon(req)
        "/api/text-file" -> text(req)
        "/api/file-rename" -> {
            val path = req.query["path"] ?: return bad("invalid path")
            val newName = req.query["newName"] ?: return bad("invalid name")
            val f = writable(path) ?: return bad("invalid path")
            if (newName.isBlank() || newName.contains('/') || newName.contains('\\')) return bad("invalid name")
            val dst = File(f.parentFile, newName)
            if (dst.exists()) return Resp().json(JSONObject().put("error", "exists").put("code", "ALREADY_EXISTS").toString(), 409)
            if (f.renameTo(dst)) ok(JSONObject().put("path", dst.absolutePath)) else bad("rename failed")
        }
        "/api/file-create" -> {
            val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
            val target = b.optString("targetPath", p(req))
            val name = b.optString("name")
            if (name.isBlank() || name.contains('/') || name.contains('\\')) return bad("invalid name")
            val f = writable(if (target.isBlank()) name else "$target/$name") ?: return bad("invalid path")
            if (f.exists()) return Resp().json(JSONObject().put("error", "exists").put("code", "ALREADY_EXISTS").toString(), 409)
            val done = if (b.optBoolean("isDirectory")) f.mkdirs() else runCatching { f.parentFile?.mkdirs(); f.createNewFile() }.getOrDefault(false)
            if (done) ok(JSONObject().put("path", f.absolutePath)) else bad("create failed")
        }
        "/api/file-property" -> property(req)
        "/api/file-transfer" -> transfer(req)
        "/api/file-upload-session" -> when (req.method) {
            "GET" -> sessionStatus(sid(req)) ?: bad("unknown task")
            "PUT" -> updateSession(req)
            "DELETE" -> cancelSession(req)
            else -> createUpload(req)
        }
        "/api/file-upload-prepare" -> prepare(req)
        "/api/file-upload-begin" -> begin(req)
        "/api/file-upload-content" -> upload(req)
        "/api/file-upload-complete" -> complete(req)
        "/api/file-sort", "/api/file-sort/folder" -> {
            val key = normPath(if (req.path == "/api/file-sort/folder") {
                runCatching { JSONObject(req.text()).optString("path", p(req)) }.getOrDefault(p(req))
            } else p(req))
            if (req.method == "GET" && req.path == "/api/file-sort") {
                val (method, reverse) = sortState(key, req)
                val shown = if (key == "/") "/" else "$key/"
                ok(JSONObject().put("path", shown).put("folder", JSONObject()
                    .put("enabled", sort.getBoolean("$key:enabled", false))
                    .put("method", method)
                    .put("reverse", reverse)))
            } else {
                val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
                val method = b.optString("method", "name").takeIf { it in sortMethods } ?: "name"
                sort.edit()
                    .putString("$key:method", method)
                    .putBoolean("$key:reverse", b.optBoolean("reverse", false))
                    .putBoolean("$key:enabled", b.optBoolean("enabled", req.path == "/api/file-sort/folder"))
                    .apply()
                ok(JSONObject())
            }
        }
        "/api/hidden-files", "/api/hidden-files/list" -> {
            val a = JSONArray(); hiddenSet().forEach { a.put(it) }
            ok(JSONObject().put("paths", a))
        }
        "/api/hidden-files/settings" -> ok(JSONObject().put("enabled", hidden.getBoolean("enabled", true)))
        "/api/hidden-files/hide-selected" -> {
            val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
            val hide = b.optBoolean("hidden", true)
            val a = b.optJSONArray("paths") ?: JSONArray()
            for (i in 0 until a.length()) setHidden(a.getString(i), hide)
            ok(JSONObject())
        }
        else -> Resp().json(JSONObject().put("error", "not found").put("code", "NOT_FOUND").toString(), 404)
        }
    }

    private fun list(req: Req): Resp {
        val n = normPath(p(req))
        val virtual = virtualList(n, req)
        if (virtual != null) {
            LrmDiag.log(ctx, "LIST virtual path=$n items=${virtual.second.length()}")
            return ok(JSONObject().put("path", virtual.first).put("files", virtual.second))
        }
        val dir = file(req) ?: return bad("invalid path")
        if (!dir.isDirectory) return bad("not a directory")
        val files = JSONArray()
        sortedFiles(dir, req).forEach { files.put(itemJson(it)) }
        val normalized = if (dir.absolutePath.endsWith(File.separator)) dir.absolutePath else dir.absolutePath + File.separator
        LrmDiag.log(ctx, "LIST path=$normalized items=${files.length()}")
        return ok(JSONObject().put("path", normalized).put("files", files))
    }

    private fun content(req: Req): Resp {
        val f = file(req) ?: return bad("invalid path")
        if (!f.isFile) return bad("not a file")
        val ticket = req.query["ticket"]
        if (!ticket.isNullOrEmpty() && !auth.ticketOk(f.canonicalPath, ticket)) return Resp().text("bad ticket", 403)
        val etag = "\"${Crypto.sha256("${f.canonicalPath}|${f.lastModified()}|${f.length()}".toByteArray())}\""
        if (req.h("if-none-match") == etag) return Resp(304).h("ETag", etag)
        val total = f.length()
        val disposition = req.query["disposition"] ?: "inline"
        val encoded = URLEncoder.encode(f.name, "UTF-8").replace("+", "%20")
        val cd = "attachment; filename=\"${f.name.replace("\"", "")}\"; filename*=UTF-8''$encoded"
        fun finish(data: ByteArray, code: Int, range: String? = null): Resp {
            val res = Resp().bytes(if (req.method == "HEAD") ByteArray(0) else data, Crypto.mime(f.name), code)
                .h("ETag", etag).h("Accept-Ranges", "bytes")
                .h("X-MT-Preview-Time", (System.currentTimeMillis() / 1000).toString())
                .h("Content-Length", data.size.toString())
            if (disposition == "attachment") res.h("Content-Disposition", cd)
            if (range != null) res.h("Content-Range", range)
            return res
        }
        if (total == 0L) return finish(ByteArray(0), 200)
        var start = 0L; var end = total - 1; var partial = false
        val range = req.h("range")
        if (!range.isNullOrBlank() && range.startsWith("bytes=")) {
            val x = range.removePrefix("bytes=").split("-")
            start = x[0].toLongOrNull() ?: 0
            if (x.size > 1 && x[1].isNotBlank()) end = x[1].toLongOrNull() ?: end
            if (end >= total) end = total - 1
            partial = start <= end
        }
        if (start > end) return Resp(416).text("invalid range", 416)
        return RandomAccessFile(f, "r").use { raf ->
            raf.seek(start)
            val data = ByteArray((end - start + 1).coerceAtMost(64L * 1024 * 1024).toInt())
            raf.readFully(data)
            finish(data, if (partial) 206 else 200, if (partial) "bytes $start-$end/$total" else null)
        }
    }

    private fun archive(req: Req): Resp {
        val ticket = req.query["ticket"]?.let { archiveTickets[it] }
        val files = if (ticket != null && ticket.exp > System.currentTimeMillis()) {
            ticket.paths.mapNotNull { File(it).takeIf { f -> f.exists() } }
        } else {
            val raw = req.query["paths"] ?: p(req)
            raw.split(",").filter { it.isNotBlank() }.mapNotNull { resolve(it) }.filter { it.exists() }
        }
        val name = ticket?.name ?: "archive.zip"
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            files.forEach { f ->
                val list = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.toList() else listOf(f)
                list.forEach {
                    zip.putNextEntry(ZipEntry(it.absolutePath.removePrefix(root.absolutePath)
                        .trimStart(File.separatorChar)))
                    it.inputStream().use { s -> s.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        return Resp().bytes(bos.toByteArray(), "application/zip")
            .h("Content-Disposition", "attachment; filename=\"$name\"")
    }

    private fun icon(req: Req): Resp {
        val f = file(req)
        val state = when { f == null -> "invalid"; !f.exists() -> "missing"; f.isDirectory -> "folder"; else -> "file" }
        val png = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQImWNgYGD4DwABBAEAHnO0nwAAAABJRU5ErkJggg==", Base64.DEFAULT)
        return Resp().bytes(png, "image/png").h("X-MT-Icon-State", state)
    }

    private fun text(req: Req): Resp {
        val f = file(req) ?: return bad("invalid path")
        if (!f.isFile) return bad("not a file")
        return Resp().text(f.readText(Charsets.UTF_8)).h("X-MT-Text-Language", req.query["language"] ?: "")
    }

    private fun rename(req: Req): Resp {
        val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
        val f = writable(b.optString("path")) ?: return bad("invalid path")
        val name = b.optString("newName")
        if (name.isBlank() || name.contains('/') || name.contains('\\')) return bad("invalid name")
        val dst = File(f.parentFile, name)
        if (dst.exists()) return Resp().json(
            JSONObject().put("error", "exists").put("code", "ALREADY_EXISTS").toString(), 409)
        return if (f.renameTo(dst)) ok(JSONObject().put("path", dst.absolutePath)) else bad("rename failed")
    }

    private fun create(req: Req): Resp {
        val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
        val f = writable(b.optString("path")) ?: return bad("invalid path")
        if (f.exists()) return Resp().json(
            JSONObject().put("error", "exists").put("code", "ALREADY_EXISTS").toString(), 409)
        val done = if (b.optString("type") == "dir") f.mkdirs() else runCatching {
            f.parentFile?.mkdirs(); f.createNewFile()
        }.getOrDefault(false)
        return if (done) ok(JSONObject().put("path", f.absolutePath)) else bad("create failed")
    }

    private fun property(req: Req): Resp {
        val f = file(req) ?: return bad("invalid path")
        if (!f.exists()) return bad("missing")
        if (req.method == "POST") {
            val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
            if (b.has("hidden")) setHidden(f.absolutePath, b.getBoolean("hidden"))
            if (b.has("lastModified")) f.setLastModified(b.getLong("lastModified"))
        }
        return ok(JSONObject().put("name", f.name).put("path", f.absolutePath).put("size", f.length())
            .put("lastModified", f.lastModified()).put("canRead", f.canRead())
            .put("canWrite", f.canWrite()).put("hidden", isHidden(f.absolutePath)))
    }

    private fun transfer(req: Req): Resp = when (req.method) {
        "GET" -> transfers[sid(req)]?.let { ok(transferJson(it)) } ?: bad("unknown task")
        "PUT" -> transferUpdate(req)
        "DELETE" -> transferCancel(req)
        else -> createTransfer(req)
    }

    private fun ja(items: List<String>): JSONArray {
        val a = JSONArray()
        items.forEach { a.put(it) }
        return a
    }

    private fun actionTitle(type: String) = when (type) {
        "delete" -> "Deleting…"
        "copy" -> "Copying…"
        "move" -> "Moving…"
        else -> "Transferring…"
    }

    private fun transferJson(t: Transfer, initial: Boolean = false): JSONObject {
        val success = t.done && t.status == "success"
        return JSONObject()
            .put("taskId", t.id)
            .put("type", t.type)
            .put("done", t.done)
            .put("status", t.status)
            .put("title", if (initial || !t.done) "" else actionTitle(t.type))
            .put("name", t.name)
            .put("progress", if (success) 100 else 0)
            .put("remaining", "")
            .put("speed", 0)
            .put("error", t.error)
            .put("refreshDirectories", ja(t.refresh))
            .put("invalidatePrefixes", ja(t.invalidate))
            .put("pathMoves", ja(t.moves))
            .put("markedPaths", ja(t.marked))
    }

    private fun transferPath(t: Transfer, raw: String): File? {
        val path = if (raw.startsWith("/")) raw else {
            val base = t.sourcePath.ifBlank { root.absolutePath }
            "$base/$raw"
        }
        return writable(path)
    }

    private fun createTransfer(req: Req): Resp {
        val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
        val type = b.optString("type", "delete")
        val arr = b.optJSONArray("paths") ?: return bad("missing paths")
        val paths = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val raw = arr.optString(i)
            if (raw.isBlank()) continue
            val f = transferPath(Transfer("", type, mutableListOf(), b.optString("sourcePath")), raw)
                ?: continue
            paths.add(f.absolutePath)
        }
        if (paths.isEmpty()) return bad("missing paths")
        val id = "ft-${transferSeq.incrementAndGet()}"
        val t = Transfer(
            id = id,
            type = type,
            paths = paths,
            sourcePath = b.optString("sourcePath"),
            targetPath = b.optString("targetPath"),
            replacedName = b.optString("replacedName"),
            moveToRecycleBin = b.optBoolean("moveToRecycleBin")
        )
        transfers[id] = t
        val initial = transferJson(t, true)
        LrmDiag.log(ctx, "TRANSFER create id=$id type=$type paths=${paths.size} recycle=${t.moveToRecycleBin}")
        runCatching { executeTransfer(t) }.onFailure { e ->
            t.done = true
            t.status = "failure"
            t.error = e.message ?: "transfer failed"
        }
        return ok(initial)
    }

    private fun executeTransfer(t: Transfer) {
        if (t.cancelRequested) return
        t.name = File(t.paths.firstOrNull().orEmpty()).name
        when (t.type) {
            "delete" -> deleteTransferPaths(t)
            "copy" -> copyTransferPaths(t, false)
            "move" -> copyTransferPaths(t, true)
            else -> throw IllegalArgumentException("unsupported transfer type: ${t.type}")
        }
        t.done = true
        t.status = "success"
    }

    private fun recycleFile(f: File): Boolean {
        val bin = File(Environment.getExternalStorageDirectory(), "MT2/.recycle/LRM")
        if (!bin.mkdirs() && !bin.isDirectory) return false
        var dst = File(bin, f.name)
        var n = 1
        while (dst.exists()) dst = File(bin, "${f.name}.${n++}")
        return f.renameTo(dst)
    }

    private fun deleteTransferPaths(t: Transfer) {
        t.paths.forEach { path ->
            val f = writable(path) ?: return@forEach
            if (!f.exists()) return@forEach
            f.parentFile?.absolutePath?.let { if (!t.refresh.contains(it)) t.refresh.add(it) }
            if (!t.invalidate.contains(f.absolutePath)) t.invalidate.add(f.absolutePath)
            val done = if (t.moveToRecycleBin) recycleFile(f) else f.deleteRecursively()
            if (!done) throw IllegalStateException("delete failed: ${f.absolutePath}")
        }
    }

    private fun copyTransferPaths(t: Transfer, move: Boolean) {
        val dir = writable(t.targetPath.ifBlank { root.absolutePath })
            ?: throw IllegalArgumentException("invalid target path")
        dir.mkdirs()
        if (!t.refresh.contains(dir.absolutePath)) t.refresh.add(dir.absolutePath)
        t.paths.forEach { path ->
            val src = writable(path) ?: return@forEach
            if (!src.exists()) return@forEach
            var name = if (t.paths.size == 1 && t.replacedName.isNotBlank()) t.replacedName else src.name
            if (name.isBlank() || name.contains('/') || name.contains('\\')) name = src.name
            var dst = File(dir, name)
            if (dst.exists()) {
                when (t.action) {
                    "skip" -> return@forEach
                    "keep_both" -> {
                        var n = 1
                        while (dst.exists()) {
                            dst = File(dir, "$name (${n++})")
                        }
                    }
                    else -> if (!dst.deleteRecursively()) {
                        throw IllegalStateException("replace failed: ${dst.absolutePath}")
                    }
                }
            }
            val okCopy = if (src.isDirectory) src.copyRecursively(dst, true) else {
                runCatching { src.copyTo(dst, true) }.isSuccess
            }
            if (!okCopy) throw IllegalStateException("copy failed: ${src.absolutePath}")
            if (move && !src.deleteRecursively()) {
                throw IllegalStateException("move failed: ${src.absolutePath}")
            }
            if (!t.marked.contains(dst.absolutePath)) t.marked.add(dst.absolutePath)
            if (!t.invalidate.contains(src.absolutePath)) t.invalidate.add(src.absolutePath)
        }
    }

    private fun transferUpdate(req: Req): Resp {
        val t = transfers[sid(req)] ?: return bad("unknown task")
        val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
        if (b.has("conflictId")) {
            t.action = b.optString("action", t.action)
            t.applyAll = b.optBoolean("applyAll", t.applyAll)
            t.status = "running"
            t.error = ""
            runCatching { executeTransfer(t) }.onFailure { e ->
                t.done = true
                t.status = "failure"
                t.error = e.message ?: "transfer failed"
            }
        }
        return ok(transferJson(t))
    }

    private fun transferCancel(req: Req): Resp {
        val t = transfers[sid(req)] ?: return ok(JSONObject().put("done", true))
        t.cancelRequested = true
        t.done = true
        t.status = "cancelled"
        return ok(transferJson(t))
    }

    private fun fmtSize(n: Long): String = when {
        n < 1024 -> "${n}B"
        n < 1024 * 1024 -> "${n / 1024}KB"
        n < 1024L * 1024 * 1024 -> "${n / (1024 * 1024)}MB"
        else -> "${n / (1024L * 1024 * 1024)}GB"
    }

    private fun sessionStatus(id: String): Resp? = ups[id]?.let { ok(stateJson(it)) }

    private fun stateJson(u: Up): JSONObject {
        val total = u.total
        val left = (total - u.uploaded).coerceAtLeast(0)
        val progress = if (total <= 0) 100 else ((u.uploaded * 100) / total).toInt().coerceIn(0, 100)
        val o = JSONObject()
            .put("taskId", u.id)
            .put("type", "upload")
            .put("done", u.done)
            .put("status", u.status)
            .put("title", "Enviando…")
            .put("name", u.name)
            .put("progress", progress)
            .put("remaining", "${fmtSize(left)}/${fmtSize(total)}")
            .put("speed", 0)
            .put("error", u.error)
        val rd = JSONArray()
        if (u.done && u.status == "success") rd.put(u.targetDir.absolutePath)
        val mp = JSONArray()
        u.written.forEach { mp.put(it) }
        o.put("refreshDirectories", rd)
            .put("invalidatePrefixes", JSONArray())
            .put("pathMoves", JSONArray())
            .put("markedPaths", mp)
            .put("resumeAction", "none")
            .put("resumePath", "")
            .put("nextUploadPath", if (u.done) "" else u.nextPath)
            .put("armedPath", if (u.done) "" else u.armedPath)
            .put("armToken", if (u.done) "" else u.armToken)
            .put("cancelRequested", u.cancelRequested)
        return o
    }

    private fun createUpload(req: Req): Resp {
        val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
        val target = writable(b.optString("targetPath", p(req))) ?: return bad("invalid path")
        val arr = b.optJSONArray("entries") ?: return bad("missing entries")
        val entries = mutableListOf<UpEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val path = e.optString("path")
            if (path.isBlank()) continue
            entries.add(UpEntry(path, e.optLong("size", 0), e.optLong("time", 0), e.optString("type") == "directory"))
        }
        if (entries.isEmpty()) return bad("missing entries")
        val id = "fu-${taskSeq.incrementAndGet()}"
        ups[id] = Up(id, target, entries)
        LrmDiag.log(ctx, "UPLOAD create id=$id target=${target.absolutePath} entries=${entries.size}")
        return ok(stateJson(ups[id]!!))
    }

    private fun updateSession(req: Req): Resp {
        val u = ups[sid(req)] ?: return bad("unknown task")
        val b = runCatching { JSONObject(req.text()) }.getOrNull() ?: return bad("invalid json")
        if (b.has("cancelRequested")) u.cancelRequested = b.optBoolean("cancelRequested")
        if (b.has("conflictId")) { u.status = "running"; u.error = "" }
        return ok(stateJson(u))
    }

    private fun cancelSession(req: Req): Resp {
        val u = ups[sid(req)] ?: return ok(JSONObject().put("done", true))
        u.cancelRequested = true
        u.done = true
        u.status = "cancelled"
        return ok(stateJson(u))
    }

    private fun prepare(req: Req): Resp {
        val u = ups[sid(req)] ?: return bad("unknown task")
        return ok(stateJson(u))
    }

    private fun begin(req: Req): Resp {
        val u = ups[sid(req)] ?: return bad("unknown task")
        val path = req.query["path"] ?: u.nextPath
        if (path.isBlank()) return bad("missing path")
        u.armedPath = path
        u.armToken = "${u.id}-a${++u.armSeq}"
        u.name = path
        LrmDiag.log(ctx, "UPLOAD begin id=${u.id} path=$path token=${u.armToken}")
        return ok(stateJson(u))
    }

    private fun resolveUpload(u: Up, path: String): File? {
        val combined = if (path.startsWith("/")) path else u.targetDir.absolutePath + File.separator + path
        val f = writable(combined) ?: return null
        val base = u.targetDir.canonicalPath + File.separator
        return if (f.canonicalPath.startsWith(base)) f else null
    }

    private fun upload(req: Req): Resp {
        val u = ups[sid(req)] ?: return bad("unknown task")
        val path = req.query["path"] ?: u.armedPath
        val token = req.query["armToken"].orEmpty()
        if (path.isBlank() || token.isBlank() || path != u.armedPath || token != u.armToken)
            return bad("invalid arm state")
        val target = resolveUpload(u, path) ?: return bad("invalid path")
        return try {
            target.parentFile?.mkdirs()
            RandomAccessFile(target, "rw").use { it.setLength(0); it.write(req.body) }
            u.uploaded += req.body.size
            val abs = target.absolutePath
            if (!u.written.contains(abs)) u.written.add(abs)
            u.index += 1
            u.armedPath = ""
            u.armToken = ""
            LrmDiag.log(ctx, "UPLOAD content id=${u.id} path=$path wrote=${req.body.size} total=${u.uploaded}/${u.total}")
            ok(stateJson(u))
        } catch (e: Exception) { bad("content failed: ${e.message}") }
    }

    private fun complete(req: Req): Resp {
        val u = ups[sid(req)] ?: return bad("unknown task")
        u.done = true
        u.status = "success"
        u.index = u.entries.size
        u.armedPath = ""
        u.armToken = ""
        u.uploaded = u.total
        LrmDiag.log(ctx, "UPLOAD complete id=${u.id} files=${u.written.size}")
        return ok(stateJson(u))
    }

    private fun hiddenSet(): MutableSet<String> =
        hidden.getStringSet("paths", emptySet())?.toMutableSet() ?: mutableSetOf()
    private fun isHidden(path: String) = hiddenSet().contains(path)
    private fun setHidden(path: String, hide: Boolean) {
        val s = hiddenSet()
        if (hide) s.add(path) else s.remove(path)
        hidden.edit().putStringSet("paths", s).apply()
    }
}

class Router(private val web: WebUi, val api: Api) {
    fun handle(req: Req): Resp = when {
        req.path == "/api" || req.path.startsWith("/api/") -> api.handle(req)
        req.method == "HEAD" -> {
            val r = web.handle(req.copy(method = "GET"))
            Resp(r.status, ByteArray(0)).apply { headers.putAll(r.headers) }
        }
        else -> web.handle(req)
    }
}

class WebUi(private val ctx: Context) {
    private val apkPath: String = ctx.applicationInfo.sourceDir

    private fun asset(name: String): ByteArray? = try {
        ZipFile(apkPath).use { zip ->
            val entry = zip.getEntry("assets/$name") ?: return null
            zip.getInputStream(entry).use { it.readBytes() }
        }
    } catch (e: Exception) {
        LrmDiag.log(ctx, "zip asset fail $name: ${e.message}")
        null
    }

    fun handle(req: Req): Resp {
        var name = req.path.trimStart('/').ifEmpty { "index.html" }
        if (name.endsWith("/")) name += "index.html"
        if (name.contains("..") || name.startsWith("/")) name = "index.html"
        val data = asset("web/$name")
        if (data != null) return Resp().bytes(data, Crypto.mime(name))
        LrmDiag.log(ctx, "web asset fail $name")
        val index = asset("web/index.html")
        if (index != null) return Resp().bytes(index, "text/html; charset=UTF-8")
        LrmDiag.log(ctx, "web index fail")
        return Resp(404).text("index.html not found in assets/web", 404)
    }
}

/* ============================ estado compartilhado ============================ */
object RemoteManagerState {
    @Volatile private var authInstance: AuthManager? = null

    /** Instância única do AuthManager: a UI gera o código e o serviço valida o pareamento. */
    fun auth(context: Context): AuthManager {
        authInstance?.let { return it }
        return synchronized(this) {
            authInstance ?: AuthManager(context.applicationContext).also { authInstance = it }
        }
    }

    @Volatile var lastUrl: String? = null
    @Volatile var lastError: String? = null
}

/* ============================ service ============================ */
class RemoteServerService : Service() {
    companion object {
        const val ACTION_START = "com.example.localremote.ACTION_START"
        const val ACTION_STOP = "com.example.localremote.ACTION_STOP"
        const val ACTION_STARTED = "com.example.localremote.ACTION_STARTED"
        const val ACTION_STOPPED = "com.example.localremote.ACTION_STOPPED"
        const val ACTION_FAILED = "com.example.localremote.ACTION_FAILED"
        const val EXTRA_URL = "url"
        const val EXTRA_MESSAGE = "msg"
        const val PREFS = "lrm_settings"
        const val KEY_PORT = "rwmp"
        const val DEFAULT_PORT = 8089
        @Volatile var isRunning: Boolean = false
        private const val TAG = "LrmService"
        private const val CHANNEL = "lrm_server"
        private const val NOTIF_ID = 1007
    }
    private var server: HttpServer? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "Remote Manager", NotificationManager.IMPORTANCE_LOW))
        }
        val auth = RemoteManagerState.auth(this)
        val api = Api(this, auth)
        val port = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_PORT, DEFAULT_PORT)
        server = HttpServer(this, port) { Router(WebUi(this), api).handle(it) }
        LrmDiag.log(this, "service onCreate port=$port")
    }
    override fun onBind(i: Intent?): IBinder? = null
    private fun promoteToForeground(content: String) {
        val notification = notification(content)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this, NOTIF_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                @Suppress("DEPRECATION")
                startForeground(NOTIF_ID, notification)
            }
            LrmDiag.log(this, "startForeground OK")
        } catch (e: Exception) {
            LrmDiag.log(this, "startForeground typed FAIL: ${e.javaClass.simpleName}: ${e.message}")
            try {
                @Suppress("DEPRECATION")
                startForeground(NOTIF_ID, notification)
                LrmDiag.log(this, "startForeground fallback OK")
            } catch (e2: Exception) {
                LrmDiag.log(this, "startForeground fallback FAIL: ${e2.message}")
                throw e2
            }
        }
    }

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        if (i?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val cur = server ?: return START_NOT_STICKY
        LrmDiag.log(this, "onStartCommand action=${i?.action} running=${cur.isRunning}")
        // Obrigatório chamar antes de qualquer trabalho, senão o sistema mata o app.
        runCatching { promoteToForeground(RemoteManagerState.lastUrl ?: "Remote Manager") }
            .onFailure { LrmDiag.log(this, "startForeground inicial FAIL: ${it.message}") }
        try {
            if (!cur.isRunning) {
                cur.start()
                val port = portOf(cur)
                repeat(10) {
                    if (cur.isBound) return@repeat
                    Thread.sleep(50)
                }
                LrmDiag.log(this, "port check bound=${cur.isBound} port=$port")
                if (!cur.isBound) throw IllegalStateException("Falha ao abrir a porta $port")
                (getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                    ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "LrmWifi")?.let {
                        it.acquire(); wifiLock = it
                    }
                (getSystemService(Context.POWER_SERVICE) as? PowerManager)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Lrm:Server")?.let {
                        it.acquire(10 * 60 * 60_000L); wakeLock = it
                    }
                val address = url(port)
                runCatching { promoteToForeground(address) }
                    .onFailure { Log.w(TAG, "startForeground final: ${it.message}") }
                RemoteManagerState.lastUrl = address
                RemoteManagerState.lastError = null
                isRunning = true
                LrmDiag.log(this, "broadcast STARTED url=$address")
                broadcast(ACTION_STARTED, EXTRA_URL, address)
            } else {
                val address = url(portOf(cur))
                RemoteManagerState.lastUrl = address
                RemoteManagerState.lastError = null
                isRunning = true
                broadcast(ACTION_STARTED, EXTRA_URL, address)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar servidor", e)
            isRunning = false
            RemoteManagerState.lastError = e.message ?: "Erro desconhecido"
            LrmDiag.log(this, "FAILED: ${RemoteManagerState.lastError}")
            broadcast(ACTION_FAILED, EXTRA_MESSAGE, RemoteManagerState.lastError)
            stopSelf()
        }
        return START_STICKY
    }
    private fun portOf(h: HttpServer): Int = getSharedPreferences(PREFS, MODE_PRIVATE)
        .getInt(KEY_PORT, DEFAULT_PORT)
    private fun url(port: Int) = "http://${ip()}:$port"
    private fun ip(): String {
        try {
            val w = getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val n = w?.connectionInfo?.ipAddress ?: 0
            if (n != 0) return "%d.%d.%d.%d".format(n and 0xff, n shr 8 and 0xff, n shr 16 and 0xff, n shr 24 and 0xff)
        } catch (_: Exception) {}
        return java.net.NetworkInterface.getNetworkInterfaces().asSequence()
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }?.hostAddress ?: "127.0.0.1"
    }
    private fun notification(content: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val stop = PendingIntent.getService(this, 1, Intent(this, RemoteServerService::class.java)
            .setAction(ACTION_STOP), flags)
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Remote Manager ativo").setContentText(content)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Parar", stop)
            .setOngoing(true).build()
    }
    private fun broadcast(a: String, k: String? = null, v: String? = null) {
        val i = Intent(a).setPackage(packageName)
        if (k != null && v != null) i.putExtra(k, v)
        sendBroadcast(i)
    }
    override fun onDestroy() {
        server?.stop(); server = null
        wifiLock?.runCatching { release() }
        wakeLock?.runCatching { release() }
        isRunning = false
        LrmDiag.log(this, "service onDestroy")
        broadcast(ACTION_STOPPED)
        super.onDestroy()
    }
}


/* ============================ auto-start ============================ */
class RemoteBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences(RemoteServerService.PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(AuthManager.KEY_AUTO_START, false)) return
        val start = Intent(context, RemoteServerService::class.java)
            .setAction(RemoteServerService.ACTION_START)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(start)
            } else {
                @Suppress("DEPRECATION")
                context.startService(start)
            }
        } catch (e: Exception) {
            Log.w("LrmBoot", "auto-start: ${e.message}")
        }
    }
}
