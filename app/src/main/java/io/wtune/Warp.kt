package io.wtune

import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.*
import org.bouncycastle.crypto.digests.Blake2sDigest
import org.bouncycastle.crypto.macs.HMac
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.*
import org.bouncycastle.math.ec.rfc7748.X25519
import org.json.JSONObject
import java.net.*
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.time.Instant

data class Account(val privateKey: String, val peerKey: String, val v4: String, val v6: String)
data class Result(val ip: String, val port: Int, val rtt: Double, val jitter: Double, val loss: Int) {
    val endpoint get() = "$ip:$port"
    val score get() = rtt + 2 * jitter + 10 * loss
}

fun register(): Account {
    val keys = KeyPair()
    val c = URL("https://api.cloudflareclient.com/v0a5641/reg").openConnection() as HttpsURLConnection
    c.sslSocketFactory = SSLContext.getInstance("TLSv1.2").apply { init(null, null, null) }.socketFactory
    c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10000; c.readTimeout = 10000
    c.setRequestProperty("Content-Type", "application/json")
    c.setRequestProperty("User-Agent", "1.1.1.1/6.38.9-5641 (Android 16.0.0)")
    c.setRequestProperty("CF-Client-Version", "a-6.38.9-5641")
    val body = JSONObject().put("key", keys.publicKey.toBase64())
        .put("tos", Instant.now().toString()).put("model", android.os.Build.MODEL).put("locale", "en_US")
        .put("fcm_token", "").put("install_id", "").put("serial_number", "").put("os_version", "16.0.0")
        .put("key_type", "curve25519").put("tunnel_type", "wireguard")
    c.outputStream.use { it.write(body.toString().toByteArray()) }
    check(c.responseCode in 200..299) { "Registration failed: HTTP ${c.responseCode}" }
    var json = JSONObject(c.inputStream.bufferedReader().readText())
    json = json.optJSONObject("result") ?: json
    val conf = json.getJSONObject("config")
    val addr = conf.getJSONObject("interface").getJSONObject("addresses")
    return Account(keys.privateKey.toBase64(), conf.getJSONArray("peers").getJSONObject(0).getString("public_key"),
        addr.getString("v4"), addr.optString("v6"))
}

private val random = SecureRandom()

private fun hash(vararg parts: ByteArray, key: ByteArray? = null, size: Int = 32): ByteArray {
    val d = if (key == null) Blake2sDigest(size * 8) else Blake2sDigest(key, size, null, null)
    parts.forEach { d.update(it, 0, it.size) }
    return ByteArray(size).also { d.doFinal(it, 0) }
}
private fun hmac(key: ByteArray, msg: ByteArray): ByteArray {
    val m = HMac(Blake2sDigest(256)); m.init(KeyParameter(key)); m.update(msg, 0, msg.size)
    return ByteArray(32).also { m.doFinal(it, 0) }
}
private fun kdf2(ck: ByteArray, input: ByteArray): Pair<ByteArray, ByteArray> {
    val prk = hmac(ck, input)
    val a = hmac(prk, byteArrayOf(1))
    return a to hmac(prk, a + byteArrayOf(2))
}
private fun dh(priv: ByteArray, pub: ByteArray) = ByteArray(32).also { X25519.scalarMult(priv, 0, pub, 0, it, 0) }
private fun public(priv: ByteArray) = ByteArray(32).also { X25519.scalarMultBase(priv, 0, it, 0) }
private fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
    val c = ChaCha20Poly1305()
    c.init(true, AEADParameters(KeyParameter(key), 128, ByteArray(12), aad))
    val out = ByteArray(c.getOutputSize(plain.size))
    val n = c.processBytes(plain, 0, plain.size, out, 0)
    c.doFinal(out, n)
    return out
}

/** WireGuard handshake initiation, ported from probe.go. */
private fun initiation(a: Account, index: Int): ByteArray {
    val priv = Key.fromBase64(a.privateKey).bytes
    val server = Key.fromBase64(a.peerKey).bytes
    var ck = hash("Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".toByteArray())
    var h = hash(ck, "WireGuard v1 zx2c4 Jason@zx2c4.com".toByteArray())
    h = hash(h, server)
    val eph = ByteArray(32).also { X25519.generatePrivateKey(random, it) }
    val ephPub = public(eph)
    ck = hmac(hmac(ck, ephPub), byteArrayOf(1))
    h = hash(h, ephPub)
    var step = kdf2(ck, dh(eph, server)); ck = step.first
    val encStatic = seal(step.second, public(priv), h)
    h = hash(h, encStatic)
    step = kdf2(ck, dh(priv, server))
    val now = Instant.now()
    val time = ByteBuffer.allocate(12).putLong(0x400000000000000aL + now.epochSecond).putInt(now.nano).array()
    val encTime = seal(step.second, time, h)
    val head = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(1).putInt(index).array()
    val msg = head + ephPub + encStatic + encTime
    val mac1 = hash(msg, key = hash("mac1----".toByteArray(), server), size = 16)
    return msg + mac1 + ByteArray(16)
}

private fun ping(a: Account, ip: String, port: Int, timeout: Int): Double? = try {
    DatagramSocket().use { s ->
        s.connect(InetSocketAddress(ip, port)); s.soTimeout = timeout
        val index = random.nextInt()
        val out = initiation(a, index)
        val start = System.nanoTime()
        s.send(DatagramPacket(out, out.size))
        val reply = DatagramPacket(ByteArray(128), 128)
        s.receive(reply)
        val ms = (System.nanoTime() - start) / 1e6
        val ok = reply.length == 92 && reply.data[0] == 2.toByte() &&
            ByteBuffer.wrap(reply.data, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int == index &&
            // Reply must be authenticated against our public key.
            hash(reply.data.copyOf(60), key = hash("mac1----".toByteArray(), public(Key.fromBase64(a.privateKey).bytes)), size = 16)
                .contentEquals(reply.data.copyOfRange(60, 76))
        if (ok) ms else null
    }
} catch (e: java.io.IOException) { null }

private fun num(key: String, default: Int) = Vpn.prefs.getInt(key, default)

/** Targets are IPv4, IPv4:port or a.b.c.0/24. Defaults mirror the CLI's -n, -p, -attempts and similar flags. */
suspend fun scan(a: Account, progress: (String) -> Unit): List<Result> = coroutineScope {
    val io = Dispatchers.IO.limitedParallelism(num("concurrency", 48))
    val timeout = num("timeout", 1200)
    val ports = (Vpn.prefs.getString("ports", "") ?: "").split(",").mapNotNull { it.trim().toIntOrNull() }
        .filter { it in 1..65535 }.ifEmpty { listOf(8854, 4500, 500, 1701, 2371, 4233, 2408, 53, 443) }
    val custom = (Vpn.prefs.getString("targets", "") ?: "").split(",", "\n", " ").filter { it.isNotBlank() }
    val prefixes = custom.filter { it.endsWith("/24") }.map { it.substringBeforeLast('.') }.ifEmpty {
        listOf("162.159.192", "162.159.193", "162.159.195", "162.159.197",
            "188.114.96", "188.114.97", "188.114.98", "188.114.99")
    }
    val exact = custom.filterNot { it.endsWith("/24") }
    val sample = if (exact.isEmpty() || custom.any { it.endsWith("/24") })
        List(num("count", 40)) { "${prefixes.random()}.${(1..254).random()}" } else emptyList()
    val targets = (sample + exact).flatMap { t ->
        val port = t.substringAfter(':', "").toIntOrNull()
        val ip = t.substringBefore(':')
        if (port != null) listOf(ip to port) else ports.map { ip to it }
    }.distinct()
    progress("Probing ${targets.size} endpoints…")
    var replied = 0
    val alive = targets.map { (ip, p) -> async(io) { ping(a, ip, p, timeout)?.let { Triple(ip, p, it) } } }
        .awaitAll().filterNotNull().sortedBy { it.third }
        .also { replied = it.size }.take(20)
    progress("Retesting ${alive.size} replies…")
    val tries = num("attempts", 6)
    alive.map { (ip, port, _) ->
        async(io) {
            val rtts = (1..tries).mapNotNull { ping(a, ip, port, timeout).also { delay(250) } }
            if (rtts.isEmpty()) null else Result(ip, port, rtts.average(),
                rtts.zipWithNext { x, y -> kotlin.math.abs(x - y) }.ifEmpty { listOf(0.0) }.average(),
                (tries - rtts.size) * 100 / tries)
        }
    }.awaitAll().filterNotNull()
        .filter { it.loss <= num("maxloss", 100) && it.rtt <= num("maxrtt", 1000) }.sortedBy { it.score }
        .also { Diag.scan(targets.size, replied, it) }
}

/** 20 spaced handshakes per server, to expose loss that a short scan misses. Not a speed test. */
suspend fun soak(a: Account, list: List<Result>, progress: (String) -> Unit): List<Result> = list.mapIndexed { n, r ->
    val rtts = (1..20).mapNotNull { i ->
        progress("Deep Test ${n + 1}/${list.size}: probe $i/20")
        ping(a, r.ip, r.port, 1500).also { delay(1500) }
    }
    r.copy(rtt = if (rtts.isEmpty()) 9999.0 else rtts.average(),
        jitter = rtts.zipWithNext { x, y -> kotlin.math.abs(x - y) }.ifEmpty { listOf(0.0) }.average(),
        loss = (20 - rtts.size) * 5)
}.sortedWith(compareBy<Result> { it.loss }.thenBy { it.score })
