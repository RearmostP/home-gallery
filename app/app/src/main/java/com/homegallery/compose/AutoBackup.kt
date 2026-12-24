package com.rearmostp.homegallery.compose

import android.Manifest
import android.util.Log
import android.content.Context
import android.content.pm.PackageManager
import android.media.ExifInterface
import android.net.ConnectivityManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * גיבוי אוטומטי מוצפן מתיקיות הטלפון (1.20.0).
 *
 * מיפוי: תיקיית המצלמה הולכת לגלריה הכללית (main), וכל תיקייה אחרת
 * לאלבום רגיל בשמה (קיים באותו שם בבעלות המשתמש, או חדש שנוצר
 * כשהגלריה פתוחה). האלבום הפרטי והמועדפים אינם יעדי גיבוי.
 *
 * רקע אמיתי בלי סיסמה: כשהגלריה פתוחה, מפתחות אלבומי היעד נשמרים
 * בטלפון עטופים במפתח Android Keystore של המכשיר (לא יוצא מהטלפון,
 * לא נשלח לשרת). כך הסריקה וההצפנה רצות ברקע גם כשהגלריה נעולה,
 * וההעלאה עצמה רוכבת על תור ה-ciphertext הקיים. כיבוי הגיבוי או
 * יציאה מהחשבון מוחקים את המפתחות השמורים. אם מפתח אלבום הוחלף
 * בשרת (הסרת חבר), טביעת העטיפה כבר לא תואמת והגיבוי עוצר עם
 * הודעה לפתוח את הגלריה, במקום להצפין למפתח ישן.
 *
 * דילוג כפילויות: רישום מקומי לפי אלבום יעד — מפתח מהיר
 * (מזהה מדיה+גודל+תאריך) ו-hash תוכן. אותו תוכן באותו אלבום לא
 * עולה פעמיים; בשני אלבומים הוא יופיע בשניהם. מזהה ההעלאה קבוע
 * ונגזר ממלח מקומי + אלבום + hash, אז ניסיון חוזר לא מכפיל בשרת
 * והשרת לא יכול לקשר אותו לתוכן.
 *
 * מחליף את גיבוי הטלפון הישן (העלאה לא מוצפנת לשרת הישן), שנמחק.
 */

private val RESERVED_ALBUM_NAMES = setOf(
    ".main", ".trash", "main", "ראשית", "גלריה כללית", "trash",
    "סל מיחזור", "ai", "favorites", "מועדפים", "private", "פרטי",
    "אלבום פרטי"
)

/** שם תיקייה בטלפון -> שם אלבום יעד. עברית ורווחים נשמרים. */
internal fun backupAlbumName(folderName: String?): String {
    val cleaned = (folderName ?: "")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim().trim('.').trim()
        .take(120).trim()
    val name = cleaned.ifBlank { "תיקייה" }
    return if (name.lowercase() in RESERVED_ALBUM_NAMES) "$name (טלפון)" else name
}

private const val PREFS = "backup"
private const val DONE_FILE = "auto_backup_done.txt"
private const val PERIODIC_WORK = "phone-backup-periodic"
private const val NOW_WORK = "phone-backup-now"
private const val KEY_FORCE = "force"
private const val MAX_UPLOAD_BYTES = 95L * 1024 * 1024
private const val MAX_PER_RUN = 200
private const val MAX_RUN_MS = 8 * 60 * 1000L
private const val MAX_ATTEMPTS = 10

data class BucketInfo(
    val id: String,
    val name: String,
    val path: String,
    val count: Int
) {
    /** תיקיית מצלמה: שם Camera או נתיב DCIM/Camera. */
    val isCamera: Boolean
        get() = name.equals("Camera", ignoreCase = true) ||
            path.replace('\\', '/').trim('/')
                .lowercase().endsWith("dcim/camera")

    /** לאן התיקייה מגובה, בשפת המשתמש. */
    val targetLabel: String
        get() = if (isCamera) "גלריה כללית"
        else "אלבום \"${backupAlbumName(name)}\""
}

/** חיבור תיקיית טלפון לאלבום יעד, נשמר כשהגלריה פתוחה. */
data class BackupTarget(
    val bucketId: String,
    val folderName: String,
    val albumId: String,
    val albumName: String,
    /** hash של wrapped_album_key בשרת, לזיהוי החלפת מפתח. */
    val wrappedKeyHash: String
)

data class BackupStatus(
    val enabled: Boolean,
    val wifiOnly: Boolean,
    val chargingOnly: Boolean = false,
    val running: Boolean,
    val lastBackupMs: Long,
    val uploadedCount: Int,
    val lastError: String
)

object Backup {
    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean("enabled", false)

    fun setEnabled(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("enabled", v).apply()

    /** ברירת מחדל: רק WiFi (רשת לא־מRearmostPה), כדי לא לשרוף חבילת גלישה. */
    fun isWifiOnly(ctx: Context): Boolean =
        prefs(ctx).getBoolean("wifi_only", true)

    fun setWifiOnly(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("wifi_only", v).apply()

    fun isChargingOnly(ctx: Context): Boolean =
        prefs(ctx).getBoolean("charging_only", false)

    fun setChargingOnly(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("charging_only", v).apply()

    fun selectedBuckets(ctx: Context): Set<String> =
        prefs(ctx).getStringSet("buckets", emptySet())?.toSet() ?: emptySet()

    fun setSelectedBuckets(ctx: Context, ids: Set<String>) =
        prefs(ctx).edit().putStringSet("buckets", HashSet(ids)).apply()

    fun status(ctx: Context): BackupStatus {
        val p = prefs(ctx)
        val runningSince = p.getLong("running_since", 0)
        return BackupStatus(
            enabled = p.getBoolean("enabled", false),
            wifiOnly = p.getBoolean("wifi_only", true),
            chargingOnly = p.getBoolean("charging_only", false),
            running = runningSince > 0 &&
                System.currentTimeMillis() - runningSince < 15 * 60 * 1000L,
            lastBackupMs = p.getLong("last_backup_ms", 0),
            uploadedCount = p.getInt("auto_uploaded_count", 0),
            lastError = p.getString("last_error", "") ?: ""
        )
    }

    internal fun recordError(ctx: Context, msg: String) =
        prefs(ctx).edit().putString("last_error", msg).apply()

    /** נקרא מתור ההעלאה אחרי שתמונת גיבוי עלתה לשרת. */
    internal fun noteUploaded(ctx: Context) {
        val p = prefs(ctx)
        synchronized(p) {
            p.edit()
                .putInt("auto_uploaded_count",
                    p.getInt("auto_uploaded_count", 0) + 1)
                .putLong("last_backup_ms", System.currentTimeMillis())
                .putString("last_error", "")
                .apply()
        }
    }

    /** האם מותר להעלות גיבוי עכשיו לפי WiFi/טעינה. */
    fun canUploadNow(ctx: Context): Boolean {
        if (isWifiOnly(ctx)) {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            if (cm?.isActiveNetworkMetered == true) return false
        }
        if (isChargingOnly(ctx)) {
            val bm = ctx.getSystemService(BatteryManager::class.java)
            if (bm?.isCharging != true) return false
        }
        return true
    }

    // ---- מיפוי תיקיות לאלבומים ----

    fun targets(ctx: Context): List<BackupTarget> {
        val raw = prefs(ctx).getString("targets", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                BackupTarget(
                    bucketId = o.optString("bucket"),
                    folderName = o.optString("folder"),
                    albumId = o.optString("album"),
                    albumName = o.optString("album_name"),
                    wrappedKeyHash = o.optString("wrapped_hash")
                )
            }.filter { it.bucketId.isNotBlank() && it.albumId.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveTargets(ctx: Context, list: List<BackupTarget>) {
        val arr = JSONArray()
        for (t in list) {
            arr.put(JSONObject()
                .put("bucket", t.bucketId)
                .put("folder", t.folderName)
                .put("album", t.albumId)
                .put("album_name", t.albumName)
                .put("wrapped_hash", t.wrappedKeyHash))
        }
        prefs(ctx).edit().putString("targets", arr.toString()).apply()
    }

    /** כיבוי/יציאה: מוחקים מפתחות שמורים ומיפוי, לא את הבחירות. */
    fun clearKeysAndTargets(ctx: Context) {
        AutoBackupKeys.clearAll(ctx)
        prefs(ctx).edit().remove("targets").apply()
    }

    fun clearForSignOut(ctx: Context) {
        setEnabled(ctx, false)
        clearKeysAndTargets(ctx)
        BackupScheduler.sync(ctx, runNow = false)
    }

    // ---- הרשאות ----

    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(ctx: Context): Boolean {
        if (ContextCompat.checkSelfPermission(ctx, requiredPermission()) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        return Build.VERSION.SDK_INT >= 34 &&
            ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasPartialPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 34 && hasPermission(ctx) &&
            ContextCompat.checkSelfPermission(
                ctx, Manifest.permission.READ_MEDIA_IMAGES
            ) != PackageManager.PERMISSION_GRANTED

    // ---- MediaStore ----

    private fun isOwnDownloadPath(path: String): Boolean =
        path.replace('\\', '/').contains("Pictures/גלריה")

    fun listBuckets(ctx: Context): List<BucketInfo> {
        if (!hasPermission(ctx)) return emptyList()
        val hasRelPath = Build.VERSION.SDK_INT >= 29
        val projection = mutableListOf(
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        )
        projection += if (hasRelPath) MediaStore.Images.Media.RELATIVE_PATH
        else @Suppress("DEPRECATION") MediaStore.Images.Media.DATA
        val byId = LinkedHashMap<String, BucketInfo>()
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection.toTypedArray(),
            null, null, null
        )?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val nameIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val pathIdx = c.getColumnIndexOrThrow(projection[2])
            while (c.moveToNext()) {
                val path = c.getString(pathIdx) ?: ""
                if (isOwnDownloadPath(path)) continue
                val id = c.getString(idIdx) ?: continue
                val prev = byId[id]
                byId[id] = if (prev == null) {
                    BucketInfo(
                        id = id,
                        name = c.getString(nameIdx)?.ifBlank { null } ?: "תיקייה",
                        path = displayPath(path, hasRelPath),
                        count = 1
                    )
                } else prev.copy(count = prev.count + 1)
            }
        }
        // מצלמה ראשונה, אחר כך לפי כמות.
        return byId.values.sortedWith(
            compareByDescending<BucketInfo> { it.isCamera }
                .thenByDescending { it.count })
    }

    private fun displayPath(raw: String, isRelative: Boolean): String {
        val p = raw.replace('\\', '/').trim('/')
        if (isRelative) return p
        val marker = "/storage/emulated/0/"
        return if (p.startsWith(marker.trim('/')))
            p.removePrefix(marker.trim('/'))
        else p.substringBeforeLast('/', p)
    }

    internal data class MediaItem(
        val uri: Uri,
        val mediaId: Long,
        val bucketId: String,
        val name: String,
        val mime: String,
        val size: Long,
        val dateModified: Long,
        val dateTaken: Long
    ) {
        fun fastKey(albumId: String): String =
            "f|$albumId|$mediaId|$size|$dateModified"
    }

    internal fun queryItems(ctx: Context, bucketIds: Set<String>): List<MediaItem> {
        if (bucketIds.isEmpty() || !hasPermission(ctx)) return emptyList()
        val hasRelPath = Build.VERSION.SDK_INT >= 29
        val projection = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.BUCKET_ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.MIME_TYPE,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.DATE_TAKEN
        )
        projection += if (hasRelPath) MediaStore.Images.Media.RELATIVE_PATH
        else @Suppress("DEPRECATION") MediaStore.Images.Media.DATA
        val placeholders = bucketIds.joinToString(",") { "?" }
        val out = ArrayList<MediaItem>()
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection.toTypedArray(),
            "${MediaStore.Images.Media.BUCKET_ID} IN ($placeholders)",
            bucketIds.toTypedArray(),
            "${MediaStore.Images.Media.DATE_MODIFIED} DESC"
        )?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val bucketIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
            val nameIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val mimeIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val dateIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val takenIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
            val pathIdx = c.getColumnIndexOrThrow(projection[7])
            while (c.moveToNext()) {
                val path = c.getString(pathIdx) ?: ""
                if (isOwnDownloadPath(path)) continue
                val size = c.getLong(sizeIdx)
                if (size <= 0) continue
                val mediaId = c.getLong(idIdx)
                out += MediaItem(
                    uri = Uri.withAppendedPath(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        mediaId.toString()),
                    mediaId = mediaId,
                    bucketId = c.getString(bucketIdx) ?: continue,
                    name = c.getString(nameIdx)?.ifBlank { null }
                        ?: "IMG_$mediaId.jpg",
                    mime = c.getString(mimeIdx)?.ifBlank { null }
                        ?: "image/jpeg",
                    size = size,
                    dateModified = c.getLong(dateIdx),
                    dateTaken = c.getLong(takenIdx)
                )
            }
        }
        return out
    }

    /** כמה תמונות עוד לא גובו (מפתח מהיר, בלי לקרוא קבצים). */
    fun pendingCount(ctx: Context): Int? {
        if (!hasPermission(ctx)) return null
        val selected = selectedBuckets(ctx)
        if (selected.isEmpty()) return 0
        val byBucket = targets(ctx).associateBy { it.bucketId }
        if (byBucket.isEmpty()) return null
        val done = loadDone(ctx)
        return queryItems(ctx, selected).count { item ->
            val albumId = byBucket[item.bucketId]?.albumId
                ?: return@count false
            item.fastKey(albumId) !in done
        }
    }

    fun maybeAutoSelectCamera(ctx: Context, buckets: List<BucketInfo>): Boolean {
        val p = prefs(ctx)
        if (p.getBoolean("buckets_initialized", false)) return false
        if (buckets.isEmpty()) return false
        p.edit().putBoolean("buckets_initialized", true).apply()
        if (selectedBuckets(ctx).isNotEmpty()) return false
        val camera = buckets.firstOrNull { it.isCamera } ?: return false
        setSelectedBuckets(ctx, setOf(camera.id))
        return true
    }

    // ---- רישום כפילויות מקומי ----

    private val doneLock = Any()

    internal fun loadDone(ctx: Context): HashSet<String> {
        val f = File(ctx.filesDir, DONE_FILE)
        if (!f.exists()) return HashSet()
        return runCatching {
            f.bufferedReader().useLines { lines ->
                lines.filter { it.isNotBlank() }.toHashSet()
            }
        }.getOrDefault(HashSet())
    }

    internal fun markDone(ctx: Context, keys: List<String>) {
        if (keys.isEmpty()) return
        synchronized(doneLock) {
            runCatching {
                FileOutputStream(File(ctx.filesDir, DONE_FILE), true).use { out ->
                    keys.forEach {
                        out.write((it + "\n").toByteArray(Charsets.UTF_8))
                    }
                    out.flush()
                }
            }
        }
    }

    /** מלח מקומי למזהה העלאה קבוע; לא יוצא מהטלפון. */
    internal fun deviceSalt(ctx: Context): String {
        val p = prefs(ctx)
        p.getString("device_salt", null)?.let { return it }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        p.edit().putString("device_salt", salt).apply()
        return salt
    }
}

/**
 * מפתחות אלבומי גיבוי עטופים במפתח Android Keystore של המכשיר.
 * המפתח העוטף לא יוצא מהטלפון; בלי המכשיר העטיפות חסרות ערך.
 */
object AutoBackupKeys {
    private const val ALIAS = "home-gallery-auto-backup"
    private const val PREFS = "auto_backup_keys"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun store(ctx: Context, albumId: String, albumKey: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val wrapped = cipher.iv + cipher.doFinal(albumKey)
        prefs(ctx).edit()
            .putString(albumId,
                Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .apply()
    }

    fun load(ctx: Context, albumId: String): ByteArray? {
        val raw = prefs(ctx).getString(albumId, null) ?: return null
        return runCatching {
            val wrapped = Base64.decode(raw, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, keystoreKey(),
                GCMParameterSpec(128, wrapped.copyOfRange(0, 12)))
            cipher.doFinal(wrapped.copyOfRange(12, wrapped.size))
        }.getOrNull()
    }

    fun clearAll(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply {
                load(null); deleteEntry(ALIAS)
            }
        }
    }
}

object BackupScheduler {
    private fun constraints(ctx: Context): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(
                if (Backup.isWifiOnly(ctx)) NetworkType.UNMETERED
                else NetworkType.CONNECTED
            )
            .setRequiresCharging(Backup.isChargingOnly(ctx))
            .build()

    fun sync(ctx: Context, runNow: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!Backup.isEnabled(ctx)) {
            wm.cancelUniqueWork(PERIODIC_WORK)
            wm.cancelUniqueWork(NOW_WORK)
            return
        }
        val periodic = PeriodicWorkRequestBuilder<BackupWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints(ctx))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(
            PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        if (runNow) enqueueNow(ctx, force = false, replace = true)
    }

    /** "גבה עכשיו": גם כשהאוטומטי כבוי, אבל מכבד WiFi/טעינה. */
    fun runNowManual(ctx: Context) =
        enqueueNow(ctx, force = true, replace = true)

    fun onAppStart(ctx: Context) {
        if (!Backup.isEnabled(ctx)) return
        sync(ctx, runNow = false)
        enqueueNow(ctx, force = false, replace = false)
    }

    /** סריקת השלמה אחרי פתיחת גלריה, בלי להחליף ריצה קיימת. */
    fun catchUp(ctx: Context) {
        if (!Backup.isEnabled(ctx)) return
        sync(ctx, runNow = false)
        enqueueNow(ctx, force = false, replace = false)
    }

    private fun enqueueNow(ctx: Context, force: Boolean, replace: Boolean) {
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
            // מזורז: בלי זה JobScheduler של אנדרואיד 14+ דוחה
            // את הריצה ב"גמישות" גם כשלחצו "גבה עכשיו".
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(constraints(ctx))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_FORCE to force))
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            NOW_WORK,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            req
        )
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) :
    CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val force = inputData.getBoolean(KEY_FORCE, false)
        if (!Backup.isEnabled(ctx) && !force) return Result.success()

        if (!Backup.hasPermission(ctx)) {
            Backup.recordError(ctx, "אין הרשאת גישה לתמונות בטלפון")
            return Result.success()
        }
        val selected = Backup.selectedBuckets(ctx)
        if (selected.isEmpty()) return Result.success()
        val byBucket = Backup.targets(ctx).associateBy { it.bucketId }
        if (byBucket.isEmpty() || selected.none { it in byBucket }) {
            Backup.recordError(ctx,
                "פתח את הגלריה כדי לחבר את התיקיות לאלבומים")
            // חיבור התיקיות קורה כשהגלריה פתוחה; מנסים שוב
            // במקום לוותר, כדי שמרוץ עם החיבור יתאושש לבד.
            return if (runAttemptCount < MAX_ATTEMPTS) Result.retry()
            else Result.success()
        }
        if (Account.sessionToken(ctx) == null) {
            Backup.recordError(ctx,
                "פתח את הגלריה כדי לחדש את החיבור לשרת")
            return Result.success()
        }

        GalleryTsnet.ensureConnected(ctx)

        // אימות מול השרת: אלבום היעד קיים, יש הרשאת העלאה,
        // ומפתח האלבום לא הוחלף מאז החיבור.
        val serverAlbums = try {
            EncryptedApi.albums(ctx).associateBy { it.id }
        } catch (e: Exception) {
            Backup.recordError(ctx, "אין חיבור לשרת הגלריה")
            return if (runAttemptCount < MAX_ATTEMPTS) Result.retry()
            else Result.success()
        }
        for (target in byBucket.values.filter { it.bucketId in selected }) {
            val album = serverAlbums[target.albumId]
            if (album == null || !album.canUpload ||
                album.kind == "private" || album.kind == "favorites" ||
                album.kind == "ai") {
                Backup.recordError(ctx,
                    "אלבום היעד \"${target.albumName}\" לא זמין לגיבוי")
                return Result.success()
            }
            val wrappedHash = album.wrappedKey?.let {
                EncryptedCrypto.sha256Hex(it)
            } ?: ""
            if (target.wrappedKeyHash.isNotBlank() &&
                wrappedHash != target.wrappedKeyHash) {
                Backup.recordError(ctx,
                    "מפתח האלבום \"${target.albumName}\" השתנה. " +
                        "פתח את הגלריה כדי לחבר מחדש")
                return Result.success()
            }
            if (AutoBackupKeys.load(ctx, target.albumId) == null) {
                Backup.recordError(ctx,
                    "פתח את הגלריה כדי לחבר את התיקיות לאלבומים")
                return Result.success()
            }
        }

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong("running_since", System.currentTimeMillis()).apply()
        try {
            val done = Backup.loadDone(ctx)
            val pending = Backup.queryItems(ctx, selected).filter { item ->
                val albumId = byBucket[item.bucketId]?.albumId
                    ?: return@filter false
                item.fastKey(albumId) !in done
            }
            if (pending.isEmpty()) {
                prefs.edit()
                    .putLong("last_backup_ms", System.currentTimeMillis())
                    .putString("last_error", "")
                    .apply()
                return Result.success()
            }

            val salt = Backup.deviceSalt(ctx)
            val queued = AtomicInteger(0)
            val failures = AtomicInteger(0)
            val processed = AtomicInteger(0)
            val lastError = java.util.concurrent.atomic.AtomicReference("")
            val deadline = System.currentTimeMillis() + MAX_RUN_MS
            val batch = pending.take(MAX_PER_RUN)

            coroutineScope {
                val semaphore = Semaphore(2)
                batch.map { item ->
                    async {
                        semaphore.withPermit {
                            if (System.currentTimeMillis() > deadline) {
                                return@withPermit
                            }
                            processed.incrementAndGet()
                            try {
                                queueOne(ctx, item, byBucket, done, salt)
                                if (queued.incrementAndGet() % 5 == 1) {
                                    UploadQueue.enqueueWork(ctx)
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                Log.e("AutoBackup", "queue failed", e)
                                failures.incrementAndGet()
                                lastError.set(
                                    e.message ?: "שגיאת גיבוי")
                            }
                        }
                    }
                }.awaitAll()
            }

            if (queued.get() > 0) UploadQueue.enqueueWork(ctx)
            val remaining = pending.size - processed.get()
            prefs.edit()
                .putString("last_error",
                    if (failures.get() > 0) lastError.get() else "")
                .apply()
            val shouldRetry = (remaining > 0 || failures.get() > 0) &&
                runAttemptCount < MAX_ATTEMPTS
            return if (shouldRetry) Result.retry() else Result.success()
        } finally {
            prefs.edit().putLong("running_since", 0).apply()
        }
    }

    private suspend fun queueOne(
        ctx: Context,
        item: Backup.MediaItem,
        byBucket: Map<String, BackupTarget>,
        done: MutableSet<String>,
        salt: String
    ) {
        val target = byBucket[item.bucketId]
            ?: throw RuntimeException("תיקייה לא מחוברת לאלבום")
        if (item.size > MAX_UPLOAD_BYTES) {
            // מסמנים כטופל כדי לא לנסות שוב בכל ריצה.
            Backup.markDone(ctx, listOf(item.fastKey(target.albumId)))
            throw RuntimeException("${item.name} גדולה מדי לגיבוי")
        }
        val bytes = withContext(Dispatchers.IO) {
            ctx.contentResolver.openInputStream(item.uri)
                ?.use { it.readBytes() }
                ?: throw RuntimeException("קריאת ${item.name} נכשלה")
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        val hashKey = "h|${target.albumId}|$hash"
        val fastKey = item.fastKey(target.albumId)
        synchronized(done) {
            if (hashKey in done) {
                // אותו תוכן כבר באלבום הזה: רק מסמנים את המופע הזה.
                Backup.markDone(ctx, listOf(fastKey))
                done += fastKey
                return
            }
        }
        val clientId = UUID.nameUUIDFromBytes(
            "$salt|${target.albumId}|$hash".toByteArray(Charsets.UTF_8)
        ).toString()
        if (UploadQueue.isQueued(ctx, clientId)) return
        val albumKey = AutoBackupKeys.load(ctx, target.albumId)
            ?: throw RuntimeException("פתח את הגלריה כדי לחבר מחדש")
        try {
            val takenAt = item.dateTaken.takeIf { it > 0 }
                ?: exifTakenAt(bytes)
            val (thumbs, w, h) = withContext(Dispatchers.Default) {
                makeEncryptedThumbs(bytes)
            }
            val album = EncAlbum(
                id = target.albumId, kind = "regular",
                encryptedMeta = null, wrappedKey = null,
                canUpload = true, canDownload = true,
                displayName = target.albumName)
            UploadQueue.enqueueEncrypted(
                ctx, album, albumKey, item.name, item.mime, bytes,
                thumbs, w, h, takenAt = takenAt,
                clientUploadId = clientId,
                backupDoneKeys = listOf(fastKey, hashKey))
        } finally {
            albumKey.fill(0)
        }
    }

    private fun exifTakenAt(bytes: ByteArray): Long = runCatching {
        val exif = ExifInterface(ByteArrayInputStream(bytes))
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
        if (raw.isNullOrBlank()) 0L else
            SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
                .parse(raw)?.time ?: 0L
    }.getOrDefault(0L)
}
