package com.rearmostp.homegallery.compose

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * גיבוי אוטומטי של תמונות הטלפון לגלריה הביתית (כמו Google Photos פרטי).
 *
 * יעד: כל תיקייה בטלפון מגובה לאלבום בשרת עם אותו שם (Camera -> Camera,
 * "תמונות משפחה" -> "תמונות משפחה"). אם כבר קיים אלבום עם שם כזה, התמונות
 * נכנסות אליו ולא נוצר כפול: יצירת אלבום בשרת היא idempotent (makedirs
 * exist_ok) וגם ההעלאה עצמה יוצרת את התיקייה. שתי תיקיות עם אותו שם עלה
 * (DCIM/Camera ו-Pictures/Camera) מסונכרנות לאותו אלבום.
 *
 * דדופ: מצב מקומי בקובץ מפתחות (filesDir/backup_uploaded_keys.txt), שתי
 * שורות לכל תמונה שהועלתה, לפי אלבום יעד: "h:<אלבום>:<sha256>" (תוכן)
 * ו-"f:<אלבום>|<שם>|<גודל>|<תאריך>" (מפתח מהיר לספירת ממתינות בלי לקרוא
 * קבצים). אותו תוכן באותו אלבום לא יועלה פעמיים; אותו תוכן בשתי תיקיות
 * יופיע בשני האלבומים, כי כל תיקייה מסונכרנת לאלבום שלה. מפתחות ישנים
 * מהיעד הקבוע הקודם ("גיבוי טלפון") לא תואמים לפורמט החדש, אז תמונות
 * שכבר גובו לשם יועלו פעם אחת גם לאלבום התיקייה שלהן ויישארו גם בישן.
 * מחיקה מהשרת לא תגרום להעלאה חוזרת; איפוס נתוני האפליקציה כן (השרת
 * מזהה שם+hash זהים באותו אלבום ולא יוצר כפול).
 *
 * רק תמונות (MediaStore.Images), רק מתיקיות שהמשתמש בחר. תיקיית ההורדות
 * של האפליקציה עצמה (Pictures/גלריה) מוחרגת תמיד, כדי שתמונות AI/גלריה
 * שהורדו לטלפון לא יחזרו לשרת כ"גיבוי".
 */

/** שמות שהשרת ממפה למשהו מיוחד; תיקייה כזו מקבלת סיומת כדי לא ליפול לסל/ראשית/ai. */
private val RESERVED_ALBUM_NAMES = setOf(
    ".main", ".trash", "main", "ראשית", "trash", "סל מיחזור", "ai"
)

/**
 * שם תיקייה בטלפון -> שם אלבום בשרת. עברית ורווחים נשמרים כמו שהם;
 * רק תווים שהשרת עצמו מחליף ב-"_" (כמו safe() בשרת) מוחלפים גם כאן,
 * כדי שהשם שהאפליקציה מציגה יהיה השם שבאמת נוצר על הדיסק.
 */
internal fun backupAlbumName(folderName: String?): String {
    val cleaned = (folderName ?: "")
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim().trim('.').trim()
        .take(120).trim()
    val name = cleaned.ifBlank { "תיקייה" }
    return if (name.lowercase() in RESERVED_ALBUM_NAMES) "$name (טלפון)" else name
}

private const val PREFS = "backup"
private const val KEYS_FILE = "backup_uploaded_keys.txt"
private const val PERIODIC_WORK = "phone-backup-periodic"
private const val NOW_WORK = "phone-backup-now"
private const val KEY_FORCE = "force"

/** מעל זה השרת דוחה (100MB); משאירים מרווח ל-base64. */
private const val MAX_UPLOAD_BYTES = 95L * 1024 * 1024

/** תקרת ריצה אחת: WorkManager עוצר סביב 10 דקות, אז עוצרים קודם וממשיכים ב-retry. */
private const val MAX_PER_RUN = 300
private const val MAX_RUN_MS = 8 * 60 * 1000L
private const val MAX_ATTEMPTS = 10

data class BucketInfo(
    val id: String,
    val name: String,
    val path: String,
    val count: Int
)

data class BackupStatus(
    val enabled: Boolean,
    val wifiOnly: Boolean,
    val running: Boolean,
    val lastBackupMs: Long,
    val uploadedCount: Int,
    val lastError: String
)

object Backup {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("enabled", v).apply()

    /** ברירת מחדל: רק WiFi (רשת לא־מRearmostPה), כדי לא לשרוף חבילת גלישה. */
    fun isWifiOnly(ctx: Context): Boolean = prefs(ctx).getBoolean("wifi_only", true)
    fun setWifiOnly(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean("wifi_only", v).apply()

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
            // אם התהליך נהרג באמצע, הדגל נתקע; אחרי 15 דקות לא מאמינים לו.
            running = runningSince > 0 &&
                System.currentTimeMillis() - runningSince < 15 * 60 * 1000L,
            lastBackupMs = p.getLong("last_backup_ms", 0),
            uploadedCount = p.getInt("uploaded_count", 0),
            lastError = p.getString("last_error", "") ?: ""
        )
    }

    // ---- הרשאות ----

    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(ctx: Context): Boolean {
        if (ContextCompat.checkSelfPermission(ctx, requiredPermission()) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        // Android 14+: גישה חלקית ("בחר תמונות") — MediaStore יחזיר רק את הנבחרות.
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

    /** כל תיקיות התמונות בטלפון (buckets), בלי תיקיית ההורדות של האפליקציה. */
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
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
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
        return byId.values.sortedByDescending { it.count }
    }

    private fun displayPath(raw: String, isRelative: Boolean): String {
        val p = raw.replace('\\', '/').trim('/')
        if (isRelative) return p
        // DATA הוא נתיב מלא; מציגים מהחלק שאחרי אחסון פנימי.
        val marker = "/storage/emulated/0/"
        return if (p.startsWith(marker.trim('/'))) p.removePrefix(marker.trim('/'))
        else p.substringBeforeLast('/', p)
    }

    internal data class MediaItem(
        val uri: Uri,
        val name: String,
        val size: Long,
        val dateModified: Long,
        /** אלבום היעד בשרת: שם תיקיית המקור בטלפון (אחרי backupAlbumName). */
        val album: String
    ) {
        val fastKey: String
            get() = "f:${album.replace('\n', ' ').replace('|', ' ')}|" +
                "${name.replace('\n', ' ').replace('|', ' ')}|$size|$dateModified"
    }

    /** שם תיקיית העלה מנתיב MediaStore, כגיבוי כשאין BUCKET_DISPLAY_NAME. */
    private fun leafFolderName(path: String, isRelative: Boolean): String? {
        val p = path.replace('\\', '/').trim('/')
        if (p.isBlank()) return null
        // RELATIVE_PATH הוא תיקייה ("DCIM/Camera"); DATA הוא קובץ מלא,
        // אז התיקייה היא החלק שלפני שם הקובץ.
        val dir = if (isRelative) p else p.substringBeforeLast('/', "")
        return dir.substringAfterLast('/').ifBlank { null }
    }

    /** תמונות מהתיקיות שנבחרו, חדשות קודם (כמו Google Photos). */
    internal fun queryItems(ctx: Context, bucketIds: Set<String>): List<MediaItem> {
        if (bucketIds.isEmpty() || !hasPermission(ctx)) return emptyList()
        val hasRelPath = Build.VERSION.SDK_INT >= 29
        val projection = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME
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
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            val dateIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
            val bucketIdx =
                c.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val pathIdx = c.getColumnIndexOrThrow(projection[5])
            while (c.moveToNext()) {
                val path = c.getString(pathIdx) ?: ""
                if (isOwnDownloadPath(path)) continue
                val size = c.getLong(sizeIdx)
                if (size <= 0) continue
                // יעד = שם תיקיית המקור; BUCKET_DISPLAY_NAME הוא שם העלה,
                // ומהנתיב כגיבוי אם הוא ריק.
                val folder = c.getString(bucketIdx)?.ifBlank { null }
                    ?: leafFolderName(path, hasRelPath)
                out += MediaItem(
                    uri = Uri.withAppendedPath(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(idIdx).toString()
                    ),
                    name = c.getString(nameIdx)?.ifBlank { null }
                        ?: "IMG_${c.getLong(idIdx)}.jpg",
                    size = size,
                    dateModified = c.getLong(dateIdx),
                    album = backupAlbumName(folder)
                )
            }
        }
        return out
    }

    /** כמה תמונות מהתיקיות שנבחרו עוד לא גובו (לפי מפתח מהיר, בלי לקרוא קבצים). */
    fun pendingCount(ctx: Context): Int? {
        if (!hasPermission(ctx)) return null
        val buckets = selectedBuckets(ctx)
        if (buckets.isEmpty()) return 0
        val keys = loadKeys(ctx)
        return queryItems(ctx, buckets).count { it.fastKey !in keys }
    }

    /**
     * בהפעלה ראשונה בוחרים אוטומטית את תיקיית המצלמה (Camera), אם קיימת,
     * כדי שהפעלה לא תהיה ריקה. אחר כך הבחירה כולה של המשתמש, גם אם כיבה הכול.
     */
    fun maybeAutoSelectCamera(ctx: Context, buckets: List<BucketInfo>): Boolean {
        val p = prefs(ctx)
        if (p.getBoolean("buckets_initialized", false)) return false
        if (buckets.isEmpty()) return false
        p.edit().putBoolean("buckets_initialized", true).apply()
        if (selectedBuckets(ctx).isNotEmpty()) return false
        val camera = buckets.firstOrNull { it.name.equals("Camera", ignoreCase = true) }
            ?: return false
        setSelectedBuckets(ctx, setOf(camera.id))
        return true
    }

    // ---- מצב דדופ מקומי ----

    internal fun loadKeys(ctx: Context): HashSet<String> {
        val f = File(ctx.filesDir, KEYS_FILE)
        if (!f.exists()) return HashSet()
        return f.bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.toHashSet()
        }
    }

    internal fun appendKeys(ctx: Context, keys: List<String>) {
        FileOutputStream(File(ctx.filesDir, KEYS_FILE), true).use { out ->
            keys.forEach { out.write((it + "\n").toByteArray(Charsets.UTF_8)) }
            out.flush()
        }
    }
}

object BackupScheduler {
    private fun constraints(ctx: Context): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(
                if (Backup.isWifiOnly(ctx)) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .build()

    /**
     * מסנכרן את העבודות עם ההגדרות: תקופתית כל 6 שעות כשהגיבוי מופעל,
     * וביטול הכול כשהוא כבוי. runNow מוסיף ריצה מיידית (הפעלה/שינוי תיקיות).
     */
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
        wm.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        if (runNow) enqueueNow(ctx, force = false, replace = true)
    }

    /** "גבה עכשיו" — עובד גם כשהגיבוי האוטומטי כבוי, אבל מכבד "רק WiFi". */
    fun runNowManual(ctx: Context) = enqueueNow(ctx, force = true, replace = true)

    /** בפתיחת האפליקציה: מרענן את התקופתית ומריץ ריצה אחת אם לא רצה כבר. */
    fun onAppStart(ctx: Context) {
        if (!Backup.isEnabled(ctx)) return
        sync(ctx, runNow = false)
        enqueueNow(ctx, force = false, replace = false)
    }

    private fun enqueueNow(ctx: Context, force: Boolean, replace: Boolean) {
        val req = OneTimeWorkRequestBuilder<BackupWorker>()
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

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val force = inputData.getBoolean(KEY_FORCE, false)
        if (!Backup.isEnabled(ctx) && !force) return Result.success()

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun recordError(msg: String) = prefs.edit().putString("last_error", msg).apply()

        if (!Backup.hasPermission(ctx)) {
            recordError("אין הרשאת גישה לתמונות בטלפון")
            return Result.success() // retry לא ייתן הרשאה; ההגדרות יבקשו אותה
        }
        val buckets = Backup.selectedBuckets(ctx)
        if (buckets.isEmpty()) return Result.success()

        // ה-worker יכול לרוץ בלי שהמסך הראשי נפתח; כתובת השרת מההגדרות.
        val galleryPrefs = ctx.getSharedPreferences("gallery", Context.MODE_PRIVATE)
        Api.base = galleryPrefs.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER

        // אם חיבור ה-Tailscale באפליקציה דלוק, מעלים את הצומת ומחכים
        // שיתחבר כדי שההעלאות יעברו דרכו; אם לא התחבר — fallback למכשיר.
        GalleryTsnet.ensureConnected(ctx)

        prefs.edit().putLong("running_since", System.currentTimeMillis()).apply()
        try {
            val keys = Backup.loadKeys(ctx)
            val pending = Backup.queryItems(ctx, buckets).filter { it.fastKey !in keys }
            if (pending.isEmpty()) {
                prefs.edit()
                    .putLong("last_backup_ms", System.currentTimeMillis())
                    .putString("last_error", "")
                    .apply()
                return Result.success()
            }

            // אלבום לכל תיקיית מקור במנה הזו. יצירה idempotent בשרת:
            // אלבום קיים באותו שם פשוט ממשיך לקבל את התמונות (סנכרון),
            // לא נוצר כפול. כשל כאן = אין חיבור, לא מנסים להעלות.
            try {
                pending.take(MAX_PER_RUN).map { it.album }.distinct()
                    .forEach { Api.createAlbum(it) }
            } catch (e: Exception) {
                recordError("אין חיבור לשרת הגלריה (${e.message})")
                return if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
            }

            // שלוש העלאות במקביל: על קישור עם זמן-תגובה, סדרתי משאיר
            // את הצינור ריק רוב הזמן. יותר משלוש לא עוזר ומעמיס על
            // מרכז המחשוב הקטן ועל יצירת הממוזערות שלו.
            val uploaded = AtomicInteger(0)
            val failures = AtomicInteger(0)
            val consecutiveFailures = AtomicInteger(0)
            val processed = AtomicInteger(0)
            val lastError = java.util.concurrent.atomic.AtomicReference("")
            val keysMutex = Mutex()
            val deadline = System.currentTimeMillis() + MAX_RUN_MS
            val batch = pending.take(MAX_PER_RUN)

            coroutineScope {
                val semaphore = Semaphore(3)
                batch.map { item ->
                    async {
                        semaphore.withPermit {
                            // שרת לא זמין: לא מנסים מאות קבצים עם timeout כל אחד.
                            if (consecutiveFailures.get() >= 3 ||
                                System.currentTimeMillis() > deadline
                            ) return@withPermit
                            processed.incrementAndGet()
                            try {
                                if (item.size > MAX_UPLOAD_BYTES) {
                                    throw RuntimeException("${item.name} גדולה מדי לגיבוי")
                                }
                                val bytes = ctx.contentResolver.openInputStream(item.uri)
                                    ?.use { it.readBytes() }
                                    ?: throw RuntimeException("קריאת ${item.name} נכשלה")
                                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                                    .joinToString("") { "%02x".format(it) }
                                // דדופ לפי אלבום יעד: אותו תוכן בתיקייה אחרת
                                // עדיין יופיע באלבום שלה.
                                val hashKey = "h:${item.album}:$hash"
                                val already = keysMutex.withLock { hashKey in keys }
                                if (already) {
                                    // אותו תוכן כבר באלבום הזה (שם אחר) — רק מסמנים.
                                    keysMutex.withLock {
                                        Backup.appendKeys(ctx, listOf(item.fastKey))
                                        keys += item.fastKey
                                    }
                                } else {
                                    Api.upload(item.album, item.name, bytes)
                                    keysMutex.withLock {
                                        Backup.appendKeys(ctx, listOf(hashKey, item.fastKey))
                                        keys += hashKey
                                        keys += item.fastKey
                                    }
                                    uploaded.incrementAndGet()
                                    synchronized(prefs) {
                                        prefs.edit()
                                            .putInt(
                                                "uploaded_count",
                                                prefs.getInt("uploaded_count", 0) + 1
                                            )
                                            .apply()
                                    }
                                }
                                consecutiveFailures.set(0)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) {
                                // כולל OOM: פריט אחד נכשל, לא כל הגיבוי/אפליקציה.
                                failures.incrementAndGet()
                                consecutiveFailures.incrementAndGet()
                                lastError.set(e.message ?: "שגיאת העלאה")
                            }
                        }
                    }
                }.awaitAll()
            }
            val uploadedCount = uploaded.get()
            val failureCount = failures.get()
            val processedCount = processed.get()

            val remaining = pending.size - processedCount
            val editor = prefs.edit().putString("last_error", lastError.get())
            if (failureCount == 0 && remaining == 0) {
                editor.putLong("last_backup_ms", System.currentTimeMillis())
            } else if (uploadedCount > 0) {
                editor.putLong("last_backup_ms", System.currentTimeMillis())
            }
            editor.apply()

            val shouldRetry = (remaining > 0 || failureCount > 0) &&
                runAttemptCount < MAX_ATTEMPTS
            return if (shouldRetry) Result.retry() else Result.success()
        } finally {
            prefs.edit().putLong("running_since", 0).apply()
        }
    }
}
