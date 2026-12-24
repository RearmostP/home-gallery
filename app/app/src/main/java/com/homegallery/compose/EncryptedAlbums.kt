package com.rearmostp.homegallery.compose

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * אלבום מוצפן ראשון + אלבום פרטי במפתח מיוחד (2026-12-22).
 *
 * מסלול: masterKey מהכספת (סיסמה או ביומטרי, בזיכרון בלבד) ->
 * albumKey לכל אלבום -> fileKey לכל קובץ. תמונה, ממוזערות
 * (200/800/1600) ומטא מוצפנים כאן בטלפון ב-AES-256-GCM לפני
 * העלאה לשרת הרפאקטור (8769); השרת מחזיק רק בלובים ועטיפות
 * אטומות, בלי מפתח ובלי טקסט גלוי.
 *
 * אלבום פרטי: albumKey עטוף רק במפתח מיוחד שהמשתמש מקליד בכל
 * פתיחה. המפתח המיוחד לא נשמר בטלפון בשום צורה, לא עטוף
 * ב-masterKey ולא במפתח השחזור, וה-albumKey נמחק מהזיכרון
 * ביציאה מהאלבום. לכן גם כספת פתוחה לא פותחת את הפרטי, והוא
 * לא מופיע בראשית. שכחת את המפתח המיוחד = תמונות הפרטי אבודות.
 */

private val EncBg = Color.Black
private val EncCard = Color(0xFF17171A)
private val EncTxt = Color(0xFFF5F5F7)
private val EncDim = Color(0xFFA7A7AD)
private val EncAccent = Color(0xFF3E8BFF)
private val EncDanger = Color(0xFFFF6B6B)

object EncryptedCrypto {
    private val random = SecureRandom()
    const val PBKDF2_ITERATIONS = 210_000

    fun randomKey(): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    /** AES-256-GCM, פורמט: iv(12) || ciphertext+tag. */
    fun encrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.iv + cipher.doFinal(plain)
    }

    fun decrypt(key: ByteArray, blob: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, blob.copyOfRange(0, 12))
        )
        return cipher.doFinal(blob.copyOfRange(12, blob.size))
    }

    fun derivePassphraseKey(passphrase: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(
            passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256
        )
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
    }

    /**
     * עטיפת albumKey של האלבום הפרטי במפתח המיוחד.
     * פורמט אטום לשרת: salt(16) || AES-GCM(PBKDF2(מפתח מיוחד), albumKey).
     */
    fun wrapPrivateAlbumKey(passphrase: String, albumKey: ByteArray): ByteArray {
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val key = derivePassphraseKey(passphrase, salt)
        try {
            return salt + encrypt(key, albumKey)
        } finally {
            key.fill(0)
        }
    }

    fun unwrapPrivateAlbumKey(passphrase: String, wrapped: ByteArray): ByteArray {
        val salt = wrapped.copyOfRange(0, 16)
        val key = derivePassphraseKey(passphrase, salt)
        try {
            return decrypt(key, wrapped.copyOfRange(16, wrapped.size))
        } finally {
            key.fill(0)
        }
    }

    fun sha256Hex(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }

    // -- שיתוף אלבום: sealed box למפתח הציבורי של החבר ----------
    // פורמט: "HGS1" || ephemeralPublic(32) || AES-GCM(key, albumKey),
    // key = HKDF-SHA256(X25519(ephemeral, recipient), salt =
    // ephemeralPublic || recipientPublic, info קבוע). הקידומת
    // מבדילה מעטיפת הבעלים (AES ב-masterKey, בלי קידומת).
    private val SEAL_MAGIC = byteArrayOf(
        'H'.code.toByte(), 'G'.code.toByte(),
        'S'.code.toByte(), '1'.code.toByte())

    fun isSealed(wrapped: ByteArray): Boolean =
        wrapped.size > SEAL_MAGIC.size + 32 &&
            wrapped.copyOfRange(0, SEAL_MAGIC.size)
                .contentEquals(SEAL_MAGIC)

    private fun hkdfSha256(
        ikm: ByteArray, salt: ByteArray, info: ByteArray
    ): ByteArray {
        fun hmac(key: ByteArray, data: ByteArray): ByteArray {
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(data)
        }
        val prk = hmac(salt, ikm)
        return hmac(prk, info + byteArrayOf(1))
    }

    private fun sealKey(
        shared: ByteArray, ephPublic: ByteArray, recipientPublic: ByteArray
    ): ByteArray = hkdfSha256(
        shared, ephPublic + recipientPublic,
        "home-gallery album share v1".toByteArray(Charsets.UTF_8))

    fun sealAlbumKey(
        albumKey: ByteArray, recipientPublic: ByteArray
    ): ByteArray {
        val ephPrivate = randomKey()
        try {
            val ephPublic = X25519.publicKey(ephPrivate)
            val shared = X25519.sharedSecret(ephPrivate, recipientPublic)
            try {
                val key = sealKey(shared, ephPublic, recipientPublic)
                try {
                    return SEAL_MAGIC + ephPublic + encrypt(key, albumKey)
                } finally { key.fill(0) }
            } finally { shared.fill(0) }
        } finally { ephPrivate.fill(0) }
    }

    fun unsealAlbumKey(
        wrapped: ByteArray, privateKey: ByteArray, ownPublic: ByteArray
    ): ByteArray {
        require(isSealed(wrapped)) { "not a sealed album key" }
        val ephPublic = wrapped.copyOfRange(
            SEAL_MAGIC.size, SEAL_MAGIC.size + 32)
        val shared = X25519.sharedSecret(privateKey, ephPublic)
        try {
            val key = sealKey(shared, ephPublic, ownPublic)
            try {
                return decrypt(
                    key, wrapped.copyOfRange(
                        SEAL_MAGIC.size + 32, wrapped.size))
            } finally { key.fill(0) }
        } finally { shared.fill(0) }
    }
}

/** מפתחות בזיכרון בלבד. שום דבר כאן לא נכתב לדיסק. */
object EncryptedSession {
    var masterKey: ByteArray? = null
    // מפתח הזהות הפרטי, לפתיחת אלבומים ששותפו איתי. נטען
    // מהשרת עטוף ב-masterKey ונפתח בזיכרון בלבד.
    var identityPrivateKey: ByteArray? = null
    var identityPublicKey: ByteArray? = null
    val albumKeys = mutableMapOf<String, ByteArray>()

    fun lockAlbum(albumId: String) {
        albumKeys.remove(albumId)?.fill(0)
    }

    fun lockAll() {
        masterKey?.fill(0)
        masterKey = null
        identityPrivateKey?.fill(0)
        identityPrivateKey = null
        identityPublicKey = null
        albumKeys.values.forEach { it.fill(0) }
        albumKeys.clear()
    }
}

data class EncAlbum(
    val id: String,
    val kind: String,
    val encryptedMeta: ByteArray?,
    val wrappedKey: ByteArray?,
    val canUpload: Boolean,
    val canDownload: Boolean,
    var displayName: String = "",
    val ownerId: String = "",
    val memberCount: Int = 1,
    val fileCount: Int = 0,
    var sortNewFirst: Boolean = true,
    var coverFileId: String = ""
) {
    val isShared: Boolean get() = memberCount > 1
}

data class EncMember(
    val userId: String, val name: String,
    val canUpload: Boolean, val canDownload: Boolean,
    val fingerprint: String = ""
)

data class EncUser(
    val userId: String, val name: String,
    val publicKey: ByteArray, val fingerprint: String = ""
)

data class EncFile(
    val id: String,
    val albumId: String,
    val wrappedFileKey: ByteArray,
    val encryptedMeta: ByteArray?,
    val createdAt: String,
    var name: String = "",
    var uploadedAt: Long = 0,
    var takenAt: Long = 0,
    var mime: String = "image/jpeg",
    var sourceFileId: String = "",
    var size: Long = 0,
    var albumKind: String = "",
    var albumName: String = "",
    // מזהה העלאה קבוע מהטלפון (העלאת ZIP); ריק בהעלאות ישנות.
    // ביטול העלאה מזהה לפיו את התמונות שעלו מאותו זיפ.
    val clientUploadId: String = ""
) {
    val sortTime: Long get() = if (takenAt > 0) takenAt else uploadedAt
}

object EncryptedApi {
    private fun b64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun b64d(text: String?): ByteArray? =
        // org.json optString turns a JSON null into the string
        // "null", which Base64 happily decodes into garbage bytes.
        // That made unset album keys look set: first-open setup
        // never ran and uploads silently did nothing (1.8.0).
        if (text.isNullOrBlank() || text == "null") null
        else runCatching { Base64.decode(text, Base64.NO_WRAP) }.getOrNull()

    /** כותרות זהות: סשן חשבון הגלריה, לא חשבון ה-Tailscale. */
    private fun authHeaders(ctx: Context): Map<String, String> =
        Account.sessionToken(ctx)?.let {
            mapOf("Authorization" to "Bearer $it")
        } ?: emptyMap()

    private suspend fun requestJson(
        ctx: Context, method: String, path: String, body: JSONObject?
    ): JSONObject {
        val base = Account.server(ctx)
        val viaTsnet = GalleryTsnet.httpRequest(
            method = method, url = base + path,
            headers = buildMap {
                put("Accept", "application/json")
                put("X-Client", "gallery")
                putAll(authHeaders(ctx))
                if (body != null) {
                    put("Content-Type", "application/json; charset=utf-8")
                }
            },
            body = body?.toString() ?: "", timeoutSec = 60
        )
        if (viaTsnet != null) {
            if (viaTsnet.error.isNotEmpty()) {
                throw RuntimeException(
                    "חיבור Tailscale באפליקציה נכשל: ${viaTsnet.error}"
                )
            }
            if (viaTsnet.status !in 200..299) {
                throw RuntimeException("HTTP ${viaTsnet.status}")
            }
            return if (viaTsnet.body.isBlank()) JSONObject()
            else JSONObject(viaTsnet.body)
        }
        return withContext(Dispatchers.IO) {
            val c = URL(base + path).openConnection() as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 60000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("X-Client", "gallery")
            authHeaders(ctx).forEach { (k, v) ->
                c.setRequestProperty(k, v)
            }
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty(
                    "Content-Type", "application/json; charset=utf-8"
                )
                c.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            c.disconnect()
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            if (text.isBlank()) JSONObject() else JSONObject(text)
        }
    }

    private suspend fun putBytes(
        ctx: Context, path: String, bytes: ByteArray
    ) {
        val base = Account.server(ctx)
        val headers = mapOf(
            "X-Client" to "gallery",
            "Content-Type" to "application/octet-stream",
            "X-Sha256" to EncryptedCrypto.sha256Hex(bytes)
        ) + authHeaders(ctx)
        val viaTsnet = GalleryTsnet.httpRequestBytes(
            method = "PUT", url = base + path, headers = headers,
            body = bytes, timeoutSec = 300
        )
        if (viaTsnet != null) {
            if (viaTsnet.error.isNotEmpty()) {
                throw RuntimeException(
                    "חיבור Tailscale באפליקציה נכשל: ${viaTsnet.error}"
                )
            }
            if (viaTsnet.status !in 200..299) {
                throw RuntimeException("HTTP ${viaTsnet.status}")
            }
            return
        }
        withContext(Dispatchers.IO) {
            val c = URL(base + path).openConnection() as HttpURLConnection
            c.requestMethod = "PUT"
            c.connectTimeout = 8000
            c.readTimeout = 300000
            c.doOutput = true
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            runCatching {
                (if (code in 200..299) c.inputStream else c.errorStream)
                    ?.use { it.readBytes() }
            }
            c.disconnect()
            if (code !in 200..299) throw RuntimeException("HTTP $code")
        }
    }

    private suspend fun getBytes(ctx: Context, path: String): ByteArray {
        val base = Account.server(ctx)
        val viaTsnet = GalleryTsnet.httpBytes(
            url = base + path,
            headers = mapOf("X-Client" to "gallery") + authHeaders(ctx)
        )
        if (viaTsnet != null) return viaTsnet
        return withContext(Dispatchers.IO) {
            val c = URL(base + path).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 120000
            c.setRequestProperty("X-Client", "gallery")
            authHeaders(ctx).forEach { (k, v) ->
                c.setRequestProperty(k, v)
            }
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

    suspend fun albums(ctx: Context): List<EncAlbum> {
        val o = requestJson(ctx, "GET", "/albums", null)
        val arr = o.optJSONArray("albums") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            EncAlbum(
                id = a.optString("id"),
                kind = a.optString("kind"),
                encryptedMeta = b64d(a.optString("encrypted_meta")),
                wrappedKey = b64d(a.optString("wrapped_album_key")),
                canUpload = a.optInt("can_upload") == 1,
                canDownload = a.optInt("can_download") == 1,
                ownerId = a.optString("owner_id"),
                memberCount = a.optInt("member_count", 1),
                fileCount = a.optInt("file_count", 0)
            )
        }
    }

    suspend fun createRegularAlbum(
        ctx: Context, encryptedMeta: ByteArray, wrappedKey: ByteArray
    ): String {
        val o = requestJson(
            ctx, "POST", "/albums", JSONObject()
                .put("kind", "regular")
                .put("encrypted_meta", b64(encryptedMeta))
                .put("wrapped_album_key", b64(wrappedKey))
        )
        return o.getJSONObject("album").getString("id")
    }

    suspend fun setAlbumKey(
        ctx: Context, albumId: String,
        wrappedKey: ByteArray, encryptedMeta: ByteArray?
    ) {
        val body = JSONObject().put("wrapped_album_key", b64(wrappedKey))
        if (encryptedMeta != null) {
            body.put("encrypted_meta", b64(encryptedMeta))
        }
        requestJson(ctx, "PUT", "/albums/$albumId/key", body)
    }

    suspend fun files(ctx: Context, albumId: String, albumKind: String = ""): List<EncFile> {
        val o = requestJson(ctx, "GET", "/albums/$albumId/files", null)
        val arr = o.optJSONArray("files") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            EncFile(
                id = f.optString("id"),
                albumId = f.optString("album_id"),
                wrappedFileKey = b64d(f.optString("wrapped_file_key"))
                    ?: ByteArray(0),
                encryptedMeta = b64d(f.optString("encrypted_meta")),
                createdAt = f.optString("created_at"),
                albumKind = f.optString("album_kind").ifBlank { albumKind },
                clientUploadId = f.optString("client_upload_id")
            )
        }
    }

    suspend fun uploadEncrypted(
        ctx: Context, album: EncAlbum, albumKey: ByteArray,
        name: String, mime: String, original: ByteArray,
        thumbs: Map<String, ByteArray>, width: Int, height: Int,
        takenAt: Long = 0, sourceFileId: String = ""
    ): String {
        val fileKey = EncryptedCrypto.randomKey()
        try {
            val encOriginal = withContext(Dispatchers.Default) {
                EncryptedCrypto.encrypt(fileKey, original)
            }
            val meta = JSONObject()
                .put("name", name)
                .put("mime", mime)
                .put("size", original.size)
                .put("width", width)
                .put("height", height)
                .put("uploaded_at", System.currentTimeMillis())
                .put("taken_at", takenAt)
                .put("source_file_id", sourceFileId)
            val encMeta = EncryptedCrypto.encrypt(
                fileKey, meta.toString().toByteArray(Charsets.UTF_8)
            )
            val created = requestJson(
                ctx, "POST", "/albums/${album.id}/files", JSONObject()
                    .put("size_encrypted", encOriginal.size)
                    .put("sha256", EncryptedCrypto.sha256Hex(encOriginal))
                    .put(
                        "wrapped_file_key",
                        b64(EncryptedCrypto.encrypt(albumKey, fileKey))
                    )
                    .put("encrypted_meta", b64(encMeta))
            )
            val fileId = created.getJSONObject("file").getString("id")
            // Thumbs first, original last: the photo becomes visible
            // in the grid within seconds even on a weak link, while
            // the large original is still uploading.
            for ((kind, plain) in thumbs) {
                val enc = withContext(Dispatchers.Default) {
                    EncryptedCrypto.encrypt(fileKey, plain)
                }
                putBytes(ctx, "/files/$fileId/blob/$kind", enc)
            }
            putBytes(ctx, "/files/$fileId/blob/original", encOriginal)
            return fileId
        } finally {
            fileKey.fill(0)
        }
    }

    suspend fun downloadDecrypted(
        ctx: Context, file: EncFile, albumKey: ByteArray, kind: String
    ): ByteArray {
        val fileKey = EncryptedCrypto.decrypt(albumKey, file.wrappedFileKey)
        try {
            val cipher = getBytes(ctx, "/files/${file.id}/blob/$kind")
            return withContext(Dispatchers.Default) {
                EncryptedCrypto.decrypt(fileKey, cipher)
            }
        } finally {
            fileKey.fill(0)
        }
    }

    /** החלפת ממוזערות קיימות (תיקון כיוון EXIF לישנות). */
    suspend fun replaceThumbs(
        ctx: Context, file: EncFile, albumKey: ByteArray,
        thumbs: Map<String, ByteArray>
    ) {
        val fileKey = EncryptedCrypto.decrypt(albumKey, file.wrappedFileKey)
        try {
            for ((kind, plain) in thumbs) {
                val enc = withContext(Dispatchers.Default) {
                    EncryptedCrypto.encrypt(fileKey, plain)
                }
                putBytes(ctx, "/files/${file.id}/blob/$kind", enc)
            }
        } finally {
            fileKey.fill(0)
        }
    }

    suspend fun updateAlbumMeta(ctx: Context, albumId: String, meta: ByteArray) {
        requestJson(ctx, "PUT", "/albums/$albumId/meta",
            JSONObject().put("encrypted_meta", b64(meta)))
    }

    suspend fun members(ctx: Context, albumId: String): List<EncMember> {
        val o = requestJson(ctx, "GET", "/albums/$albumId/members", null)
        val arr = o.optJSONArray("members") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val m = arr.getJSONObject(i)
            EncMember(
                userId = m.optString("user_id"),
                name = (m.optString("first_name") + " " +
                    m.optString("last_name")).trim(),
                canUpload = m.optInt("can_upload") == 1,
                canDownload = m.optInt("can_download") == 1,
                fingerprint = m.optString("fingerprint")
            )
        }
    }

    /** כל המשתמשים בשרת, לשיתוף לפי שם. מפתחות ציבוריים בלבד. */
    suspend fun directoryUsers(ctx: Context): List<EncUser> {
        val o = requestJson(ctx, "GET", "/users", null)
        val arr = o.optJSONArray("users") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val u = arr.getJSONObject(i)
            val pub = b64d(u.optString("public_key")) ?: return@mapNotNull null
            if (pub.size != 32) return@mapNotNull null
            EncUser(
                userId = u.optString("id"),
                name = (u.optString("first_name") + " " +
                    u.optString("last_name")).trim(),
                publicKey = pub,
                fingerprint = u.optString("fingerprint"))
        }.filter { it.userId.isNotBlank() }
    }

    /**
     * מפתח הזהות הפרטי שלי, לפתיחת אלבומים ששותפו איתי.
     * השרת מחזיר אותו עטוף ב-masterKey; הפתיחה כאן בזיכרון.
     */
    suspend fun identityPrivateKey(ctx: Context): ByteArray? {
        EncryptedSession.identityPrivateKey?.let { return it }
        val master = EncryptedSession.masterKey ?: return null
        val o = requestJson(ctx, "GET", "/identity", null)
        val wrapped = b64d(o.optString("identity_wrapped")) ?: return null
        val priv = withContext(Dispatchers.Default) {
            EncryptedCrypto.decrypt(master, wrapped)
        }
        EncryptedSession.identityPrivateKey = priv
        EncryptedSession.identityPublicKey =
            b64d(o.optString("public_key"))
                ?: X25519.publicKey(priv)
        return priv
    }

    /** שיתוף/עדכון הרשאות: albumKey נחתם למפתח הציבורי של החבר. */
    suspend fun shareAlbum(
        ctx: Context, albumId: String, albumKey: ByteArray,
        user: EncUser, canUpload: Boolean, canDownload: Boolean
    ) {
        val sealed = withContext(Dispatchers.Default) {
            EncryptedCrypto.sealAlbumKey(albumKey, user.publicKey)
        }
        requestJson(ctx, "POST", "/albums/$albumId/members", JSONObject()
            .put("user_id", user.userId)
            .put("wrapped_album_key", b64(sealed))
            .put("can_upload", canUpload)
            .put("can_download", canDownload))
    }

    /**
     * הסרת חבר עם החלפת מפתח אלבום: albumKey חדש, כל fileKey
     * נעטף מחדש (התמונות עצמן לא מוצפנות מחדש), עטיפות חדשות
     * לבעלים ולחברים שנשארו, והכול בבקשה אטומית אחת לשרת.
     * מחזיר את המפתח החדש. תמונות שהחבר כבר הוריד נשארות אצלו.
     */
    suspend fun removeMemberWithRotation(
        ctx: Context, album: EncAlbum, oldAlbumKey: ByteArray,
        removeUserId: String, albumMetaPlain: ByteArray
    ): ByteArray {
        val master = EncryptedSession.masterKey
            ?: throw RuntimeException("locked")
        val myId = Account.info(ctx)?.userId
            ?: throw RuntimeException("no account")
        var lastError: Exception? = null
        repeat(2) {
            try {
                val members = members(ctx, album.id)
                val users = directoryUsers(ctx).associateBy { it.userId }
                val remaining = members.filter {
                    it.userId != removeUserId && it.userId != myId
                }
                val active = files(ctx, album.id, album.kind)
                val trashed = trash(ctx, includePrivate = false)
                    .filter { it.albumId == album.id }
                val allFiles = (active + trashed)
                    .distinctBy { it.id }
                val newKey = EncryptedCrypto.randomKey()
                val body = withContext(Dispatchers.Default) {
                    val memberArr = org.json.JSONArray()
                    for (m in remaining) {
                        val pub = users[m.userId]?.publicKey
                            ?: throw RuntimeException(
                                "חסר מפתח ציבורי של חבר")
                        memberArr.put(JSONObject()
                            .put("user_id", m.userId)
                            .put("wrapped_album_key", b64(
                                EncryptedCrypto.sealAlbumKey(newKey, pub))))
                    }
                    val fileArr = org.json.JSONArray()
                    for (f in allFiles) {
                        val fileKey = EncryptedCrypto.decrypt(
                            oldAlbumKey, f.wrappedFileKey)
                        try {
                            fileArr.put(JSONObject()
                                .put("file_id", f.id)
                                .put("wrapped_file_key", b64(
                                    EncryptedCrypto.encrypt(
                                        newKey, fileKey))))
                        } finally { fileKey.fill(0) }
                    }
                    JSONObject()
                        .put("remove_user_id", removeUserId)
                        .put("wrapped_album_key", b64(
                            EncryptedCrypto.encrypt(master, newKey)))
                        .put("encrypted_meta", b64(
                            EncryptedCrypto.encrypt(
                                newKey, albumMetaPlain)))
                        .put("members", memberArr)
                        .put("files", fileArr)
                }
                requestJson(ctx, "POST", "/albums/${album.id}/rotate", body)
                return newKey
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: RuntimeException("rotation failed")
    }

    suspend fun trash(ctx: Context, includePrivate: Boolean): List<EncFile> {
        val path = if (includePrivate) "/trash?include_private=1" else "/trash"
        val o = requestJson(ctx, "GET", path, null)
        val arr = o.optJSONArray("files") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            EncFile(
                id = f.optString("id"),
                albumId = f.optString("album_id"),
                wrappedFileKey = b64d(f.optString("wrapped_file_key"))
                    ?: ByteArray(0),
                encryptedMeta = b64d(f.optString("encrypted_meta")),
                createdAt = f.optString("created_at"),
                albumKind = f.optString("album_kind"),
                clientUploadId = f.optString("client_upload_id")
            )
        }
    }

    suspend fun restoreFile(ctx: Context, fileId: String) {
        requestJson(ctx, "POST", "/files/$fileId/restore", JSONObject())
    }

    suspend fun deletePermanent(ctx: Context, fileId: String) {
        requestJson(ctx, "DELETE", "/files/$fileId/permanent", null)
    }

    /**
     * מחיקת אלבום ריק (ביטול העלאת ZIP שיצרה אותו). השרת מסרב
     * אם נשארו בו קבצים, אם הוא אלבום ברירת מחדל, או אם
     * המשתמש אינו הבעלים.
     */
    suspend fun deleteAlbum(ctx: Context, albumId: String) {
        requestJson(ctx, "DELETE", "/albums/$albumId", null)
    }

    suspend fun emptyTrash(ctx: Context, includePrivate: Boolean) {
        requestJson(ctx, "POST", "/trash/empty",
            JSONObject().put("include_private", includePrivate))
    }

    suspend fun deleteFile(ctx: Context, fileId: String) {
        requestJson(ctx, "DELETE", "/files/$fileId", null)
    }

    // ---- פעולות מהירות (1.10.0): בלי הורדה/העלאה של תוכן ----

    /** העברה בין אלבומים: רק rewrap של fileKey למפתח האלבום החדש. */
    suspend fun moveFiles(
        ctx: Context, targetAlbumId: String,
        items: List<Pair<String, ByteArray>>
    ) {
        if (items.isEmpty()) return
        val arr = org.json.JSONArray()
        for ((fileId, wrapped) in items) {
            arr.put(JSONObject()
                .put("file_id", fileId)
                .put("wrapped_file_key", b64(wrapped)))
        }
        requestJson(ctx, "POST", "/files/move", JSONObject()
            .put("target_album_id", targetAlbumId)
            .put("items", arr))
    }

    /**
     * העתקה בין אלבומים (מועדפים): השרת משכפל בלובים, הטלפון שולח
     * רק wrapped fileKey חדש ומטא מוצפן חדש (עם source_file_id).
     * מחזיר את מזהי הקבצים החדשים, באותו סדר כמו items אם השרת
     * החזיר אותם.
     */
    suspend fun copyFiles(
        ctx: Context, targetAlbumId: String,
        items: List<Triple<String, ByteArray, ByteArray?>>
    ): List<String> {
        if (items.isEmpty()) return emptyList()
        val arr = org.json.JSONArray()
        for ((fileId, wrapped, encMeta) in items) {
            val o = JSONObject()
                .put("file_id", fileId)
                .put("wrapped_file_key", b64(wrapped))
            if (encMeta != null) o.put("encrypted_meta", b64(encMeta))
            arr.put(o)
        }
        val resp = requestJson(ctx, "POST", "/files/copy", JSONObject()
            .put("target_album_id", targetAlbumId)
            .put("items", arr))
        val files = resp.optJSONArray("files") ?: return emptyList()
        return (0 until files.length()).map { i ->
            val f = files.optJSONObject(i)
            f?.optString("id") ?: files.optString(i)
        }.filter { it.isNotBlank() }
    }

    /** העברה מרובה לסל בבקשה אחת. */
    suspend fun trashFiles(ctx: Context, fileIds: List<String>) {
        if (fileIds.isEmpty()) return
        val arr = org.json.JSONArray()
        fileIds.forEach { arr.put(it) }
        requestJson(ctx, "POST", "/files/trash", JSONObject()
            .put("file_ids", arr))
    }

    /**
     * העלאת ciphertext מוכן מתור ההעלאה (Worker, בלי מפתחות).
     * client_upload_id אידמפוטנטי בשרת: retry אחרי כשל באמצע
     * מחזיר את אותו קובץ ולא יוצר כפול; הבלובים נכתבים שוב
     * באותו תוכן בדיוק.
     */
    suspend fun uploadCiphertext(
        ctx: Context, albumId: String, clientUploadId: String,
        sizeEncrypted: Int, sha256: String,
        wrappedFileKeyB64: String, encryptedMetaB64: String,
        blobs: List<Pair<String, ByteArray>>
    ): String {
        val created = requestJson(
            ctx, "POST", "/albums/$albumId/files", JSONObject()
                .put("client_upload_id", clientUploadId)
                .put("size_encrypted", sizeEncrypted)
                .put("sha256", sha256)
                .put("wrapped_file_key", wrappedFileKeyB64)
                .put("encrypted_meta", encryptedMetaB64)
        )
        val fileId = created.getJSONObject("file").getString("id")
        // Retry of an interrupted upload: the server tells us which
        // blobs already landed, so we never re-send a large original
        // that is already stored (the old behaviour wasted most of a
        // weak link re-uploading from scratch after every hiccup).
        val stored = created.optJSONArray("blob_kinds")?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.toSet()
        } ?: emptySet()
        // Thumbs first (small to large), original last: visible in
        // the grid quickly; backup counts as done only after the
        // original lands too.
        val order = listOf("thumb200", "thumb800", "thumb1600", "original")
        for ((kind, bytes) in blobs.sortedBy {
            order.indexOf(it.first).let { i -> if (i < 0) order.size else i }
        }) {
            if (kind in stored) continue
            var lastError: Throwable? = null
            for (attempt in 1..3) {
                try {
                    putBytes(ctx, "/files/$fileId/blob/$kind", bytes)
                    lastError = null
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    lastError = e
                    if (attempt < 3) delay(attempt * 3000L)
                }
            }
            if (lastError != null) throw lastError
        }
        return fileId
    }
}

fun encryptedAlbumTitle(kind: String): String = when (kind) {
    "main" -> "הגלריה הכללית"
    "favorites" -> "מועדפים"
    "private" -> "אלבום פרטי"
    "ai" -> "תמונות AI"
    else -> "אלבום"
}

@Composable
private fun EncTextField(
    value: String, onChange: (String) -> Unit, label: String,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label, color = EncDim) },
        singleLine = true,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = if (password)
                androidx.compose.ui.text.input.KeyboardType.NumberPassword
            else androidx.compose.ui.text.input.KeyboardType.Text),
        shape = RoundedCornerShape(Coss.RadiusSmall),
        visualTransformation = if (password) {
            PasswordVisualTransformation()
        } else {
            androidx.compose.ui.text.input.VisualTransformation.None
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = EncAccent,
            unfocusedBorderColor = Coss.BorderStrong,
            focusedContainerColor = Coss.Muted,
            unfocusedContainerColor = Coss.Muted,
            focusedTextColor = EncTxt, unfocusedTextColor = EncTxt,
            cursorColor = EncAccent
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
fun EncryptedAlbumsScreen(onToast: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var albums by remember { mutableStateOf<List<EncAlbum>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var vaultOpen by remember { mutableStateOf(false) }
    var vaultPassword by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<EncAlbum?>(null) }
    var files by remember { mutableStateOf<List<EncFile>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var privateDialog by remember { mutableStateOf<EncAlbum?>(null) }
    var newAlbumOpen by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<EncFile?>(null) }
    val thumbCache = remember { mutableMapOf<String, Bitmap>() }

    // יציאה מהמסך נועלת הכול: masterKey וכל albumKey נמחקים.
    DisposableEffect(Unit) {
        onDispose {
            EncryptedSession.lockAll()
            thumbCache.clear()
        }
    }

    fun openMasterAlbums(list: List<EncAlbum>) {
        val master = EncryptedSession.masterKey ?: return
        scope.launch {
            for (album in list) {
                if (album.kind == "private") continue
                album.displayName = encryptedAlbumTitle(album.kind)
                try {
                    val key = if (album.wrappedKey != null) {
                        withContext(Dispatchers.Default) {
                            EncryptedCrypto.decrypt(master, album.wrappedKey)
                        }
                    } else {
                        // פתיחה ראשונה: albumKey נוצר בטלפון, לשרת
                        // הולכת רק העטיפה ב-masterKey.
                        val fresh = EncryptedCrypto.randomKey()
                        val meta = EncryptedCrypto.encrypt(
                            fresh,
                            JSONObject().put("name", encryptedAlbumTitle(album.kind))
                                .toString().toByteArray(Charsets.UTF_8)
                        )
                        EncryptedApi.setAlbumKey(
                            context, album.id,
                            EncryptedCrypto.encrypt(master, fresh), meta
                        )
                        fresh
                    }
                    EncryptedSession.albumKeys[album.id] = key
                    if (album.kind == "regular" && album.encryptedMeta != null) {
                        runCatching {
                            val meta = JSONObject(
                                String(
                                    EncryptedCrypto.decrypt(
                                        key, album.encryptedMeta
                                    ), Charsets.UTF_8
                                )
                            )
                            album.displayName =
                                meta.optString("name").ifBlank { encryptedAlbumTitle(album.kind) }
                        }
                    }
                } catch (_: Exception) {
                    // אלבום שלא נפתח נשאר נעול; השאר ממשיכים.
                }
            }
            albums = list.toList()
        }
    }

    fun loadAlbums() {
        loading = true
        scope.launch {
            try {
                if (Account.info(context) == null) {
                    error = "עוד אין חשבון גלריה. צור משתמש מההגדרות."
                    albums = emptyList()
                } else {
                    val list = EncryptedApi.albums(context)
                        .filter { it.kind != "ai" }
                        .sortedBy {
                            when (it.kind) {
                                "main" -> 0; "favorites" -> 1
                                "private" -> 3; else -> 2
                            }
                        }
                    list.forEach { it.displayName = encryptedAlbumTitle(it.kind) }
                    albums = list
                    error = null
                    if (vaultOpen) openMasterAlbums(list)
                }
            } catch (e: Exception) {
                error = Account.connectionFailureMessage(Account.server(context))
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadAlbums() }

    fun unlockVaultWith(master: ByteArray, password: String? = null) {
        EncryptedSession.masterKey = master
        vaultOpen = true
        vaultPassword = ""
        openMasterAlbums(albums)
        // סשן חשבון + עדכון עטיפות בשרת בשקט, בלי כפתור ידני.
        scope.launch {
            Account.establishSession(context, master)
            if (password != null) {
                Account.completeVault(context, password)
            }
        }
        onToast("הגלריה פתוחה")
    }

    fun loadFiles(album: EncAlbum) {
        val key = EncryptedSession.albumKeys[album.id] ?: return
        busy = "טוען…"
        scope.launch {
            try {
                val list = EncryptedApi.files(context, album.id)
                withContext(Dispatchers.Default) {
                    for (f in list) {
                        runCatching {
                            val fileKey = EncryptedCrypto.decrypt(
                                key, f.wrappedFileKey
                            )
                            try {
                                val meta = JSONObject(
                                    String(
                                        EncryptedCrypto.decrypt(
                                            fileKey, f.encryptedMeta!!
                                        ), Charsets.UTF_8
                                    )
                                )
                                f.name = meta.optString("name")
                                f.uploadedAt = meta.optLong("uploaded_at")
                            } finally {
                                fileKey.fill(0)
                            }
                        }
                    }
                }
                files = list.sortedByDescending { it.uploadedAt }
                selected = album
            } catch (_: Exception) {
                onToast("טעינת האלבום נכשלה. בדוק חיבור לשרת")
            }
            busy = null
        }
    }

    fun closeSelected() {
        val album = selected
        // הפרטי ננעל בכל יציאה: פתיחה הבאה דורשת את המפתח המיוחד שוב.
        if (album?.kind == "private") {
            EncryptedSession.lockAlbum(album.id)
            thumbCache.clear()
        }
        selected = null
        files = emptyList()
        viewer = null
    }

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val album = selected ?: return@rememberLauncherForActivityResult
        val key = EncryptedSession.albumKeys[album.id]
            ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "מעלה…"
        scope.launch {
            try {
                val (name, mime, bytes) = withContext(Dispatchers.IO) {
                    var n = "IMG_${System.currentTimeMillis()}.jpg"
                    context.contentResolver.query(uri, null, null, null, null)
                        ?.use { c ->
                            val idx = c.getColumnIndex(
                                OpenableColumns.DISPLAY_NAME
                            )
                            if (idx >= 0 && c.moveToFirst()) {
                                n = c.getString(idx) ?: n
                            }
                        }
                    val type = context.contentResolver.getType(uri)
                        ?: "image/jpeg"
                    val data = context.contentResolver.openInputStream(uri)
                        ?.use { it.readBytes() }
                        ?: throw RuntimeException("read failed")
                    if (data.size > 95 * 1024 * 1024) {
                        throw RuntimeException("file too large")
                    }
                    Triple(n, type, data)
                }
                val (thumbs, width, height) = withContext(Dispatchers.Default) {
                    makeEncryptedThumbs(bytes)
                }
                EncryptedApi.uploadEncrypted(
                    context, album, key, name, mime, bytes, thumbs,
                    width, height
                )
                onToast("התמונה הועלתה")
                busy = null
                loadFiles(album)
            } catch (_: Throwable) {
                busy = null
                onToast("ההעלאה נכשלה")
            }
        }
    }

    Column(Modifier.fillMaxSize().background(EncBg).padding(bottom = 84.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected != null) {
                IconButton(onClick = { closeSelected() }) {
                    Icon(
                        Icons.Outlined.Close, "סגור אלבום", tint = EncTxt
                    )
                }
            }
            Text(
                selected?.displayName ?: "אלבומים",
                color = EncTxt, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (selected != null) {
                IconButton(onClick = { uploadLauncher.launch("image/*") }) {
                    Icon(
                        Icons.Outlined.FileUpload, "העלה תמונה", tint = EncTxt
                    )
                }
            } else if (vaultOpen) {
                IconButton(onClick = { newAlbumOpen = true }) {
                    Icon(Icons.Outlined.Add, "אלבום חדש", tint = EncTxt)
                }
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = EncAccent)
            }
            error != null && albums.isEmpty() -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(error!!, color = EncDim, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { loadAlbums() }) { Text("נסה שוב") }
            }
            !vaultOpen -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    Icons.Outlined.Lock, null, tint = EncAccent,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    "הגלריה נעולה", color = EncTxt, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "הסיסמה פותחת את כל האלבומים והתמונות בטלפון. " +
                        "האלבום הפרטי נפתח בנוסף רק בסיסמה הנפרדת " +
                        "שלו, בכל פתיחה.",
                    color = EncDim
                )
                EncTextField(
                    vaultPassword, { vaultPassword = it },
                    "סיסמה", password = true
                )
                Button(
                    onClick = {
                        scope.launch {
                            val master = withContext(Dispatchers.Default) {
                                Account.masterKeyWithPassword(
                                    context, vaultPassword
                                )
                            }
                            if (master == null) {
                                onToast("הסיסמה לא נכונה")
                            } else {
                                unlockVaultWith(master, vaultPassword)
                            }
                        }
                    },
                    enabled = vaultPassword.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("פתח את הגלריה") }
            }
            selected == null -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(albums, key = { it.id }) { album ->
                    val isPrivate = album.kind == "private"
                    val unlocked =
                        EncryptedSession.albumKeys.containsKey(album.id)
                    Column(
                        Modifier.clip(RoundedCornerShape(20.dp))
                            .background(EncCard)
                            .clickable {
                                if (isPrivate) {
                                    privateDialog = album
                                } else if (unlocked) {
                                    loadFiles(album)
                                } else {
                                    onToast("האלבום לא נפתח. בדוק חיבור ונסה שוב")
                                }
                            }
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (isPrivate) Icons.Outlined.Lock
                            else Icons.Outlined.PhotoLibrary,
                            null, tint = EncAccent,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            album.displayName, color = EncTxt,
                            fontWeight = FontWeight.Bold, fontSize = 16.sp
                        )
                        Text(
                            when {
                                isPrivate && album.wrappedKey == null ->
                                    "עוד לא הוגדרה סיסמה לאלבום הפרטי"
                                isPrivate ->
                                    "נפתח רק בסיסמת האלבום הפרטי, בכל פתיחה"
                                unlocked -> "פתוח"
                                else -> "נעול"
                            },
                            color = EncDim, fontSize = 13.sp
                        )
                    }
                }
            }
            else -> {
                val album = selected!!
                val key = EncryptedSession.albumKeys[album.id]
                if (files.isEmpty()) {
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Text(
                            "אין תמונות כאן עדיין.\n" +
                                "העלה עם כפתור ההעלאה.",
                            color = EncDim, textAlign = TextAlign.Center
                        )
                    }
                } else if (key != null) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(files, key = { it.id }) { file ->
                            val bitmap by produceState<Bitmap?>(
                                thumbCache[file.id], file.id
                            ) {
                                if (value == null) {
                                    value = runCatching {
                                        val plain = EncryptedApi
                                            .downloadDecrypted(
                                                context, file, key,
                                                "thumb200"
                                            )
                                        withContext(Dispatchers.Default) {
                                            BitmapFactory.decodeByteArray(
                                                plain, 0, plain.size
                                            )
                                        }?.also { thumbCache[file.id] = it }
                                    }.getOrNull()
                                }
                            }
                            Box(
                                Modifier.aspectRatio(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(EncCard)
                                    .clickable { viewer = file },
                                contentAlignment = Alignment.Center
                            ) {
                                val bmp = bitmap
                                if (bmp != null) {
                                    Image(
                                        bmp.asImageBitmap(), file.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        Icons.Outlined.Lock, null,
                                        tint = EncDim
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (busy != null) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    color = EncAccent, modifier = Modifier.size(20.dp)
                )
                Text(busy!!, color = EncDim)
            }
        }
    }

    privateDialog?.let { album ->
        PrivateAlbumDialog(
            setup = album.wrappedKey == null,
            onDismiss = { privateDialog = null },
            onConfirm = { passphrase ->
                privateDialog = null
                busy = "פותח אלבום פרטי…"
                scope.launch {
                    try {
                        val key = withContext(Dispatchers.Default) {
                            if (album.wrappedKey == null) {
                                val fresh = EncryptedCrypto.randomKey()
                                fresh to EncryptedCrypto
                                    .wrapPrivateAlbumKey(passphrase, fresh)
                            } else {
                                EncryptedCrypto.unwrapPrivateAlbumKey(
                                    passphrase, album.wrappedKey
                                ) to null
                            }
                        }
                        if (key.second != null) {
                            EncryptedApi.setAlbumKey(
                                context, album.id, key.second!!, null
                            )
                            // רענון העטיפה המקומית כדי שהפתיחה הבאה
                            // תדרוש את אותו מפתח מיוחד.
                            albums = albums.map {
                                if (it.id == album.id) {
                                    it.copy(wrappedKey = key.second)
                                } else it
                            }
                        }
                        EncryptedSession.albumKeys[album.id] = key.first
                        busy = null
                        loadFiles(
                            albums.firstOrNull { it.id == album.id } ?: album
                        )
                    } catch (_: Exception) {
                        busy = null
                        onToast(
                            if (album.wrappedKey == null) {
                                "הגדרת האלבום הפרטי נכשלה"
                            } else {
                                "הסיסמה לא נכונה"
                            }
                        )
                    }
                }
            }
        )
    }

    if (newAlbumOpen) {
        var name by remember { mutableStateOf("") }
        CossAlertDialog(
            onDismissRequest = { newAlbumOpen = false },
            title = {
                Text(
                    "אלבום חדש", color = EncTxt,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                EncTextField(name, { name = it }, "שם האלבום")
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val albumName = name.trim()
                        newAlbumOpen = false
                        val master = EncryptedSession.masterKey
                            ?: return@TextButton
                        busy = "יוצר אלבום…"
                        scope.launch {
                            try {
                                val albumKey = EncryptedCrypto.randomKey()
                                val meta = EncryptedCrypto.encrypt(
                                    albumKey,
                                    JSONObject().put("name", albumName)
                                        .toString()
                                        .toByteArray(Charsets.UTF_8)
                                )
                                val id = EncryptedApi.createRegularAlbum(
                                    context, meta,
                                    EncryptedCrypto.encrypt(master, albumKey)
                                )
                                EncryptedSession.albumKeys[id] = albumKey
                                busy = null
                                loadAlbums()
                            } catch (_: Exception) {
                                busy = null
                                onToast("יצירת האלבום נכשלה")
                            }
                        }
                    }
                ) { Text("צור", color = EncAccent) }
            },
            dismissButton = {
                TextButton(onClick = { newAlbumOpen = false }) {
                    Text("ביטול", color = EncDim)
                }
            }
        )
    }

    viewer?.let { file ->
        val album = selected
        val key = album?.let { EncryptedSession.albumKeys[it.id] }
        if (album != null && key != null) {
            Dialog(
                onDismissRequest = { viewer = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Column(
                    Modifier.fillMaxSize().background(EncBg).padding(12.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            file.name.ifBlank { "תמונה" },
                            color = EncTxt, modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            scope.launch {
                                try {
                                    EncryptedApi.deleteFile(context, file.id)
                                    viewer = null
                                    onToast("נמחקה")
                                    loadFiles(album)
                                } catch (_: Exception) {
                                    onToast("המחיקה נכשלה")
                                }
                            }
                        }) {
                            Icon(
                                Icons.Outlined.DeleteOutline, "מחק",
                                tint = EncDanger
                            )
                        }
                        IconButton(onClick = { viewer = null }) {
                            Icon(Icons.Outlined.Close, "סגור", tint = EncTxt)
                        }
                    }
                    val bitmap by produceState<Bitmap?>(null, file.id) {
                        value = runCatching {
                            val plain = EncryptedApi.downloadDecrypted(
                                context, file, key, "thumb1600"
                            )
                            withContext(Dispatchers.Default) {
                                BitmapFactory.decodeByteArray(
                                    plain, 0, plain.size
                                )
                            }
                        }.getOrNull()
                    }
                    Box(Modifier.fillMaxSize(), Alignment.Center) {
                        val bmp = bitmap
                        if (bmp != null) {
                            Image(
                                bmp.asImageBitmap(), file.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            CircularProgressIndicator(color = EncAccent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivateAlbumDialog(
    setup: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val valid = passphrase.length >= 4 &&
        (!setup || passphrase == confirm)
    CossAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (setup) "הגדר סיסמת אלבום פרטי" else "אלבום פרטי",
                color = EncTxt, fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (setup) {
                        "זו הפעם הראשונה, אז עדיין אין סיסמה לאלבום " +
                            "הפרטי — בחר עכשיו סיסמה חדשה. היא נפרדת " +
                            "מסיסמת החשבון, לא נפתחת ממנה ולא ממפתח " +
                            "השחזור, לא נשמרת בטלפון ולא בשרת, וצריך " +
                            "להקליד אותה בכל פתיחה. אם תשכח אותה, " +
                            "תמונות האלבום הפרטי אבודות."
                    } else {
                        "הקלד את סיסמת האלבום הפרטי. היא לא נשמרת " +
                            "בטלפון, ולכן צריך אותה בכל פתיחה מחדש."
                    },
                    color = EncDim
                )
                EncTextField(
                    passphrase, { passphrase = it },
                    "סיסמת האלבום הפרטי", password = true
                )
                if (setup) {
                    EncTextField(
                        confirm, { confirm = it },
                        "אימות סיסמה", password = true
                    )
                    if (confirm.isNotEmpty() && passphrase != confirm) {
                        Text("הסיסמאות לא זהות", color = EncDanger)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(passphrase) }
            ) {
                Text(
                    if (setup) "הגדר ופתח" else "פתח",
                    color = EncAccent
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ביטול", color = EncDim)
            }
        }
    )
}

/** כיוון EXIF מהמקור; NORMAL כשאין/לא קריא. */
fun exifOrientation(original: ByteArray): Int = runCatching {
    ExifInterface(ByteArrayInputStream(original)).getAttributeInt(
        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
}.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

/** החלת כיוון EXIF מלא (סיבוב + שיקוף) על ביטמפ מפוענח. */
fun applyExifOrientation(bmp: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f); matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f); matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        else -> return bmp
    }
    val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
    if (out !== bmp) bmp.recycle()
    return out
}

/**
 * ממוזערות JPEG בטלפון לפני הצפנה: 200/800/1600 לפי צד ארוך,
 * מסובבות לפי EXIF כך שהתצוגה נכונה. רוחב/גובה מוחזרים הם
 * מידות התצוגה (אחרי סיבוב), לא מידות החיישן הגולמיות.
 */
fun makeEncryptedThumbs(
    original: ByteArray
): Triple<Map<String, ByteArray>, Int, Int> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
    val rawWidth = bounds.outWidth
    val rawHeight = bounds.outHeight
    if (rawWidth <= 0 || rawHeight <= 0) return Triple(emptyMap(), 0, 0)
    val orientation = exifOrientation(original)
    val swaps = orientation in listOf(
        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_ROTATE_90,
        ExifInterface.ORIENTATION_TRANSVERSE, ExifInterface.ORIENTATION_ROTATE_270)
    val width = if (swaps) rawHeight else rawWidth
    val height = if (swaps) rawWidth else rawHeight
    var sample = 1
    while (maxOf(rawWidth, rawHeight) / (sample * 2) >= 1600) sample *= 2
    val decodedRaw = BitmapFactory.decodeByteArray(
        original, 0, original.size,
        BitmapFactory.Options().apply { inSampleSize = sample }
    ) ?: return Triple(emptyMap(), width, height)
    val decoded = applyExifOrientation(decodedRaw, orientation)
    val thumbs = mutableMapOf<String, ByteArray>()
    for ((kind, target) in listOf(
        "thumb200" to 200, "thumb800" to 800, "thumb1600" to 1600
    )) {
        val scale = minOf(1f, target.toFloat() / maxOf(decoded.width, decoded.height))
        val scaled = if (scale >= 1f) decoded else Bitmap.createScaledBitmap(
            decoded,
            maxOf(1, (decoded.width * scale).toInt()),
            maxOf(1, (decoded.height * scale).toInt()),
            true
        )
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        thumbs[kind] = out.toByteArray()
        if (scaled !== decoded) scaled.recycle()
    }
    decoded.recycle()
    return Triple(thumbs, width, height)
}
