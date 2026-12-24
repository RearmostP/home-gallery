package com.rearmostp.homegallery.compose

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

data class GFile(
    val album: String,
    val name: String,
    val size: Long = 0,
    val mtime: Long = 0,
    val hidden: Boolean = false,
    val favorite: Boolean = false,
    val from: String? = null,
    val deletedAt: Long = 0
) {
    val key: String get() = "$album/$name"
}

data class Album(val name: String, val count: Int, val cover: String?)

data class AlbumsData(
    val albums: List<Album>,
    val user: String,
    val mainCount: Int,
    val hiddenCount: Int,
    val favoritesCount: Int,
    val trashCount: Int
)

const val MAIN_ALBUM = ".main"
// No built-in server: a fresh install must enter its own address.
const val DEFAULT_SERVER = ""

/**
 * לקוח API לשרת הגלריה במרכז המחשוב.
 * ניתוב: דרך צומת ה-tsnet המוטמע כשהוא דלוק ומחובר, אחרת דרך
 * ה-Tailscale של המכשיר (ראו GalleryTsnet ב-Tsnet.kt).
 */
object Api {
    @Volatile
    var base: String = DEFAULT_SERVER

    private fun enc(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun thumbUrl(album: String, name: String, w: Int): String =
        "$base/thumb/${enc(album)}/${enc(name)}?w=$w"

    fun thumbUrl(f: GFile, w: Int): String = thumbUrl(f.album, f.name, w)

    fun fileUrl(f: GFile): String = "$base/file/${enc(f.album)}/${enc(f.name)}"

    private fun connect(method: String, path: String): HttpURLConnection {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 8000
        c.readTimeout = 60000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("X-Client", "gallery")
        return c
    }

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null
    ): JSONObject {
        // דרך הצומת המוטמע כשהוא מחובר; null = fallback למכשיר.
        val viaTsnet = GalleryTsnet.httpRequest(
            method = method,
            url = base + path,
            headers = buildMap {
                put("Accept", "application/json")
                put("X-Client", "gallery")
                if (body != null) put("Content-Type", "application/json; charset=utf-8")
            },
            body = body?.toString() ?: "",
            timeoutSec = if (path == "/upload") 300 else 60
        )
        if (viaTsnet != null) {
            if (viaTsnet.error.isNotEmpty()) {
                throw RuntimeException("חיבור Tailscale באפליקציה נכשל: ${viaTsnet.error}")
            }
            if (viaTsnet.status !in 200..299) {
                throw RuntimeException("HTTP ${viaTsnet.status}")
            }
            return if (viaTsnet.body.isBlank()) JSONObject() else JSONObject(viaTsnet.body)
        }
        return requestViaDevice(method, path, body)
    }

    private suspend fun requestViaDevice(
        method: String,
        path: String,
        body: JSONObject? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val c = connect(method, path)
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        c.disconnect()
        if (code !in 200..299) throw RuntimeException("HTTP $code")
        if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun parseFiles(o: JSONObject): List<GFile> {
        val arr = o.optJSONArray("files") ?: return emptyList()
        return List(arr.length()) { i ->
            val f = arr.getJSONObject(i)
            GFile(
                album = f.optString("album"),
                name = f.optString("name"),
                size = f.optLong("size"),
                mtime = f.optLong("mtime"),
                hidden = f.optBoolean("hidden"),
                favorite = f.optBoolean("favorite"),
                from = f.optString("from").ifBlank { null },
                deletedAt = f.optLong("deleted_at")
            )
        }
    }

    suspend fun timeline(): List<GFile> = parseFiles(request("GET", "/timeline"))

    suspend fun albumFiles(name: String): List<GFile> =
        parseFiles(request("GET", "/albums/${enc(name)}"))

    suspend fun special(kind: String): List<GFile> =
        parseFiles(request("GET", "/$kind")) // favorites | hidden | trash

    suspend fun albums(): AlbumsData {
        val o = request("GET", "/albums")
        val arr = o.optJSONArray("albums")
        val list = if (arr == null) emptyList() else List(arr.length()) { i ->
            val a = arr.getJSONObject(i)
            Album(
                name = a.optString("name"),
                count = a.optInt("count"),
                cover = a.optString("cover").ifBlank { null }
            )
        }
        return AlbumsData(
            albums = list,
            user = o.optString("user"),
            mainCount = o.optInt("main_count"),
            hiddenCount = o.optInt("hidden_count"),
            favoritesCount = o.optInt("favorites_count"),
            trashCount = o.optInt("trash_count")
        )
    }

    suspend fun createAlbum(name: String) {
        request("POST", "/albums", JSONObject().put("name", name))
    }

    /**
     * העלאת תמונה בבינארי גולמי, ביט-לביט כמו המקור.
     *
     * קודם זה היה base64 בתוך JSON: +33% על החוט. עכשיו הגוף הוא
     * הקובץ עצמו, עם X-Sha256 שהשרת מאמת לפני שהקובץ נראה.
     * gzip רק ל-PNG (צילומי מסך מתכווצים ~40%; JPEG נמדד 0.0%,
     * אז לא מבזבזים עליו סוללה) ורק אם באמת יצא קטן יותר.
     * ניסיון חוזר עד 3 פעמים על כשל רשת/שרת; ניסיון חוזר של העלאה
     * שכבר נחתה לא יוצר כפילות (השרת מזהה שם+hash).
     */
    suspend fun upload(album: String, name: String, bytes: ByteArray) {
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        var body = bytes
        var gzipped = false
        if (name.lowercase().endsWith(".png")) {
            val gz = withContext(Dispatchers.IO) {
                val out = ByteArrayOutputStream()
                GZIPOutputStream(out).use { it.write(bytes) }
                out.toByteArray()
            }
            if (gz.size < bytes.size * 98 / 100) {
                body = gz
                gzipped = true
            }
        }
        var lastError: Exception? = null
        for (attempt in 0 until 3) {
            if (attempt > 0) delay(1000L shl (attempt - 1))
            try {
                uploadRawOnce(album, name, body, sha, gzipped)
                return
            } catch (e: UploadHttpException) {
                if (e.code == 404) {
                    // שרת ישן בלי /upload-raw: נופלים ל-base64 הישן.
                    request(
                        "POST", "/upload", JSONObject()
                            .put("album", album)
                            .put("name", name)
                            .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    )
                    return
                }
                if (e.code in 400..499) throw e
                lastError = e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: RuntimeException("upload failed")
    }

    private class UploadHttpException(val code: Int) :
        RuntimeException("HTTP $code")

    private suspend fun uploadRawOnce(
        album: String,
        name: String,
        body: ByteArray,
        sha: String,
        gzipped: Boolean
    ) {
        val path = "/upload-raw?album=${enc(album)}&name=${enc(name)}"
        val headers = buildMap {
            put("Accept", "application/json")
            put("X-Client", "gallery")
            put("Content-Type", "application/octet-stream")
            put("X-Sha256", sha)
            if (gzipped) put("Content-Encoding", "gzip")
        }
        val viaTsnet = GalleryTsnet.httpRequestBytes(
            method = "POST",
            url = base + path,
            headers = headers,
            body = body,
            timeoutSec = 300
        )
        if (viaTsnet != null) {
            if (viaTsnet.error.isNotEmpty()) {
                throw RuntimeException("חיבור Tailscale באפליקציה נכשל: ${viaTsnet.error}")
            }
            if (viaTsnet.status !in 200..299) throw UploadHttpException(viaTsnet.status)
            return
        }
        withContext(Dispatchers.IO) {
            val c = connect("POST", path)
            c.doOutput = true
            c.readTimeout = 300000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            // קוראים את הגוף כדי שהחיבור ייסגר נקי.
            runCatching {
                (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.use { it.readBytes() }
            }
            c.disconnect()
            if (code !in 200..299) throw UploadHttpException(code)
        }
    }

    suspend fun hide(f: GFile, hidden: Boolean) {
        request(
            "POST", "/hide", JSONObject()
                .put("album", f.album).put("name", f.name).put("hidden", hidden)
        )
    }

    suspend fun favorite(f: GFile, favorite: Boolean) {
        request(
            "POST", "/favorite", JSONObject()
                .put("album", f.album).put("name", f.name).put("favorite", favorite)
        )
    }

    /** מחזיר את הקובץ אחרי ההעברה (השם יכול להשתנות בהתנגשות). */
    suspend fun move(f: GFile, to: String): GFile {
        val o = request(
            "POST", "/move", JSONObject()
                .put("from", f.album).put("to", to).put("name", f.name)
        )
        return f.copy(
            album = o.optString("album", to),
            name = o.optString("name", f.name)
        )
    }

    suspend fun trash(f: GFile) {
        request(
            "POST", "/trash", JSONObject()
                .put("album", f.album).put("name", f.name)
        )
    }

    suspend fun restore(f: GFile) {
        request("POST", "/restore", JSONObject().put("name", f.name))
    }

    suspend fun emptyTrash() {
        request("POST", "/trash/empty", JSONObject())
    }

    suspend fun deleteAlbum(name: String) {
        request("DELETE", "/albums/${enc(name)}")
    }

    suspend fun deletePermanent(f: GFile) {
        request("DELETE", "/file/${enc(f.album)}/${enc(f.name)}?permanent=1")
    }

    suspend fun downloadBytes(f: GFile): ByteArray {
        // דרך הצומת המוטמע כשהוא מחובר; null = fallback למכשיר.
        val viaTsnet = GalleryTsnet.httpBytes(
            url = fileUrl(f),
            headers = mapOf("X-Client" to "gallery")
        )
        if (viaTsnet != null) {
            // הגשר חותך תשובות בינאריות ב-64MiB; לא מחזירים קובץ קטוע בשקט.
            if (f.size > viaTsnet.size && viaTsnet.size >= 64 * 1024 * 1024) {
                throw RuntimeException(
                    "הקובץ גדול מ-64MB; כבה את חיבור ה-Tailscale באפליקציה והורד דרך המכשיר"
                )
            }
            return viaTsnet
        }
        return downloadViaDevice(f)
    }

    private suspend fun downloadViaDevice(f: GFile): ByteArray = withContext(Dispatchers.IO) {
        val c = connect("GET", "/file/${enc(f.album)}/${enc(f.name)}")
        c.readTimeout = 120000
        if (c.responseCode !in 200..299) {
            val code = c.responseCode
            c.disconnect()
            throw RuntimeException("HTTP $code")
        }
        val bytes = c.inputStream.use { it.readBytes() }
        c.disconnect()
        bytes
    }
}
