package com.rearmostp.homegallery.compose

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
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
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * מהירות (1.10.0): מטמון רשימה אטום + תור העלאה מוצפן ברקע.
 *
 * מטמון הרשימה שומר רק את מה שהשרת עצמו מחזיק: מזהים, סוג אלבום,
 * wrapped keys ו-encrypted meta ב-base64. בלי שמות, בלי מפתחות
 * גלויים ובלי האלבום הפרטי בכלל (לא האלבום ולא הקבצים שלו).
 * הפענוח קורה רק אחרי פתיחת הגלריה, מהזיכרון.
 *
 * תור ההעלאה: התמונה מוצפנת מיד כשהמפתח בזיכרון (כולל לפרטי,
 * ורק כשהוא פתוח), והדיסק מחזיק ciphertext בלבד בתיקיית
 * upload-queue/<uuid>/. ה-Worker מעלה ciphertext בלבד, בלי שום
 * מפתח, ולכן שורד יציאה וסגירת אפליקציה. client_upload_id הוא
 * ה-uuid של התיקייה, והשרת אידמפוטנטי עליו, אז retry לא מכפיל.
 */

object GalleryListCache {
    private fun file(ctx: Context) = File(ctx.filesDir, "list-cache.json")

    /** מטמון שייך לשרת+משתמש; חשבון אחר לא יראה רשימה של קודם. */
    private fun ownerTag(ctx: Context): String {
        val userId = Account.info(ctx)?.userId ?: ""
        val raw = Account.server(ctx) + "|" + userId
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun b64(bytes: ByteArray?): String? =
        bytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }

    private fun b64d(text: String?): ByteArray? =
        if (text.isNullOrBlank() || text == "null") null
        else runCatching { Base64.decode(text, Base64.NO_WRAP) }.getOrNull()

    data class Snapshot(
        val albums: List<EncAlbum>,
        val filesByAlbum: Map<String, List<EncFile>>
    )

    suspend fun save(
        ctx: Context, albums: List<EncAlbum>,
        filesByAlbum: Map<String, List<EncFile>>
    ) {
        // פרטי ו-AI לא נכנסים למטמון הרשימה בשום צורה.
        val visible = albums.filter { it.kind != "private" && it.kind != "ai" }
        if (visible.isEmpty()) return
        val albumsJson = JSONArray()
        for (a in visible) {
            albumsJson.put(JSONObject()
                .put("id", a.id).put("kind", a.kind)
                .put("encrypted_meta", b64(a.encryptedMeta))
                .put("wrapped_album_key", b64(a.wrappedKey))
                .put("can_upload", if (a.canUpload) 1 else 0)
                .put("can_download", if (a.canDownload) 1 else 0)
                .put("owner_id", a.ownerId)
                .put("member_count", a.memberCount)
                .put("file_count", a.fileCount))
        }
        val filesJson = JSONObject()
        for (a in visible) {
            val arr = JSONArray()
            for (f in filesByAlbum[a.id] ?: emptyList()) {
                // placeholder אופטימי של copy לא נשמר: אין לו id אמיתי.
                if (f.id.startsWith("pending-")) continue
                arr.put(JSONObject()
                    .put("id", f.id).put("album_id", f.albumId)
                    .put("wrapped_file_key", b64(f.wrappedFileKey))
                    .put("encrypted_meta", b64(f.encryptedMeta))
                    .put("created_at", f.createdAt)
                    .put("album_kind", a.kind))
            }
            filesJson.put(a.id, arr)
        }
        val root = JSONObject()
            .put("v", 1)
            .put("owner", ownerTag(ctx))
            .put("saved_at", System.currentTimeMillis())
            .put("albums", albumsJson)
            .put("files", filesJson)
        withContext(Dispatchers.IO) {
            val tmp = File(ctx.filesDir, "list-cache.json.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file(ctx))) {
                file(ctx).writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    suspend fun load(ctx: Context): Snapshot? = withContext(Dispatchers.IO) {
        runCatching {
            val f = file(ctx)
            if (!f.exists()) return@runCatching null
            val root = JSONObject(f.readText(Charsets.UTF_8))
            if (root.optInt("v") != 1) return@runCatching null
            if (root.optString("owner") != ownerTag(ctx)) {
                return@runCatching null
            }
            val albumsArr = root.optJSONArray("albums")
                ?: return@runCatching null
            val albums = (0 until albumsArr.length()).map { i ->
                val a = albumsArr.getJSONObject(i)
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
            }.filter { it.kind != "private" && it.kind != "ai" && it.id.isNotBlank() }
            val filesJson = root.optJSONObject("files") ?: JSONObject()
            val filesByAlbum = albums.associate { album ->
                val arr = filesJson.optJSONArray(album.id)
                val files = if (arr == null) emptyList() else
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        EncFile(
                            id = o.optString("id"),
                            albumId = o.optString("album_id")
                                .ifBlank { album.id },
                            wrappedFileKey =
                                b64d(o.optString("wrapped_file_key"))
                                    ?: ByteArray(0),
                            encryptedMeta =
                                b64d(o.optString("encrypted_meta")),
                            createdAt = o.optString("created_at"),
                            albumKind = album.kind
                        )
                    }.filter { it.id.isNotBlank() }
                album.id to files
            }
            if (albums.isEmpty()) null else Snapshot(albums, filesByAlbum)
        }.getOrNull()
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
        File(ctx.filesDir, "list-cache.json.tmp").delete()
    }
}

/** תיקיית תור ההעלאה: ciphertext בלבד, בלי מפתחות ובלי שמות גלויים. */
object UploadQueue {
    const val WORK_NAME = "gallery-upload-queue"

    fun root(ctx: Context) =
        File(ctx.filesDir, "upload-queue").apply { mkdirs() }

    fun pendingCount(ctx: Context): Int =
        root(ctx).listFiles()?.count {
            it.isDirectory && File(it, "meta.json").exists()
        } ?: 0

    /**
     * מצפין מיד (מקורי + ממוזערות + מטא) וכותב לתור. המפתח של
     * האלבום חייב להיות בזיכרון עכשיו; אחרי הכתיבה אין צורך בו.
     * meta.json נכתב אחרון, אז תיקייה בלי meta.json היא הצפנה
     * שטרם הסתיימה וה-Worker מתעלם ממנה.
     */
    /** האם תמונה עם מזהה קבוע כבר מחכה בתור (העלאת ZIP). */
    fun isQueued(ctx: Context, clientUploadId: String): Boolean =
        File(File(root(ctx), clientUploadId), "meta.json").exists()

    fun queuedAlbumId(ctx: Context, clientUploadId: String): String =
        runCatching {
            JSONObject(File(File(root(ctx), clientUploadId), "meta.json")
                .readText(Charsets.UTF_8)).optString("album_id")
        }.getOrDefault("")

    // מעקב העלאת ZIP: מזהים שכבר עלו לשרת, כדי שהמשך אחרי
    // סגירת אפליקציה יעלה רק את החסר. שורה לכל תמונה:
    // albumId|clientUploadId. נכתב ב-Worker אחרי הצלחה.
    private val zipTrackLock = Any()

    private fun zipUploadedFile(ctx: Context, fingerprint: String) =
        File(File(ctx.filesDir, "zip-mapping/uploaded").apply { mkdirs() },
            "$fingerprint.txt")

    fun zipUploadedIds(ctx: Context, fingerprint: String): Set<String> {
        val f = zipUploadedFile(ctx, fingerprint)
        if (!f.isFile) return emptySet()
        return runCatching {
            f.readLines(Charsets.UTF_8).filter { it.isNotBlank() }.toSet()
        }.getOrDefault(emptySet())
    }

    fun markZipUploaded(
        ctx: Context, fingerprint: String, albumId: String,
        clientUploadId: String
    ) {
        synchronized(zipTrackLock) {
            runCatching {
                zipUploadedFile(ctx, fingerprint)
                    .appendText("$albumId|$clientUploadId\n", Charsets.UTF_8)
            }
        }
    }

    fun clearZipUploaded(ctx: Context, fingerprint: String) {
        synchronized(zipTrackLock) {
            runCatching { zipUploadedFile(ctx, fingerprint).delete() }
        }
    }

    // ביטול העלאת ZIP: סימון קבוע שה-Worker בודק לפני ואחרי כל
    // העלאה, כדי שתמונה שהייתה באמצע העלאה בזמן הביטול לא תחיה
    // מחדש אחרי שנמחקה מהשרת. נמחק כשההעלאה מתחילה מחדש
    // (שחזור מיפוי + העלה) או כשהרשומה נמחקת מההיסטוריה.
    private fun zipUndoneFile(ctx: Context, fingerprint: String) =
        File(File(ctx.filesDir, "zip-mapping/undone").apply { mkdirs() },
            fingerprint)

    fun markZipUndone(ctx: Context, fingerprint: String) {
        synchronized(zipTrackLock) {
            runCatching {
                zipUndoneFile(ctx, fingerprint)
                    .writeText(System.currentTimeMillis().toString())
            }
        }
    }

    fun isZipUndone(ctx: Context, fingerprint: String): Boolean =
        zipUndoneFile(ctx, fingerprint).exists()

    fun clearZipUndone(ctx: Context, fingerprint: String) {
        synchronized(zipTrackLock) {
            runCatching { zipUndoneFile(ctx, fingerprint).delete() }
        }
    }

    /** מסיר מהתור את כל מה שעוד לא עלה מהזיפ הזה. מחזיר כמה. */
    fun removeQueuedForZip(ctx: Context, fingerprint: String): Int {
        var removed = 0
        root(ctx).listFiles()?.forEach { dir ->
            if (!dir.isDirectory) return@forEach
            val fp = runCatching {
                JSONObject(File(dir, "meta.json").readText(Charsets.UTF_8))
                    .optString("zip_fingerprint")
            }.getOrDefault("")
            if (fp == fingerprint) {
                dir.deleteRecursively()
                removed++
            }
        }
        return removed
    }

    /** כמה תמונות מהזיפ הזה עדיין מחכות בתור. */
    fun queuedForZip(ctx: Context, fingerprint: String): Int =
        root(ctx).listFiles()?.count { dir ->
            dir.isDirectory && runCatching {
                JSONObject(File(dir, "meta.json").readText(Charsets.UTF_8))
                    .optString("zip_fingerprint") == fingerprint
            }.getOrDefault(false)
        } ?: 0

    suspend fun enqueueEncrypted(
        ctx: Context, album: EncAlbum, albumKey: ByteArray,
        name: String, mime: String, original: ByteArray,
        thumbs: Map<String, ByteArray>, width: Int, height: Int,
        takenAt: Long = 0,
        // מזהה קבוע (העלאת ZIP): ניסיון חוזר לא יוצר כפילות,
        // לא בתור ולא בשרת (client_upload_id אידמפוטנטי).
        clientUploadId: String? = null,
        zipFingerprint: String = "",
        // גיבוי אוטומטי: מפתחות רישום כפילויות שייסמנו רק אחרי
        // שההעלאה באמת הגיעה לשרת (ב-UploadWorker).
        backupDoneKeys: List<String> = emptyList()
    ): String {
        val uuid = clientUploadId ?: UUID.randomUUID().toString()
        if (clientUploadId != null && isQueued(ctx, uuid)) {
            // כבר בתור לאותו אלבום — לא מצפינים שוב. מיפוי שונה
            // לאלבום אחר מחליף את רשומת התור.
            val queuedAlbum = runCatching {
                JSONObject(File(File(root(ctx), uuid), "meta.json")
                    .readText(Charsets.UTF_8)).optString("album_id")
            }.getOrDefault("")
            if (queuedAlbum == album.id) return uuid
            File(root(ctx), uuid).deleteRecursively()
        }
        val dir = File(root(ctx), uuid).apply { mkdirs() }
        val fileKey = EncryptedCrypto.randomKey()
        try {
            val encOriginal = withContext(Dispatchers.Default) {
                EncryptedCrypto.encrypt(fileKey, original)
            }
            val meta = JSONObject()
                .put("name", name).put("mime", mime)
                .put("size", original.size)
                .put("width", width).put("height", height)
                .put("uploaded_at", System.currentTimeMillis())
                .put("taken_at", takenAt)
                .put("source_file_id", "")
            val encMeta = EncryptedCrypto.encrypt(
                fileKey, meta.toString().toByteArray(Charsets.UTF_8))
            val wrapped = EncryptedCrypto.encrypt(albumKey, fileKey)
            withContext(Dispatchers.IO) {
                File(dir, "original.enc").writeBytes(encOriginal)
                for ((kind, plain) in thumbs) {
                    val enc = EncryptedCrypto.encrypt(fileKey, plain)
                    File(dir, "$kind.enc").writeBytes(enc)
                }
                val queueMeta = JSONObject()
                    .put("v", 1)
                    .put("client_upload_id", uuid)
                    .put("album_id", album.id)
                    .put("zip_fingerprint", zipFingerprint)
                    .put("backup_done_keys", JSONArray(backupDoneKeys))
                    .put("size_encrypted", encOriginal.size)
                    .put("sha256", EncryptedCrypto.sha256Hex(encOriginal))
                    .put("wrapped_file_key",
                        Base64.encodeToString(wrapped, Base64.NO_WRAP))
                    .put("encrypted_meta",
                        Base64.encodeToString(encMeta, Base64.NO_WRAP))
                    .put("blobs", JSONArray(
                        listOf("original") + thumbs.keys.toList()))
                val tmp = File(dir, "meta.json.tmp")
                tmp.writeText(queueMeta.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(File(dir, "meta.json"))) {
                    File(dir, "meta.json")
                        .writeText(queueMeta.toString(), Charsets.UTF_8)
                    tmp.delete()
                }
            }
            return uuid
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        } finally {
            fileKey.fill(0)
        }
    }

    fun enqueueWork(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        // APPEND_OR_REPLACE: אם worker כבר רץ, נוסף אחד אחריו שיסרוק
        // שוב את התור; אם הקודם נכשל, החדש מחליף אותו.
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, req)
    }
}

class UploadWorker(ctx: Context, params: WorkerParameters) :
    CoroutineWorker(ctx, params) {

    private fun notification(ctx: Context, done: Int, total: Int) =
        NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("מעלה תמונות לגלריה")
            .setContentText(
                if (total > 0) "$done מתוך $total הועלו" else "מעלה…")
            .setProgress(total.coerceAtLeast(0), done, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun foregroundInfo(ctx: Context, done: Int, total: Int): ForegroundInfo {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 &&
            nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL, "העלאת תמונות",
                    NotificationManager.IMPORTANCE_LOW))
        }
        val notif = notification(ctx, done, total)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(
                NOTIF_ID, notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIF_ID, notif)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(applicationContext, 0, 0)

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        // כמו בגיבוי: אם צומת ה-Tailscale באפליקציה דלוק, מחכים לו.
        GalleryTsnet.ensureConnected(ctx)

        val dirs = UploadQueue.root(ctx).listFiles()
            ?.filter { it.isDirectory && File(it, "meta.json").exists() }
            ?.sortedBy { it.lastModified() }
            ?: emptyList()
        if (dirs.isEmpty()) return Result.success()

        // foreground dataSync להתקדמות; אם המערכת לא מרשה מהרקע,
        // ממשיכים בלעדיו — ההעלאה עצמה לא תלויה בהתראה.
        runCatching { setForeground(foregroundInfo(ctx, 0, dirs.size)) }
        val nm = ctx.getSystemService(NotificationManager::class.java)

        val done = AtomicInteger(0)
        val failures = AtomicInteger(0)
        val deferredBackup = AtomicInteger(0)
        coroutineScope {
            // 2 parallel, not 3: on a weak relay link three large
            // originals at once truncate each other (422/timeout)
            // and every retry re-sends megabytes.
            val semaphore = Semaphore(2)
            dirs.map { dir ->
                async {
                    semaphore.withPermit {
                        try {
                            if (isBackupItem(dir) &&
                                !Backup.canUploadNow(ctx)) {
                                // גיבוי מחכה ל-WiFi/טעינה; לא מוחקים
                                // מהתור, הריצה הבאה תנסה שוב.
                                deferredBackup.incrementAndGet()
                            } else {
                                uploadOne(ctx, dir)
                                dir.deleteRecursively()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Log.e("UploadWorker", "upload failed", e)
                            if (isBackupItem(dir)) {
                                Backup.recordError(ctx,
                                    "העלאת גיבוי נכשלה: " +
                                        (e.message ?: "שגיאת רשת"))
                            }
                            failures.incrementAndGet()
                        } finally {
                            val d = done.incrementAndGet()
                            runCatching {
                                nm.notify(NOTIF_ID,
                                    notification(ctx, d, dirs.size))
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        runCatching { nm.cancel(NOTIF_ID) }
        return if ((failures.get() > 0 || deferredBackup.get() > 0) &&
            runAttemptCount < 10) {
            Result.retry()
        } else {
            // אחרי 10 ניסיונות משאירים את התיקיות; ההעלאה הבאה
            // תפעיל worker חדש שינסה שוב. שום דבר לא נמחק בשקט.
            Result.success()
        }
    }

    private fun isBackupItem(dir: File): Boolean = runCatching {
        val arr = JSONObject(File(dir, "meta.json")
            .readText(Charsets.UTF_8)).optJSONArray("backup_done_keys")
        arr != null && arr.length() > 0
    }.getOrDefault(false)

    private suspend fun uploadOne(ctx: Context, dir: File) {
        val meta = withContext(Dispatchers.IO) {
            JSONObject(File(dir, "meta.json").readText(Charsets.UTF_8))
        }
        val blobsArr = meta.optJSONArray("blobs") ?: JSONArray()
        val blobs = (0 until blobsArr.length()).map { i ->
            val kind = blobsArr.getString(i)
            val bytes = withContext(Dispatchers.IO) {
                File(dir, "$kind.enc").readBytes()
            }
            kind to bytes
        }
        // ביטול העלאת ZIP בזמן שהפריט חיכה בתור: לא מעלים בכלל.
        val zipFp = meta.optString("zip_fingerprint")
        if (zipFp.isNotBlank() && UploadQueue.isZipUndone(ctx, zipFp)) {
            return
        }
        val fileId = EncryptedApi.uploadCiphertext(
            ctx = ctx,
            albumId = meta.getString("album_id"),
            clientUploadId = meta.getString("client_upload_id"),
            sizeEncrypted = meta.getInt("size_encrypted"),
            sha256 = meta.getString("sha256"),
            wrappedFileKeyB64 = meta.getString("wrapped_file_key"),
            encryptedMetaB64 = meta.getString("encrypted_meta"),
            blobs = blobs
        )
        val backupKeys = meta.optJSONArray("backup_done_keys")
        if (backupKeys != null && backupKeys.length() > 0) {
            // גיבוי אוטומטי הגיע לשרת: רק עכשיו מסמנים כמגובה.
            Backup.markDone(ctx, (0 until backupKeys.length())
                .map { backupKeys.getString(it) })
            Backup.noteUploaded(ctx)
        }
        if (zipFp.isNotBlank()) {
            if (UploadQueue.isZipUndone(ctx, zipFp)) {
                // הביטול קרה באמצע ההעלאה הזו: מוחקים מהשרת את
                // מה שזה עתה עלה, במקום להשאיר אותו מאחור.
                runCatching { EncryptedApi.deletePermanent(ctx, fileId) }
            } else {
                // העלאת ZIP: מסמנים שעלתה, כדי שהמשך יעלה רק את החסר.
                UploadQueue.markZipUploaded(
                    ctx, zipFp, meta.getString("album_id"),
                    meta.getString("client_upload_id"))
            }
        }
    }

    companion object {
        private const val CHANNEL = "gallery-upload"
        private const val NOTIF_ID = 4711
    }
}
