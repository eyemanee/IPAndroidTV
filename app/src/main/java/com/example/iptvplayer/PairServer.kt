package com.example.iptvplayer

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom

/**
 * Petit serveur HTTP local pour ajouter un compte depuis un téléphone (même réseau Wi-Fi).
 *
 * - Démarré uniquement pendant l'écran d'appairage, arrêté dès qu'on le quitte.
 * - Toutes les adresses commencent par un jeton aléatoire : http://IP:PORT/JETON
 * - Trop de requêtes avec un mauvais jeton -> le serveur s'arrête.
 * - Rien ne sort du réseau local : le téléphone parle directement à la TV.
 */
class PairServer(
    private val dir: File,        // dossier des playlists importées
    private val page: String,     // page HTML (traduite) servie au téléphone
    private val onSubmit: (String) -> Unit
) {
    @Volatile private var server: ServerSocket? = null
    @Volatile var status: String = WAITING
    @Volatile private var bad = 0
    val token: String = randomToken()
    var port = 0
        private set

    fun start(): Boolean {
 for (p in intArrayOf(8765, 8766, 8767, 8768, 0)) {
     try {
         val ss = ServerSocket()
  ss.reuseAddress = true
  ss.bind(InetSocketAddress(p))
         server = ss
         port = ss.localPort
  break
            } catch (e: Exception) { }
 }
        val ss = server ?: return false
        Thread {
     while (!ss.isClosed) {
  try {
      val c = ss.accept()
      Thread { try { handle(c) } catch (e: Exception) { } }.start()
  } catch (e: Exception) { }
     }
        }.start()
        return true
    }

    fun stop() {
 try { server?.close() } catch (e: Exception) { }
        server = null
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 30000
        sock.use { s ->
     val inp = BufferedInputStream(s.getInputStream())
     val out = s.getOutputStream()
     val first = readLine(inp) ?: return
     val parts = first.split(" ")
            if (parts.size < 2) return
     val method = parts[0]
     val target = parts[1]
     var len = 0L
     while (true) {
         val h = readLine(inp) ?: break
         if (h.isEmpty()) break
         val i = h.indexOf(':')
  if (i > 0 && h.substring(0, i).trim().equals("Content-Length", ignoreCase = true))
      len = h.substring(i + 1).trim().toLongOrNull() ?: 0L
     }
            val path = target.substringBefore('?')
     if (path == "/favicon.ico") { send(out, 404, "text/plain", ByteArray(0)); return }
     val segs = path.trim('/').split('/')
     if (segs[0] != token) {
         if (++bad > 30) stop()
  send(out, 404, "text/plain", "Not found".toByteArray())
  return
     }
     val query = parseQuery(target.substringAfter('?', ""))
     when (segs.getOrNull(1) ?: "") {
         "" -> send(out, 200, "text/html; charset=utf-8", page.toByteArray(Charsets.UTF_8))
         "status" -> json(out, 200, status)
  "submit" -> submit(inp, out, method, len)
  "upload" -> upload(inp, out, method, len, query["n"] ?: "")
         else -> send(out, 404, "text/plain", "Not found".toByteArray())
     }
 }
    }

    /* Formulaire Xtream Codes / lien M3U (JSON) */
    private fun submit(inp: InputStream, out: OutputStream, method: String, len: Long) {
        if (method != "POST" || len <= 0 || len > 65536) { json(out, 400, "{\"err\":\"bad\"}"); return }
 val o = try { JSONObject(String(readN(inp, len.toInt()), Charsets.UTF_8)) } catch (e: Exception) { null }
        val type = o?.optString("type") ?: ""
        if (o == null || (type != "xtream" && type != "m3u")) { json(out, 400, "{\"err\":\"bad\"}"); return }
        val clean = JSONObject().put("type", type).put("name", o.optString("name").take(60))
 if (type == "xtream") clean.put("server", o.optString("server").take(300))
     .put("user", o.optString("user").take(200)).put("pass", o.optString("pass").take(200))
        else clean.put("url", o.optString("url").take(2000))
        status = CHECKING
        onSubmit(clean.toString())
        json(out, 200, "{\"ok\":true}")
    }

    /* Fichier de playlist envoyé tel quel (corps de la requête) */
    private fun upload(inp: InputStream, out: OutputStream, method: String, len: Long, name: String) {
        if (method != "POST" || len <= 0) { json(out, 400, "{\"err\":\"bad\"}"); return }
 if (len > MAX_FILE) { json(out, 413, "{\"err\":\"big\"}"); return }
        dir.mkdirs()
        val id = "f" + java.lang.Long.toString(System.currentTimeMillis(), 36)
        val f = File(dir, "$id.m3u")
 var head = ByteArray(0)
        var left = len
        f.outputStream().use { o ->
     val buf = ByteArray(65536)
            while (left > 0) {
  val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
         if (n < 0) break
         if (head.size < 8192) head += buf.copyOfRange(0, minOf(n, 8192 - head.size))
  o.write(buf, 0, n)
  left -= n
     }
 }
        if (left > 0) { f.delete(); return }
 val h = String(head, Charsets.UTF_8)
        if (!h.contains("#EXTM3U") && !h.contains("#EXTINF")) {
     f.delete()
     json(out, 400, "{\"err\":\"notm3u\"}")
     return
        }
        status = CHECKING
 onSubmit(JSONObject().put("type", "file").put("id", id).put("name", name.take(60)).toString())
 json(out, 200, "{\"ok\":true}")
    }

    private fun json(out: OutputStream, code: Int, body: String) =
        send(out, code, "application/json; charset=utf-8", body.toByteArray(Charsets.UTF_8))

    private fun send(out: OutputStream, code: Int, type: String, body: ByteArray) {
 val reason = when (code) { 200 -> "OK"; 400 -> "Bad Request"; 404 -> "Not Found"; 413 -> "Payload Too Large"; else -> "Error" }
 val head = "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun readLine(inp: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
     val c = inp.read()
     if (c < 0) return if (sb.isEmpty()) null else sb.toString()
     if (c == '\n'.code) break
     if (c != '\r'.code) sb.append(c.toChar())
     if (sb.length > 8192) return null
        }
        return sb.toString()
    }

    private fun readN(inp: InputStream, n: Int): ByteArray {
        val b = ByteArray(n)
        var o = 0
        while (o < n) {
     val r = inp.read(b, o, n - o)
     if (r < 0) break
            o += r
 }
        return if (o == n) b else b.copyOf(o)
    }

    private fun parseQuery(q: String): Map<String, String> {
        val m = HashMap<String, String>()
        if (q.isEmpty()) return m
        q.split('&').forEach { p ->
     val i = p.indexOf('=')
     try {
  if (i > 0) m[URLDecoder.decode(p.substring(0, i), "UTF-8")] = URLDecoder.decode(p.substring(i + 1), "UTF-8")
     } catch (e: Exception) { }
 }
        return m
    }

    companion object {
 const val WAITING = "{\"state\":\"waiting\"}"
        const val CHECKING = "{\"state\":\"checking\"}"
        const val MAX_FILE = 50L * 1024 * 1024

 private fun randomToken(): String {
     val a = "abcdefghjkmnpqrstuvwxyz23456789"
     val r = SecureRandom()
     return (1..6).map { a[r.nextInt(a.length)] }.joinToString("")
        }

        /** Adresse IPv4 locale (Wi-Fi ou Ethernet), ou null si l'appareil n'est sur aucun réseau local. */
 fun localIp(): String? = try {
     val list = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
     list.filter { it.isUp && !it.isLoopback && !it.isVirtual }
  .sortedBy { n -> val nm = n.name.lowercase(); if (nm.startsWith("wlan") || nm.startsWith("eth")) 0 else 1 }
         .flatMap { it.inetAddresses.toList() }
         .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
        } catch (e: Exception) { null }

        /** QR code en SVG (affiché tel quel dans la WebView). */
 fun qrSvg(text: String): String {
     val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
     val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
     val w = m.width
            val h = m.height
     val sb = StringBuilder()
     sb.append("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 $w $h' shape-rendering='crispEdges'>")
     sb.append("<rect width='$w' height='$h' fill='#fff'/><path fill='#000' d='")
     for (y in 0 until h) for (x in 0 until w) if (m.get(x, y)) sb.append("M$x,${y}h1v1h-1z")
     sb.append("'/></svg>")
            return sb.toString()
 }
    }
}
