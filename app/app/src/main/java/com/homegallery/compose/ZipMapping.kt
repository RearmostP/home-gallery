package com.rearmostp.homegallery.compose

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * העלאת קבצים מרובים מקובץ ZIP — מיפוי, ניהול והיסטוריה
 * (1.11.0 מיפוי; 1.12.0 חלון ניהול עם היסטוריה ושחזור).
 *
 * אינטגרציה של אפליקציית המיפוי הנפרדת (0.2.0-grok) לתוך
 * הגלריה: בהגדרות ← גיבוי ושחזור ← "העלאת קבצים מרובים (ZIP)"
 * נפתח חלון עם התקדמויות קיימות להמשך או טעינת זיפ חדש.
 * המיפוי מזהה אלבומים קיימים אמיתיים (שמות מפוענחים אחרי
 * פתיחה בסיסמה; המסך נגיש רק כשהגלריה פתוחה). האלבום הפרטי
 * אינו יעד מיפוי — הוא נשאר רק בתפריט, עם סיסמה משלו.
 *
 * סריקה מקומית, ממוזערות אמיתיות מהקובץ, החלטות מיפוי
 * ושמירת התקדמות אוטומטית ב-filesDir/zip-mapping/progress/
 * <sha256>.json (כתיבה אטומית). טביעת האצבע היא SHA-256 של
 * כל בייטי הזיפ, מחושבת תוך כדי סריקה בזרם. בטעינה הבאה של
 * אותו קובץ מופיע באנר גלוי להמשך מאיפה שעצר, ועד לבחירה
 * לא נדרס כלום.
 *
 * שלב ההעלאה (1.13.0): שלושה מצבים נפרדים לאותה רשומה —
 * מיפוי פתוח (in_progress), מופה וממתין להעלאה (mapped;
 * רשומות completed מ-1.12.0 נקראות ככה), והועלה (uploaded),
 * עם uploading באמצע ו-partial כשחלק נכשל. ההעלאה רוכבת על
 * תור הרקע של 1.10.0: הצפנה בטלפון, ciphertext בלבד בתור,
 * client_upload_id קבוע לכל תמונה מהזיפ (טביעה+נתיב+מופע),
 * כך שניסיון חוזר והמשך אחרי סגירת אפליקציה מעלים רק את
 * החסר בלי כפילויות. אלבום חדש נוצר רק ברגע ההעלאה, ותיקייה
 * שסומנה דלג לא עולה ונספרת כמדולגת.
 *
 * חלון הניהול (1.12.0): טעינה חדשה, התקדמות קיימת להמשך,
 * והיסטוריית פעולות של מיפויים שהסתיימו. סיום מהסיכום מעביר
 * את השמירה להיסטוריה (status=completed) במקום למחוק אותה;
 * מההיסטוריה אפשר לשחזר את המיפוי להמשך עריכה (חוזר
 * ל-in_progress) או למחוק ידנית עם אישור. כפתור הסבר בכותרת
 * פותח חלון הסבר שימוש. שמות תיקיות/אלבומים בשמירה הם
 * מקומיים בטלפון בלבד, כמו קודם.
 *
 * ביטול העלאה (1.14.0): מההיסטוריה אפשר לבטל העלאה שהסתיימה
 * או באמצע — התמונות שעלו מאותו זיפ נמחקות לתמיד מהשרת
 * (זיהוי לפי client_upload_id, גם אם הועברו לאלבום אחר או
 * לסל, וגם עותקי מועדפים שלהן), מה שעוד בתור מוסר, ואלבומים
 * שנוצרו בהעלאה נמחקים אם התרוקנו. אישור ברור לפני, עם
 * ספירות ושמות האלבומים. הרשומה נשארת בהיסטוריה כ"בוטלה",
 * ושחזור מיפוי + העלאה מחדש עדיין אפשריים.
 */

private data class ZipFolder(
    val path: String,
    val name: String,
    val count: Int,
    val size: Long,
    val thumbs: List<File>
)

private data class ZipScan(
    val fileName: String,
    val fileSize: Long,
    val uri: String,
    val fingerprint: String,
    val images: Int,
    val folders: List<ZipFolder>
)

/** type: unmapped | existing | new | skip */
private data class ZipDecision(
    val type: String = "unmapped",
    val albumId: String = "",
    val albumName: String = ""
)

/** תיקייה כפי שנשמרה בהיסטוריה, לתצוגת פירוט בלי הקובץ. */
private data class ZipSavedFolder(
    val path: String,
    val count: Int,
    val size: Long
)

private data class ZipProgressInfo(
    val fingerprint: String,
    val fileName: String,
    val uri: String,
    val updatedAt: Long,
    val totalFolders: Int,
    val totalImages: Int,
    val mappedFolders: Int,
    val decisions: Map<String, ZipDecision>,
    /**
     * in_progress (מיפוי פתוח) | mapped (מופה, ממתין להעלאה) |
     * uploading | uploaded | partial (הועלה חלקית) |
     * undone (ההעלאה בוטלה והתמונות נמחקו).
     * completed מ-1.12.0 נקרא כ-mapped.
     */
    val status: String = "in_progress",
    /** מתי המיפוי הסתיים (mappedAt; שם JSON ישן completedAt). */
    val completedAt: Long = 0,
    val folders: List<ZipSavedFolder> = emptyList(),
    /** תמונות להעלאה (בלי מדולגות), 0 לפני מיפוי מלא. */
    val uploadTotal: Int = 0,
    val uploadSkipped: Int = 0,
    /** כמה כבר הוצפנו לתור/עלו בהכנת ההעלאה. */
    val preparedCount: Int = 0,
    val prepFailed: Int = 0,
    val uploadedAt: Long = 0,
    /** אלבומים שנוצרו ברגע ההעלאה (לביטול); ריק ברשומות ישנות. */
    val createdAlbumIds: List<String> = emptyList(),
    /** מתי ההעלאה בוטלה (status=undone), וכמה תמונות נמחקו. */
    val undoneAt: Long = 0,
    val deletedCount: Int = 0,
    /** חולף, לא נשמר: כמה מהזיפ עדיין בתור ההעלאה. */
    val remainingQueued: Int = 0,
    /** חולף, לא נשמר: כמה כבר עלו לשרת לפי מעקב התור. */
    val uploadedCount: Int = 0
) {
    /** המיפוי הסתיים (ממתין/מעלה/הועלה/חלקית/בוטלה) — לא פתוח. */
    val isCompleted get() = status != "in_progress"
}

/** מה ביטול העלאה ימחק, כפי שנסרק מהשרת לפני האישור. */
private data class ZipUndoPlan(
    val info: ZipProgressInfo,
    val clientIds: Set<String>,
    /** מזהי קבצים בשרת שעלו מהזיפ (כולל סל והועברו לאלבום אחר). */
    val serverFileIds: List<String>,
    /** עותקי מועדפים של אותן תמונות. */
    val favoriteCopyIds: List<String>,
    val queuedCount: Int,
    /** אלבומים שמוצע למחוק: נוצרו בהעלאה, או ישנים שכל תוכנם מהזיפ. */
    val candidateAlbums: List<EncAlbum>,
    val legacyCandidateIds: Set<String>
)

private object ZipMappingStore {
    private fun dir(ctx: Context) =
        File(ctx.filesDir, "zip-mapping/progress").apply { mkdirs() }

    private val fpRe = Regex("^[0-9a-f]{64}$")

    fun save(
        ctx: Context, scan: ZipScan, decisions: Map<String, ZipDecision>,
        status: String = "in_progress", completedAt: Long = 0,
        uploadTotal: Int = 0, uploadSkipped: Int = 0,
        preparedCount: Int = 0, prepFailed: Int = 0,
        uploadedAt: Long = 0,
        createdAlbumIds: List<String> = emptyList()
    ) {
        // שמירה אוטומטית בזמן עריכה/שחזור לא מוחקת מעקב אחרי
        // אלבומים שנוצרו בהעלאה קודמת של אותו זיפ.
        val created = createdAlbumIds.ifEmpty {
            load(ctx, scan.fingerprint)?.createdAlbumIds ?: emptyList()
        }
        saveRecord(ctx, ZipProgressInfo(
            fingerprint = scan.fingerprint,
            fileName = scan.fileName,
            uri = scan.uri,
            updatedAt = System.currentTimeMillis(),
            totalFolders = scan.folders.size,
            totalImages = scan.images,
            mappedFolders = decisions.values.count { it.type != "unmapped" },
            decisions = decisions,
            status = status,
            completedAt = completedAt,
            folders = scan.folders.map {
                ZipSavedFolder(it.path, it.count, it.size)
            },
            uploadTotal = uploadTotal,
            uploadSkipped = uploadSkipped,
            preparedCount = preparedCount,
            prepFailed = prepFailed,
            uploadedAt = uploadedAt,
            createdAlbumIds = created
        ))
    }

    fun saveRecord(ctx: Context, info: ZipProgressInfo) {
        if (!fpRe.matches(info.fingerprint)) return
        val dec = JSONObject()
        for ((path, d) in info.decisions) {
            if (d.type == "unmapped") continue
            dec.put(path, JSONObject()
                .put("type", d.type)
                .put("albumId", d.albumId)
                .put("albumName", d.albumName))
        }
        val foldersJson = org.json.JSONArray()
        for (f in info.folders) {
            foldersJson.put(JSONObject()
                .put("path", f.path)
                .put("count", f.count)
                .put("size", f.size))
        }
        val now = System.currentTimeMillis()
        val json = JSONObject()
            .put("version", 3)
            .put("fingerprint", info.fingerprint)
            .put("fileName", info.fileName)
            .put("uri", info.uri)
            .put("updatedAt", now)
            .put("status", info.status)
            .put("completedAt",
                if (info.status != "in_progress" && info.completedAt == 0L) now
                else info.completedAt)
            .put("totalFolders", info.totalFolders)
            .put("totalImages", info.totalImages)
            .put("folders", foldersJson)
            .put("decisions", dec)
            .put("uploadTotal", info.uploadTotal)
            .put("uploadSkipped", info.uploadSkipped)
            .put("preparedCount", info.preparedCount)
            .put("prepFailed", info.prepFailed)
            .put("uploadedAt", info.uploadedAt)
            .put("createdAlbumIds",
                org.json.JSONArray(info.createdAlbumIds))
            .put("undoneAt", info.undoneAt)
            .put("deletedCount", info.deletedCount)
            .toString()
        val dst = File(dir(ctx), "${info.fingerprint}.json")
        val tmp = File(dir(ctx), "${info.fingerprint}.json.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(dst)) {
            dst.writeText(json, Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun load(ctx: Context, fingerprint: String): ZipProgressInfo? {
        if (!fpRe.matches(fingerprint)) return null
        val f = File(dir(ctx), "$fingerprint.json")
        if (!f.isFile) return null
        return parse(f)
    }

    fun list(ctx: Context): List<ZipProgressInfo> =
        (dir(ctx).listFiles() ?: emptyArray())
            .filter { it.name.endsWith(".json") }
            .mapNotNull { parse(it) }
            .map { info ->
                if (info.status == "in_progress") info else {
                    val remaining =
                        UploadQueue.queuedForZip(ctx, info.fingerprint)
                    val uploaded =
                        UploadQueue.zipUploadedIds(ctx, info.fingerprint).size
                    var out = info.copy(
                        remainingQueued = remaining,
                        uploadedCount = uploaded)
                    // התור התרוקן וכל התמונות הוכנו ועלו: סוגרים
                    // כהועלה, עם תאריך. חלקי נשאר חלקי להמשך.
                    if (info.status == "uploading" && remaining == 0 &&
                        info.uploadTotal > 0 &&
                        info.preparedCount >= info.uploadTotal &&
                        info.prepFailed == 0) {
                        out = out.copy(
                            status = "uploaded",
                            uploadedAt = if (info.uploadedAt > 0)
                                info.uploadedAt
                            else System.currentTimeMillis())
                        runCatching { saveRecord(ctx, out) }
                    }
                    out
                }
            }
            .sortedByDescending { it.updatedAt }

    fun delete(ctx: Context, fingerprint: String) {
        if (!fpRe.matches(fingerprint)) return
        File(dir(ctx), "$fingerprint.json").delete()
        UploadQueue.clearZipUploaded(ctx, fingerprint)
        UploadQueue.clearZipUndone(ctx, fingerprint)
    }

    private fun parse(f: File): ZipProgressInfo? = try {
        if (f.length() > 2 * 1024 * 1024) null else {
            val o = JSONObject(f.readText(Charsets.UTF_8))
            val decObj = o.optJSONObject("decisions") ?: JSONObject()
            val decisions = mutableMapOf<String, ZipDecision>()
            val keys = decObj.keys()
            while (keys.hasNext()) {
                val path = keys.next()
                val d = decObj.optJSONObject(path) ?: continue
                val type = d.optString("type")
                if (type in setOf("existing", "new", "skip")) {
                    decisions[path] = ZipDecision(
                        type,
                        d.optString("albumId"),
                        d.optString("albumName"))
                }
            }
            val foldersArr = o.optJSONArray("folders")
            val savedFolders = mutableListOf<ZipSavedFolder>()
            if (foldersArr != null) {
                for (i in 0 until foldersArr.length()) {
                    val fo = foldersArr.optJSONObject(i) ?: continue
                    val path = fo.optString("path")
                    if (path.isNotBlank()) {
                        savedFolders.add(ZipSavedFolder(
                            path, fo.optInt("count"), fo.optLong("size")))
                    }
                }
            }
            ZipProgressInfo(
                fingerprint = o.optString("fingerprint"),
                fileName = o.optString("fileName", "קובץ זיפ"),
                uri = o.optString("uri"),
                updatedAt = o.optLong("updatedAt"),
                totalFolders = o.optInt("totalFolders"),
                totalImages = o.optInt("totalImages"),
                mappedFolders = decisions.size,
                decisions = decisions,
                // שמירות מ-1.11.0 בלי status הן התקדמות פתוחה;
                // completed מ-1.12.0 הוא מופה וממתין להעלאה.
                status = when (o.optString("status", "in_progress")) {
                    "completed", "mapped" -> "mapped"
                    "uploading", "uploaded", "partial", "undone" ->
                        o.optString("status")
                    else -> "in_progress"
                },
                completedAt = o.optLong("completedAt"),
                folders = savedFolders,
                uploadTotal = o.optInt("uploadTotal"),
                uploadSkipped = o.optInt("uploadSkipped"),
                preparedCount = o.optInt("preparedCount"),
                prepFailed = o.optInt("prepFailed"),
                uploadedAt = o.optLong("uploadedAt"),
                createdAlbumIds = o.optJSONArray("createdAlbumIds")
                    ?.let { arr ->
                        (0 until arr.length())
                            .map { arr.optString(it) }
                            .filter { it.isNotBlank() }
                    } ?: emptyList(),
                undoneAt = o.optLong("undoneAt"),
                deletedCount = o.optInt("deletedCount")
            ).takeIf { fpRe.matches(it.fingerprint) }
        }
    } catch (_: Exception) {
        null
    }
}

private class ZipCountingInputStream(input: InputStream) :
    FilterInputStream(input) {
    @Volatile var bytes = 0L
    override fun read(): Int {
        val r = super.read()
        if (r != -1) bytes++
        return r
    }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val r = super.read(b, off, len)
        if (r > 0) bytes += r
        return r
    }
}

private class ZipFolderAcc(val path: String, val name: String, val index: Int) {
    var count = 0
    var size = 0L
    var thumbAttempts = 0
    val thumbs = mutableListOf<File>()
}

/**
 * סריקת זיפ בזרם: קיבוץ לפי תיקייה, ממוזערות אמיתיות (עד 12
 * לתיקייה, ב-cache פרטי), טביעת SHA-256 של כל הקובץ.
 * לא מעלה שום דבר לשום מקום.
 */
private fun scanZipFile(
    ctx: Context,
    uri: Uri,
    onProgress: (images: Int, folders: Int, bytesRead: Long, fileSize: Long) -> Unit
): ZipScan {
    var fileName = "קובץ זיפ"
    var fileSize = 0L
    runCatching {
        ctx.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null, null, null
        )?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0 && !c.isNull(ni)) fileName = c.getString(ni) ?: fileName
                if (si >= 0 && !c.isNull(si)) fileSize = c.getLong(si)
            }
        }
    }

    val session = System.currentTimeMillis().toString(16)
    val thumbsRoot = File(ctx.cacheDir, "zip-mapping-thumbs")
    val thumbsDir = File(thumbsRoot, session).apply { mkdirs() }
    thumbsRoot.listFiles()?.forEach { old ->
        if (old.name != session) old.deleteRecursively()
    }

    val digest = MessageDigest.getInstance("SHA-256")
    val raw = ctx.contentResolver.openInputStream(uri)
        ?: throw IllegalStateException("אין גישה לקובץ")
    val counting = ZipCountingInputStream(raw)
    val digestIn = DigestInputStream(BufferedInputStream(counting, 64 * 1024), digest)
    val imageExts = setOf(
        "jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "avif")
    val folders = LinkedHashMap<String, ZipFolderAcc>()
    var entries = 0
    var images = 0
    var lastReport = 0L
    val buf = ByteArray(64 * 1024)

    fun drain(input: InputStream): Long {
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n == -1) break
            total += n
        }
        return total
    }

    ZipInputStream(digestIn).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            entries++
            if (entries > 200_000) {
                throw IllegalStateException("יותר מדי קבצים בזיפ")
            }
            val clean = entry.name.replace('\\', '/').trimStart('/')
                .removePrefix("./")
            val leaf = clean.substringAfterLast('/')
            val isImage = !entry.isDirectory &&
                !clean.startsWith("__MACOSX/") &&
                leaf != ".DS_Store" && !leaf.startsWith(".") &&
                leaf.substringAfterLast('.', "").lowercase() in imageExts
            if (!isImage) {
                drain(zip)
                zip.closeEntry()
                continue
            }
            val folderPath = clean.substringBeforeLast('/', "")
                .ifEmpty { "(שורש)" }
            val folderName = if (folderPath == "(שורש)") folderPath
                else folderPath.substringAfterLast('/')
            val folder = folders.getOrPut(folderPath) {
                ZipFolderAcc(folderPath, folderName, folders.size)
            }
            folder.count++
            images++

            val wantThumb = folder.thumbs.size < 12 && folder.thumbAttempts < 24
            if (wantThumb) {
                folder.thumbAttempts++
                // קריאה עד תקרה לזיכרון; מעבר לתקרה רק מרוקנים.
                val out = ByteArrayOutputStream()
                var total = 0L
                var overCap = false
                while (true) {
                    val n = zip.read(buf)
                    if (n == -1) break
                    total += n
                    if (total > 30L * 1024 * 1024) {
                        overCap = true
                        total += drain(zip)
                        break
                    }
                    out.write(buf, 0, n)
                }
                folder.size += total
                if (!overCap) {
                    val thumbFile = File(
                        thumbsDir, "${folder.index}_${folder.thumbs.size}.jpg")
                    if (makeZipThumb(out.toByteArray(), thumbFile)) {
                        folder.thumbs.add(thumbFile)
                    }
                }
            } else {
                val drained = drain(zip)
                folder.size += if (entry.size > 0) entry.size else drained
            }
            zip.closeEntry()

            val now = System.currentTimeMillis()
            if (now - lastReport > 400) {
                lastReport = now
                onProgress(images, folders.size, counting.bytes, fileSize)
            }
        }
        // שארית הקובץ (central directory) דרך ה-digest.
        while (digestIn.read(buf) != -1) { /* drain */ }
    }

    if (images == 0) throw IllegalStateException("לא נמצאו תמונות בזיפ הזה")
    val fingerprint = digest.digest().joinToString("") { "%02x".format(it) }
    return ZipScan(
        fileName = fileName,
        fileSize = fileSize,
        uri = uri.toString(),
        fingerprint = fingerprint,
        images = images,
        folders = folders.values.sortedBy { it.path }.map {
            ZipFolder(it.path, it.name, it.count, it.size, it.thumbs.toList())
        }
    )
}

/** ממוזערת אמיתית: פענוח מדוגם + סיבוב EXIF + הקטנה ל-360px. */
private fun makeZipThumb(bytes: ByteArray, dst: File): Boolean {
    if (bytes.isEmpty()) return false
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 360) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: return false
        val rotation = try {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            when (exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }
        if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(
                bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (rotated != bmp) bmp.recycle()
            bmp = rotated
        }
        val maxDim = maxOf(bmp.width, bmp.height)
        if (maxDim > 360) {
            val scale = 360f / maxDim
            val scaled = Bitmap.createScaledBitmap(
                bmp,
                (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1),
                true
            )
            if (scaled != bmp) bmp.recycle()
            bmp = scaled
        }
        FileOutputStream(dst).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 75, out)
        }
        bmp.recycle()
        dst.length() > 0
    } catch (_: Exception) {
        false
    }
}

private fun formatZipBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 ->
        String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
    bytes >= 1024L * 1024 ->
        String.format(Locale.US, "%.0f MB", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

@Composable
private fun ZipThumb(file: File?, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(null, file?.absolutePath) {
        value = if (file == null) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }
                .getOrNull()
        }
    }
    Box(modifier.background(Coss.Muted), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Outlined.Image, null, tint = Coss.Dim,
                modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ZipChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(if (selected) Coss.Accent else Coss.Muted)
            .border(1.dp, Coss.Border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(text, color = if (selected) Color.White else Coss.Txt,
            fontSize = 14.sp)
    }
}

private fun decisionLabel(d: ZipDecision): String = when (d.type) {
    "existing" -> "אלבום קיים: ${d.albumName}"
    "new" -> "אלבום חדש: ${d.albumName}"
    "skip" -> "מדולגת"
    else -> "לא מופה"
}

/**
 * חלון העלאת קבצים מרובים (ZIP): התקדמות קיימת להמשך או
 * טעינת חדש, מיפוי תיקיות לאלבומים קיימים/חדשים/דלג,
 * והעלאה ברקע מהסיכום או מההיסטוריה.
 */
@Composable
internal fun ZipMappingScreen(
    albums: List<EncAlbum>,
    // יצירת אלבום חדש רק ברגע ההעלאה (מהמסך הראשי, שמעדכן
    // גם את רשימת האלבומים וגם את מפתח האלבום בזיכרון).
    ensureAlbum: suspend (String) -> EncAlbum,
    // אחרי ביטול העלאה שמחק אלבומים: רענון רשימת האלבומים בחוץ.
    onAlbumsChanged: () -> Unit = {},
    onBack: () -> Unit,
    showToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // יעדי מיפוי: גלריה כללית + אלבומים רגילים שאפשר להעלות
    // אליהם. פרטי לא כאן (רק בתפריט), מועדפים לא יעד ייבוא.
    val targets = remember(albums) {
        albums.filter {
            (it.kind == "main" || it.kind == "regular") && it.canUpload
        }.sortedWith(compareBy({ it.kind != "main" }, { it.displayName }))
    }

    var progressList by remember {
        mutableStateOf<List<ZipProgressInfo>>(emptyList())
    }
    var listTick by remember { mutableStateOf(0) }
    LaunchedEffect(listTick) {
        progressList = withContext(Dispatchers.IO) {
            ZipMappingStore.list(context)
        }
    }
    // בזמן העלאה ברקע הספירה על הרשומה מתעדכנת לבד.
    LaunchedEffect(progressList) {
        if (progressList.any { it.status == "uploading" }) {
            delay(3000)
            listTick++
        }
    }

    var scanning by remember { mutableStateOf(false) }
    var scanText by remember { mutableStateOf("") }
    var scan by remember { mutableStateOf<ZipScan?>(null) }
    var decisions by remember {
        mutableStateOf<Map<String, ZipDecision>>(emptyMap())
    }
    // שמירה קודמת שמחכה להחלטת המשך/התחל מחדש; עד אז לא שומרים.
    var pendingSaved by remember { mutableStateOf<ZipProgressInfo?>(null) }
    var summaryOpen by remember { mutableStateOf(false) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var sheetFolder by remember { mutableStateOf<ZipFolder?>(null) }
    var bulkSheet by remember { mutableStateOf(false) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    // חלון ניהול (1.12.0): הסבר, אישור מחיקה, פירוט היסטוריה.
    var helpOpen by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ZipProgressInfo?>(null) }
    var expandedHistory by remember { mutableStateOf<String?>(null) }
    // שחזור מההיסטוריה: מוחל מיד בלי באנר, וחוזר להתקדמות.
    var restoreFingerprint by remember { mutableStateOf<String?>(null) }
    var completing by remember { mutableStateOf(false) }
    // הכנת העלאה (הצפנה לתור) של רשומה אחת בכל פעם.
    var uploadingFp by remember { mutableStateOf<String?>(null) }
    var uploadText by remember { mutableStateOf("") }
    // ביטול העלאה: תוכנית שנסרקה ומחכה לאישור, ובחירת אלבומים.
    var undoPlan by remember { mutableStateOf<ZipUndoPlan?>(null) }
    var undoBusyFp by remember { mutableStateOf<String?>(null) }
    var undoAlbumChoice by remember {
        mutableStateOf<Set<String>>(emptySet())
    }

    fun suggestion(folder: ZipFolder): ZipDecision {
        if (folder.path == "(שורש)") {
            targets.firstOrNull { it.kind == "main" }?.let {
                return ZipDecision("existing", it.id, it.displayName)
            }
        }
        targets.firstOrNull {
            it.displayName.equals(folder.name, ignoreCase = true)
        }?.let { return ZipDecision("existing", it.id, it.displayName) }
        return ZipDecision("new", "", folder.name)
    }

    fun applySaved(saved: ZipProgressInfo, s: ZipScan) {
        val merged = s.folders.associate { folder ->
            val d = saved.decisions[folder.path]
            folder.path to when {
                d == null -> ZipDecision()
                d.type == "existing" &&
                    targets.none { it.id == d.albumId } -> {
                    // האלבום נמחק מאז: מנסים לפי שם, אחרת לא מופה.
                    targets.firstOrNull {
                        it.displayName.equals(d.albumName, true)
                    }?.let { ZipDecision("existing", it.id, it.displayName) }
                        ?: ZipDecision()
                }
                else -> d
            }
        }
        decisions = merged
    }

    /**
     * שלב ההעלאה: אלבום חדש נוצר רק עכשיו, כל תמונה מוצפנת
     * לתור הרקע הקיים עם client_upload_id קבוע (טביעת זיפ +
     * נתיב + מופע), ותיקיית דלג לא עולה. המשך אחרי סגירה:
     * מה שכבר בתור או כבר עלה (מעקב UploadQueue) מדולג, ורק
     * החסר מוכן מחדש — בלי כפילויות בשרת.
     */
    fun startUpload(info: ZipProgressInfo) {
        if (uploadingFp != null) return
        uploadingFp = info.fingerprint
        uploadText = "מכין העלאה…"
        scope.launch {
            var rec: ZipProgressInfo? = null
            try {
                // העלאה מחדש אחרי ביטול: מסירים את סימון הביטול,
                // אחרת ה-Worker ידלג על כל התמונות.
                withContext(Dispatchers.IO) {
                    UploadQueue.clearZipUndone(context, info.fingerprint)
                }
                // אלבומים שנוצרו בהעלאה קודמת של אותו זיפ נשארים
                // במעקב גם אם הרשומה עברה שחזור ועריכה בינתיים.
                val priorCreated = withContext(Dispatchers.IO) {
                    ZipMappingStore.load(context, info.fingerprint)
                        ?.createdAlbumIds ?: emptyList()
                }
                val createdNow = mutableListOf<String>()
                // פתרון יעדים: קיים לפי מזהה/שם, חדש נוצר עכשיו.
                var dec = info.decisions
                val albumByFolder = mutableMapOf<String, EncAlbum>()
                for ((path, d) in dec) {
                    when (d.type) {
                        "existing" -> {
                            val album = targets.firstOrNull {
                                it.id == d.albumId
                            } ?: targets.firstOrNull {
                                it.displayName.equals(d.albumName, true)
                            } ?: throw IllegalStateException(
                                "האלבום \"${d.albumName}\" לא נמצא. " +
                                    "שחזר את המיפוי ובחר יעד אחר")
                            albumByFolder[path] = album
                            if (d.albumId != album.id) {
                                dec = dec + (path to ZipDecision(
                                    "existing", album.id, album.displayName))
                            }
                        }
                        "new" -> {
                            // ensureAlbum מחזיר קיים אם השם כבר
                            // תפוס; רק אלבום שלא היה קודם נספר
                            // כנוצר בהעלאה (לביטול עתידי).
                            val existed = albums.any {
                                it.kind == "regular" &&
                                    it.displayName == d.albumName
                            } || createdNow.isNotEmpty() &&
                                dec.values.any {
                                    it.type == "existing" &&
                                        it.albumName == d.albumName &&
                                        it.albumId in createdNow
                                }
                            val album = ensureAlbum(d.albumName)
                            if (!existed && album.id !in createdNow) {
                                createdNow.add(album.id)
                            }
                            albumByFolder[path] = album
                            dec = dec + (path to ZipDecision(
                                "existing", album.id, album.displayName))
                        }
                    }
                }
                for (album in albumByFolder.values.distinctBy { it.id }) {
                    if (EncryptedSession.albumKeys[album.id] == null) {
                        throw IllegalStateException(
                            "האלבום \"${album.displayName}\" עוד לא פתוח. " +
                                "נסה שוב בעוד רגע")
                    }
                }
                val total = if (info.folders.isNotEmpty()) {
                    info.folders.filter {
                        dec[it.path]?.type == "existing"
                    }.sumOf { it.count }
                } else info.uploadTotal.takeIf { it > 0 }
                    ?: info.totalImages
                val skipped = if (info.folders.isNotEmpty()) {
                    info.folders.filter {
                        dec[it.path]?.type == "skip"
                    }.sumOf { it.count }
                } else info.uploadSkipped
                rec = info.copy(
                    decisions = dec, status = "uploading",
                    uploadTotal = total, uploadSkipped = skipped,
                    prepFailed = 0,
                    createdAlbumIds = (info.createdAlbumIds +
                        priorCreated + createdNow).distinct(),
                    undoneAt = 0, deletedCount = 0)
                withContext(Dispatchers.IO) {
                    ZipMappingStore.saveRecord(context, rec!!)
                }
                listTick++
                if (total == 0) {
                    rec = rec!!.copy(
                        status = "uploaded",
                        uploadedAt = System.currentTimeMillis())
                    withContext(Dispatchers.IO) {
                        ZipMappingStore.saveRecord(context, rec!!)
                    }
                    showToast("אין תמונות להעלאה, הכול דולג")
                    return@launch
                }
                val uri = info.uri.takeIf { it.isNotBlank() }
                    ?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    ?: throw IllegalStateException(
                        "אין גישה לקובץ. טען אותו שוב מהרשימה")
                val alreadyUploaded = withContext(Dispatchers.IO) {
                    UploadQueue.zipUploadedIds(context, info.fingerprint)
                }
                val imageExts = setOf(
                    "jpg", "jpeg", "png", "webp", "heic", "heif",
                    "gif", "bmp", "avif")
                var prepared = 0
                var failed = 0
                val occurrence = mutableMapOf<String, Int>()
                val buf = ByteArray(64 * 1024)
                val input = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                } ?: throw IllegalStateException("אין גישה לקובץ")
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val clean = entry.name.replace('\\', '/')
                            .trimStart('/').removePrefix("./")
                        val leaf = clean.substringAfterLast('/')
                        val isImage = !entry.isDirectory &&
                            !clean.startsWith("__MACOSX/") &&
                            leaf != ".DS_Store" &&
                            !leaf.startsWith(".") &&
                            leaf.substringAfterLast('.', "")
                                .lowercase() in imageExts
                        val folderPath = clean
                            .substringBeforeLast('/', "")
                            .ifEmpty { "(שורש)" }
                        val album = albumByFolder[folderPath]
                        if (!isImage || album == null) {
                            // דלג/לא תמונה: רק מרוקנים.
                            while (zip.read(buf) != -1) { }
                            zip.closeEntry()
                            continue
                        }
                        val occ = (occurrence[clean] ?: 0) + 1
                        occurrence[clean] = occ
                        val clientId = UUID.nameUUIDFromBytes(
                            (info.fingerprint + "|" + clean + "|" + occ)
                                .toByteArray(Charsets.UTF_8)).toString()
                        try {
                            if ("${album.id}|$clientId" in alreadyUploaded ||
                                (UploadQueue.isQueued(context, clientId) &&
                                    UploadQueue.queuedAlbumId(
                                        context, clientId) == album.id)) {
                                // כבר עלה או כבר בתור: מדלגים על
                                // ההכנה, רק מרוקנים את הרשומה.
                                while (zip.read(buf) != -1) { }
                                prepared++
                            } else {
                                val out = ByteArrayOutputStream()
                                while (true) {
                                    val n = zip.read(buf)
                                    if (n == -1) break
                                    out.write(buf, 0, n)
                                    if (out.size() > 95 * 1024 * 1024) {
                                        throw IllegalStateException(
                                            "תמונה גדולה מדי")
                                    }
                                }
                                val bytes = out.toByteArray()
                                val ext = leaf.substringAfterLast('.', "")
                                    .lowercase()
                                val mime = when (ext) {
                                    "jpg", "jpeg" -> "image/jpeg"
                                    "png" -> "image/png"
                                    "heic" -> "image/heic"
                                    "heif" -> "image/heif"
                                    "webp" -> "image/webp"
                                    "gif" -> "image/gif"
                                    "bmp" -> "image/bmp"
                                    "avif" -> "image/avif"
                                    else -> "image/jpeg"
                                }
                                val takenAt = runCatching {
                                    val exif = ExifInterface(
                                        ByteArrayInputStream(bytes))
                                    val raw = exif.getAttribute(
                                        ExifInterface.TAG_DATETIME_ORIGINAL)
                                        ?: exif.getAttribute(
                                            ExifInterface.TAG_DATETIME)
                                    if (raw.isNullOrBlank()) 0L else
                                        SimpleDateFormat(
                                            "yyyy:MM:dd HH:mm:ss",
                                            Locale.US).parse(raw)?.time
                                            ?: 0L
                                }.getOrDefault(0L).takeIf { it > 0 }
                                    ?: entry.time.coerceAtLeast(0L)
                                val (thumbs, w, h) =
                                    withContext(Dispatchers.Default) {
                                        makeEncryptedThumbs(bytes)
                                    }
                                val key = EncryptedSession
                                    .albumKeys[album.id]
                                    ?: throw IllegalStateException(
                                        "האלבום לא פתוח")
                                UploadQueue.enqueueEncrypted(
                                    context, album, key, leaf, mime,
                                    bytes, thumbs, w, h,
                                    takenAt = takenAt,
                                    clientUploadId = clientId,
                                    zipFingerprint = info.fingerprint)
                                prepared++
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            failed++
                            runCatching {
                                while (zip.read(buf) != -1) { }
                            }
                        }
                        zip.closeEntry()
                        if ((prepared + failed) % 5 == 0) {
                            uploadText =
                                "מכין ${prepared + failed} מתוך $total…"
                            rec = rec!!.copy(
                                preparedCount = prepared,
                                prepFailed = failed)
                            withContext(Dispatchers.IO) {
                                ZipMappingStore.saveRecord(context, rec!!)
                            }
                        }
                    }
                }
                rec = rec!!.copy(
                    preparedCount = prepared, prepFailed = failed,
                    status = if (failed > 0) "partial" else "uploading")
                withContext(Dispatchers.IO) {
                    ZipMappingStore.saveRecord(context, rec!!)
                }
                if (prepared > 0) UploadQueue.enqueueWork(context)
                showToast(when {
                    failed > 0 ->
                        "מעלה $prepared ברקע, $failed נכשלו בהכנה"
                    prepared == 1 -> "מעלה תמונה אחת ברקע"
                    else -> "מעלה $prepared תמונות ברקע"
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                rec?.let { r ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            ZipMappingStore.saveRecord(
                                context, r.copy(status = "partial"))
                        }
                    }
                }
                showToast(e.message ?: "ההעלאה נכשלה")
            } finally {
                uploadingFp = null
                completing = false
                listTick++
            }
        }
    }


    /**
     * מזהי ההעלאה של תמונות הזיפ: ממעקב ההעלאה המקומי, ואם הוא
     * חסר (רשומה ישנה/טלפון אחר) — חישוב מחדש משמות הקבצים
     * בזיפ, באותה נוסחה קבועה של ההעלאה.
     */
    suspend fun zipClientIds(info: ZipProgressInfo): Set<String> {
        val tracked = withContext(Dispatchers.IO) {
            UploadQueue.zipUploadedIds(context, info.fingerprint)
                .map { it.substringAfter('|') }.toSet()
        }
        if (tracked.isNotEmpty()) return tracked
        val uri = info.uri.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: return emptySet()
        val imageExts = setOf(
            "jpg", "jpeg", "png", "webp", "heic", "heif",
            "gif", "bmp", "avif")
        return withContext(Dispatchers.IO) {
            val ids = mutableSetOf<String>()
            val occurrence = mutableMapOf<String, Int>()
            val buf = ByteArray(64 * 1024)
            val input = context.contentResolver.openInputStream(uri)
                ?: return@withContext emptySet()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val clean = entry.name.replace('\\', '/')
                        .trimStart('/').removePrefix("./")
                    val leaf = clean.substringAfterLast('/')
                    val folderPath = clean
                        .substringBeforeLast('/', "")
                        .ifEmpty { "(שורש)" }
                    val mapped = info.decisions[folderPath]?.type in
                        setOf("existing", "new")
                    val isImage = !entry.isDirectory &&
                        !clean.startsWith("__MACOSX/") &&
                        leaf != ".DS_Store" && !leaf.startsWith(".") &&
                        leaf.substringAfterLast('.', "")
                            .lowercase() in imageExts
                    if (isImage && mapped) {
                        val occ = (occurrence[clean] ?: 0) + 1
                        occurrence[clean] = occ
                        ids.add(UUID.nameUUIDFromBytes(
                            (info.fingerprint + "|" + clean + "|" + occ)
                                .toByteArray(Charsets.UTF_8)).toString())
                    }
                    while (zip.read(buf) != -1) { }
                    zip.closeEntry()
                }
            }
            ids
        }
    }

    /**
     * סורק את השרת: אילו קבצים עלו מהזיפ הזה (לפי client_upload_id,
     * בכל אלבום — גם אם הועברו אחרי ההעלאה, וגם בסל), אילו
     * עותקי מועדפים יש להם, ואילו אלבומים מוצע למחוק איתם.
     */
    suspend fun scanUndo(
        info: ZipProgressInfo, clientIds: Set<String>
    ): ZipUndoPlan {
        val filesByAlbum = mutableMapOf<String, List<EncFile>>()
        for (album in albums) {
            filesByAlbum[album.id] = runCatching {
                EncryptedApi.files(context, album.id, album.kind)
            }.getOrDefault(emptyList())
        }
        val matched = filesByAlbum.values.flatten()
            .filter { it.clientUploadId in clientIds }
        val matchedIds = matched.map { it.id }.toSet()
        val trashed = runCatching {
            EncryptedApi.trash(context, false)
        }.getOrDefault(emptyList())
            .filter { it.clientUploadId in clientIds }
        // עותקי מועדפים: מטא מוצפן עם source_file_id של המקור.
        val favoriteCopies = mutableListOf<String>()
        val favorites = albums.firstOrNull { it.kind == "favorites" }
        val favKey = favorites?.let {
            EncryptedSession.albumKeys[it.id]
        }
        if (favorites != null && favKey != null) {
            withContext(Dispatchers.Default) {
                for (f in filesByAlbum[favorites.id] ?: emptyList()) {
                    if (f.id in matchedIds) continue
                    val source = runCatching {
                        val fileKey = EncryptedCrypto.decrypt(
                            favKey, f.wrappedFileKey)
                        try {
                            JSONObject(String(
                                EncryptedCrypto.decrypt(
                                    fileKey, f.encryptedMeta!!),
                                Charsets.UTF_8))
                                .optString("source_file_id")
                        } finally {
                            fileKey.fill(0)
                        }
                    }.getOrDefault("")
                    if (source in matchedIds) favoriteCopies.add(f.id)
                }
            }
        }
        // אלבומים למחיקה: שנוצרו בהעלאה (במעקב), וברשומות ישנות
        // בלי מעקב — אלבום יעד שכל התמונות בו מהזיפ הזה.
        val tracked = albums.filter { it.id in info.createdAlbumIds }
        val targetIds = info.decisions.values
            .map { it.albumId }.filter { it.isNotBlank() }.toSet()
        val legacy = albums.filter { album ->
            album.kind == "regular" &&
                album.id in targetIds &&
                album.id !in info.createdAlbumIds &&
                (filesByAlbum[album.id]?.isNotEmpty() == true) &&
                filesByAlbum[album.id]!!.all {
                    it.clientUploadId in clientIds
                }
        }
        return ZipUndoPlan(
            info = info,
            clientIds = clientIds,
            serverFileIds = (matched.map { it.id } +
                trashed.map { it.id }).distinct(),
            favoriteCopyIds = favoriteCopies,
            queuedCount = withContext(Dispatchers.IO) {
                UploadQueue.queuedForZip(context, info.fingerprint)
            },
            candidateAlbums = tracked + legacy,
            legacyCandidateIds = legacy.map { it.id }.toSet()
        )
    }

    fun prepareUndo(info: ZipProgressInfo) {
        if (undoBusyFp != null) return
        undoBusyFp = info.fingerprint
        scope.launch {
            try {
                val clientIds = zipClientIds(info)
                val plan = scanUndo(info, clientIds)
                if (plan.serverFileIds.isEmpty() &&
                    plan.favoriteCopyIds.isEmpty() &&
                    plan.queuedCount == 0 &&
                    plan.candidateAlbums.isEmpty()) {
                    showToast("לא נמצאו תמונות מהזיפ הזה בשרת")
                } else {
                    undoAlbumChoice =
                        plan.candidateAlbums.map { it.id }.toSet()
                    undoPlan = plan
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "בדיקת הביטול נכשלה")
            } finally {
                undoBusyFp = null
            }
        }
    }

    /**
     * ביטול העלאה בפועל, אחרי אישור: סימון ביטול קודם (שה-Worker
     * לא יחיה כלום), הסרת מה שעוד בתור, מחיקה לתמיד מהשרת של
     * כל מה שעלה מהזיפ + עותקי מועדפים, ומחיקת אלבומים שנוצרו
     * בהעלאה והתרוקנו. הרשומה נשארת בהיסטוריה כ"בוטלה".
     */
    fun executeUndo(plan: ZipUndoPlan, deleteAlbumIds: Set<String>) {
        if (undoBusyFp != null) return
        undoBusyFp = plan.info.fingerprint
        scope.launch {
            try {
                val info = plan.info
                val removedQueued = withContext(Dispatchers.IO) {
                    UploadQueue.markZipUndone(context, info.fingerprint)
                    UploadQueue.removeQueuedForZip(
                        context, info.fingerprint)
                }
                // סריקה חוזרת: מה שעלה בין האישור לעכשיו גם נמחק.
                val fresh = runCatching {
                    scanUndo(info, plan.clientIds)
                }.getOrNull()
                val fileIds = (plan.serverFileIds +
                    (fresh?.serverFileIds ?: emptyList())).distinct()
                val copyIds = (plan.favoriteCopyIds +
                    (fresh?.favoriteCopyIds ?: emptyList())).distinct()
                var deleted = 0
                var failed = 0
                for (fileId in fileIds + copyIds) {
                    try {
                        EncryptedApi.deletePermanent(context, fileId)
                        deleted++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed++
                    }
                }
                if (failed > 0) {
                    undoPlan = null
                    listTick++
                    showToast(
                        "הביטול לא הושלם: $deleted נמחקו, " +
                            "$failed נכשלו. אפשר לנסות שוב")
                    return@launch
                }
                val albumsDeleted = mutableListOf<String>()
                val albumsKept = mutableListOf<String>()
                for (album in plan.candidateAlbums) {
                    if (album.id !in deleteAlbumIds) continue
                    try {
                        EncryptedApi.deleteAlbum(context, album.id)
                        albumsDeleted.add(album.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // נשארו בו תמונות אחרות: האלבום נשאר.
                        albumsKept.add(album.displayName)
                    }
                }
                withContext(Dispatchers.IO) {
                    UploadQueue.clearZipUploaded(
                        context, info.fingerprint)
                    ZipMappingStore.saveRecord(
                        context, info.copy(
                            status = "undone",
                            undoneAt = System.currentTimeMillis(),
                            deletedCount = deleted,
                            createdAlbumIds = info.createdAlbumIds
                                .filter { it !in albumsDeleted }))
                }
                undoPlan = null
                listTick++
                if (albumsDeleted.isNotEmpty()) onAlbumsChanged()
                showToast(buildString {
                    append("ההעלאה בוטלה: $deleted תמונות נמחקו")
                    if (removedQueued > 0) {
                        append(", $removedQueued הוסרו מהתור")
                    }
                    if (albumsDeleted.isNotEmpty()) {
                        append(", ${albumsDeleted.size} אלבומים נמחקו")
                    }
                    if (albumsKept.isNotEmpty()) {
                        append(
                            ". האלבום " +
                                albumsKept.joinToString(", ") +
                                " נשאר כי יש בו תמונות אחרות")
                    }
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "הביטול נכשל")
            } finally {
                undoBusyFp = null
            }
        }
    }

    fun startScan(
        uri: Uri, expectedFingerprint: String?,
        restore: Boolean = false
    ) {
        scanJob?.cancel()
        completing = false
        scanning = true
        summaryOpen = false
        selectMode = false
        selected = emptySet()
        scanText = "סורק את הקובץ…"
        scanJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    scanZipFile(context, uri) { images, folders, read, size ->
                        scope.launch {
                            scanText = buildString {
                                append("נסרקו $images תמונות")
                                append(" · $folders תיקיות")
                                if (size > 0) {
                                    val pct = (read * 100 / size)
                                        .coerceIn(0, 100)
                                    append(" · $pct%")
                                }
                            }
                        }
                    }
                }
                scan = result
                val saved = withContext(Dispatchers.IO) {
                    ZipMappingStore.load(context, result.fingerprint)
                }
                if (expectedFingerprint != null &&
                    expectedFingerprint != result.fingerprint) {
                    showToast("זה קובץ אחר מהשמירה שבחרת")
                }
                if (restore && saved != null &&
                    saved.fingerprint == result.fingerprint) {
                    // שחזור מההיסטוריה: ההחלטות חוזרות כמו שהיו,
                    // והשמירה האוטומטית תחזיר אותה להתקדמות פתוחה.
                    pendingSaved = null
                    applySaved(saved, result)
                    showToast("המיפוי שוחזר מההיסטוריה")
                } else if (saved != null && saved.decisions.isNotEmpty()) {
                    pendingSaved = saved
                    decisions = result.folders.associate {
                        it.path to suggestion(it)
                    }
                } else {
                    pendingSaved = null
                    decisions = result.folders.associate {
                        it.path to suggestion(it)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast(e.message ?: "לא הצלחתי לקרוא את הזיפ")
                scan = null
            } finally {
                scanning = false
            }
        }
    }

    var awaitingFingerprint by remember { mutableStateOf<String?>(null) }
    val zipPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            // הרשאה קבועה כדי שהמשך מהרשימה יעבוד בלי לבחור שוב.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startScan(uri, awaitingFingerprint,
                restore = restoreFingerprint != null &&
                    restoreFingerprint == awaitingFingerprint)
        }
        awaitingFingerprint = null
        restoreFingerprint = null
    }
    fun pickZip(
        expectedFingerprint: String? = null, restore: Boolean = false
    ) {
        awaitingFingerprint = expectedFingerprint
        restoreFingerprint = if (restore) expectedFingerprint else null
        zipPicker.launch(arrayOf(
            "application/zip",
            "application/x-zip-compressed",
            "application/octet-stream"))
    }

    // שמירה אוטומטית אחרי כל החלטה (debounce), חוץ מבזמן באנר
    // ובזמן סיום להיסטוריה (כדי לא לדרוס completed).
    LaunchedEffect(decisions, scan, pendingSaved, completing) {
        val s = scan ?: return@LaunchedEffect
        if (pendingSaved != null || completing) return@LaunchedEffect
        delay(300)
        withContext(Dispatchers.IO) {
            runCatching { ZipMappingStore.save(context, s, decisions) }
        }
        listTick++
    }

    BackHandler {
        when {
            helpOpen -> helpOpen = false
            undoPlan != null && undoBusyFp == null -> undoPlan = null
            deleteTarget != null -> deleteTarget = null
            sheetFolder != null -> sheetFolder = null
            bulkSheet -> bulkSheet = false
            summaryOpen -> summaryOpen = false
            scanning -> {
                scanJob?.cancel()
                scanning = false
            }
            selectMode -> {
                selectMode = false
                selected = emptySet()
            }
            scan != null -> {
                scan = null
                pendingSaved = null
                listTick++
            }
            else -> onBack()
        }
    }

    Column(
        Modifier.fillMaxSize().background(Coss.Bg)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(42.dp).clip(CircleShape)
                    .background(Color(0xB826262A))
                    .border(1.dp, Coss.Border, CircleShape)
                    .clickable {
                        when {
                            summaryOpen -> summaryOpen = false
                            scan != null -> {
                                scan = null
                                pendingSaved = null
                                listTick++
                            }
                            else -> onBack()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.ChevronRight, "חזרה", tint = Coss.Txt,
                    modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("העלאת קבצים מרובים", color = Coss.Txt,
                    fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(
                    scan?.fileName ?: "קובץ ZIP · מיפוי תיקיות לאלבומים",
                    color = Coss.Dim, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(42.dp).clip(CircleShape)
                    .background(Color(0xB826262A))
                    .border(1.dp, Coss.Border, CircleShape)
                    .clickable { helpOpen = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Outlined.HelpOutline, "הסבר שימוש",
                    tint = Coss.Txt, modifier = Modifier.size(21.dp))
            }
        }

        when {
            scanning -> {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = Coss.Accent)
                    Spacer(Modifier.height(16.dp))
                    Text(scanText, color = Coss.Txt, fontSize = 15.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("הסריקה מקומית בטלפון, שום דבר לא עולה לשרת",
                        color = Coss.Dim, fontSize = 13.sp)
                }
            }

            scan == null -> {
                // חלון ניהול: טעינה חדשה, התקדמות פתוחה, היסטוריה.
                val inProgress = progressList.filter { !it.isCompleted }
                val history = progressList.filter { it.isCompleted }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        CossCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("טעינה חדשה", color = Coss.Txt,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "בחר קובץ ZIP עם תיקיות תמונות " +
                                        "ומפה כל תיקייה לאלבום קיים " +
                                        "או חדש, או דלג עליה. " +
                                        "ההתקדמות נשמרת אוטומטית.",
                                    color = Coss.Dim, fontSize = 14.sp)
                                Spacer(Modifier.height(14.dp))
                                CossPrimaryButton("טען קובץ ZIP חדש") {
                                    pickZip()
                                }
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("התקדמות קיימת", color = Coss.Txt,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold)
                        if (inProgress.isEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("אין מיפוי פתוח. טען קובץ ZIP כדי להתחיל.",
                                color = Coss.Dim, fontSize = 14.sp)
                        }
                    }
                    items(inProgress, key = { "p" + it.fingerprint }) { p ->
                        CossCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Folder, null,
                                        tint = Coss.Accent,
                                        modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(p.fileName, color = Coss.Txt,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${p.mappedFolders} מתוך " +
                                                "${p.totalFolders} תיקיות מופו" +
                                                " · ${p.totalImages} תמונות",
                                            color = Coss.Dim,
                                            fontSize = 13.sp)
                                        if (p.updatedAt > 0) {
                                            Text(
                                                "עודכן " + SimpleDateFormat(
                                                    "d/M HH:mm", Locale("he"))
                                                    .format(Date(p.updatedAt)),
                                                color = Coss.Dim,
                                                fontSize = 12.sp)
                                        }
                                    }
                                    Box(
                                        Modifier.size(38.dp)
                                            .clip(CircleShape)
                                            .clickable { deleteTarget = p },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline,
                                            "מחק התקדמות", tint = Coss.Dim,
                                            modifier = Modifier.size(20.dp))
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                CossPrimaryButton("המשך מיפוי") {
                                    val uri = p.uri.takeIf { it.isNotBlank() }
                                        ?.let { runCatching { Uri.parse(it) }
                                            .getOrNull() }
                                    if (uri != null) {
                                        startScan(uri, p.fingerprint)
                                    } else {
                                        pickZip(p.fingerprint)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.History, null,
                                tint = Coss.Accent,
                                modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("היסטוריית פעולות", color = Coss.Txt,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "מיפויים שהסתיימו נשמרים כאן, עם " +
                                "מצב ההעלאה שלהם. אפשר להעלות, " +
                                "לבטל העלאה (מוחק את התמונות " +
                                "שעלו), לראות פירוט, לשחזר מיפוי " +
                                "להמשך עריכה, או למחוק ידנית.",
                            color = Coss.Dim, fontSize = 13.sp)
                        if (history.isEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("עוד אין פעולות בהיסטוריה.",
                                color = Coss.Dim, fontSize = 14.sp)
                        }
                    }
                    items(history, key = { "h" + it.fingerprint }) { p ->
                        val expanded = expandedHistory == p.fingerprint
                        CossCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Check, null,
                                        tint = Coss.Accent,
                                        modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(p.fileName, color = Coss.Txt,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${p.mappedFolders} תיקיות מופו" +
                                                " · ${p.totalImages} תמונות",
                                            color = Coss.Dim,
                                            fontSize = 13.sp)
                                        val upTotal = p.uploadTotal
                                            .takeIf { it > 0 }
                                            ?: p.folders.filter {
                                                p.decisions[it.path]?.type in
                                                    setOf("existing", "new")
                                            }.sumOf { it.count }
                                        val upDone = maxOf(
                                            p.uploadedCount,
                                            p.preparedCount -
                                                p.remainingQueued)
                                            .coerceIn(0, maxOf(upTotal, 0))
                                        Text(
                                            when (p.status) {
                                                "mapped" ->
                                                    "מופה, ממתין להעלאה" +
                                                        (if (upTotal > 0)
                                                            " · $upTotal תמונות"
                                                        else "")
                                                "uploading" ->
                                                    if (uploadingFp ==
                                                        p.fingerprint)
                                                        uploadText
                                                    else
                                                        "$upDone מתוך " +
                                                            "$upTotal עלו"
                                                "uploaded" ->
                                                    "הועלה · $upTotal עלו" +
                                                        (if (p.uploadSkipped > 0)
                                                            ", ${p.uploadSkipped} דולגו"
                                                        else "")
                                                "partial" ->
                                                    "הועלה חלקית · " +
                                                        "$upDone מתוך " +
                                                        "$upTotal עלו" +
                                                        (if (p.prepFailed > 0)
                                                            ", ${p.prepFailed} נכשלו"
                                                        else "")
                                                "undone" ->
                                                    "ההעלאה בוטלה · " +
                                                        "${p.deletedCount} " +
                                                        "תמונות נמחקו"
                                                else -> ""
                                            },
                                            color = if (p.status in
                                                setOf("partial", "undone"))
                                                Coss.Danger else Coss.Accent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold)
                                        val whenAt = when {
                                            p.status == "undone" &&
                                                p.undoneAt > 0 ->
                                                p.undoneAt
                                            p.status == "uploaded" &&
                                                p.uploadedAt > 0 ->
                                                p.uploadedAt
                                            p.completedAt > 0 -> p.completedAt
                                            else -> p.updatedAt
                                        }
                                        if (whenAt > 0) {
                                            Text(
                                                (when (p.status) {
                                                    "uploaded" -> "הועלה "
                                                    "undone" -> "בוטלה "
                                                    else -> "מופה "
                                                }) +
                                                    SimpleDateFormat(
                                                        "d/M/yyyy HH:mm",
                                                        Locale("he"))
                                                        .format(Date(whenAt)),
                                                color = Coss.Dim,
                                                fontSize = 12.sp)
                                        }
                                    }
                                    Box(
                                        Modifier.size(38.dp)
                                            .clip(CircleShape)
                                            .clickable { deleteTarget = p },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Outlined.DeleteOutline,
                                            "מחק מההיסטוריה",
                                            tint = Coss.Dim,
                                            modifier = Modifier.size(20.dp))
                                    }
                                }
                                if (expanded) {
                                    Spacer(Modifier.height(12.dp))
                                    if (p.folders.isEmpty()) {
                                        // שמירה ישנה בלי פירוט תיקיות.
                                        p.decisions.entries
                                            .sortedBy { it.key }
                                            .forEach { (path, d) ->
                                                Text(
                                                    "· $path ← " +
                                                        decisionLabel(d),
                                                    color = Coss.Dim,
                                                    fontSize = 13.sp)
                                            }
                                    } else {
                                        p.folders.forEach { f ->
                                            val d = p.decisions[f.path]
                                                ?: ZipDecision()
                                            Text(
                                                "· ${f.path} (${f.count}) ← " +
                                                    decisionLabel(d),
                                                color = Coss.Dim,
                                                fontSize = 13.sp,
                                                maxLines = 2,
                                                overflow =
                                                    TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                                if (p.status !in
                                    setOf("uploaded", "undone")) {
                                    Spacer(Modifier.height(12.dp))
                                    CossPrimaryButton(
                                        text = when {
                                            uploadingFp == p.fingerprint ->
                                                uploadText.ifBlank {
                                                    "מכין העלאה…"
                                                }
                                            p.status == "mapped" ->
                                                "העלה עכשיו"
                                            else -> "המשך העלאה"
                                        },
                                        enabled = uploadingFp == null
                                    ) { startUpload(p) }
                                }
                                if (p.status in setOf(
                                        "uploaded", "partial",
                                        "uploading")) {
                                    Spacer(Modifier.height(4.dp))
                                    TextButton(
                                        onClick = { prepareUndo(p) },
                                        enabled = undoBusyFp == null &&
                                            uploadingFp != p.fingerprint,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            if (undoBusyFp ==
                                                p.fingerprint)
                                                "בודק מה עלה…"
                                            else "בטל העלאה",
                                            color = Coss.Danger,
                                            fontWeight =
                                                FontWeight.SemiBold)
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(10.dp),
                                    verticalAlignment =
                                        Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(
                                                Coss.RadiusSmall))
                                            .background(Coss.Muted)
                                            .clickable {
                                                val uri = p.uri
                                                    .takeIf { it.isNotBlank() }
                                                    ?.let {
                                                        runCatching {
                                                            Uri.parse(it)
                                                        }.getOrNull()
                                                    }
                                                if (uri != null) {
                                                    startScan(
                                                        uri, p.fingerprint,
                                                        restore = true)
                                                } else {
                                                    pickZip(
                                                        p.fingerprint,
                                                        restore = true)
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment =
                                                Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Outlined.Restore,
                                                null, tint = Coss.Txt,
                                                modifier =
                                                    Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("שחזור מיפוי",
                                                color = Coss.Txt,
                                                fontWeight =
                                                    FontWeight.SemiBold)
                                        }
                                    }
                                    TextButton(onClick = {
                                        expandedHistory =
                                            if (expanded) null
                                            else p.fingerprint
                                    }) {
                                        Text(
                                            if (expanded) "הסתר פירוט"
                                            else "פירוט",
                                            color = Coss.Accent)
                                        Icon(
                                            if (expanded)
                                                Icons.Outlined.ExpandLess
                                            else Icons.Outlined.ExpandMore,
                                            null, tint = Coss.Accent,
                                            modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            summaryOpen -> {
                val s = scan!!
                val groups = s.folders
                    .groupBy { decisions[it.path] ?: ZipDecision() }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp, bottom = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Text("סיכום מיפוי", color = Coss.Txt,
                            fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "אפשר להעלות עכשיו ברקע, או לשמור " +
                                "כמופה וממתין להעלאה ולהעלות " +
                                "מחלון הניהול מתי שתרצה.",
                            color = Coss.Dim, fontSize = 14.sp)
                    }
                    items(
                        groups.entries.sortedBy { it.key.type },
                        key = { it.key.type + it.key.albumId + it.key.albumName }
                    ) { (decision, folders) ->
                        CossCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text(decisionLabel(decision), color = Coss.Txt,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${folders.sumOf { it.count }} תמונות" +
                                        " · " + formatZipBytes(
                                            folders.sumOf { it.size }),
                                    color = Coss.Dim, fontSize = 13.sp)
                                Spacer(Modifier.height(6.dp))
                                folders.forEach { f ->
                                    Text("· ${f.path} (${f.count})",
                                        color = Coss.Dim, fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    item {
                        val unmapped = s.folders.count {
                            (decisions[it.path]?.type ?: "unmapped") ==
                                "unmapped"
                        }
                        if (unmapped > 0) {
                            Text(
                                "עוד $unmapped תיקיות לא מופו. " +
                                    "אפשר לחזור למיפוי, או לדלג " +
                                    "עליהן שם, ואז לסיים.",
                                color = Coss.Dim, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                        }
                        val toUpload = s.folders.filter {
                            decisions[it.path]?.type in
                                setOf("existing", "new")
                        }.sumOf { it.count }
                        val toSkip = s.folders.filter {
                            decisions[it.path]?.type == "skip"
                        }.sumOf { it.count }
                        CossPrimaryButton(
                            text = if (uploadingFp == s.fingerprint)
                                uploadText.ifBlank { "מכין העלאה…" }
                            else "העלה עכשיו ($toUpload תמונות)",
                            enabled = unmapped == 0 && !completing &&
                                uploadingFp == null
                        ) {
                            completing = true
                            val info = ZipProgressInfo(
                                fingerprint = s.fingerprint,
                                fileName = s.fileName, uri = s.uri,
                                updatedAt = System.currentTimeMillis(),
                                totalFolders = s.folders.size,
                                totalImages = s.images,
                                mappedFolders = s.folders.size - unmapped,
                                decisions = decisions,
                                status = "mapped",
                                folders = s.folders.map {
                                    ZipSavedFolder(it.path, it.count, it.size)
                                },
                                uploadTotal = toUpload,
                                uploadSkipped = toSkip)
                            summaryOpen = false
                            scan = null
                            pendingSaved = null
                            startUpload(info)
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                completing = true
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching {
                                            ZipMappingStore.save(
                                                context, s, decisions,
                                                status = "mapped",
                                                uploadTotal = toUpload,
                                                uploadSkipped = toSkip)
                                        }.isSuccess
                                    }
                                    completing = false
                                    if (ok) {
                                        summaryOpen = false
                                        scan = null
                                        pendingSaved = null
                                        listTick++
                                        showToast(
                                            "נשמר כמופה, ממתין להעלאה")
                                    } else {
                                        showToast("לא הצלחתי לשמור")
                                    }
                                }
                            },
                            enabled = unmapped == 0 && !completing,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("שמור בלי להעלות עדיין",
                                color = Coss.Accent)
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(
                            onClick = { summaryOpen = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("חזרה למיפוי", color = Coss.Accent)
                        }
                    }
                }
            }

            else -> {
                val s = scan!!
                val mapped = s.folders.count {
                    (decisions[it.path]?.type ?: "unmapped") != "unmapped"
                }
                Column(Modifier.fillMaxSize()) {
                    // באנר המשך: גלוי מעל הכרטיסים, לא באזור מוסתר.
                    val saved = pendingSaved
                    if (saved != null) {
                        CossCard(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text(
                                    if (saved.isCompleted)
                                        "המיפוי הזה כבר סגור"
                                    else "יש שמירה קודמת לקובץ הזה",
                                    color = Coss.Txt, fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (saved.isCompleted)
                                        "${saved.mappedFolders} תיקיות מופו " +
                                            when (saved.status) {
                                                "uploaded" ->
                                                    "והתמונות כבר הועלו. "
                                                "uploading", "partial" ->
                                                    "וההעלאה באמצע או חלקית. "
                                                "undone" ->
                                                    "וההעלאה בוטלה, " +
                                                        "התמונות נמחקו. "
                                                else ->
                                                    "והוא ממתין להעלאה " +
                                                        "מחלון הניהול. "
                                            } +
                                            "לשחזר אותו להמשך עריכה?"
                                    else
                                        "${saved.mappedFolders} תיקיות " +
                                            "כבר מופו. להמשיך מאיפה " +
                                            "שעצרת?",
                                    color = Coss.Dim, fontSize = 13.sp)
                                Spacer(Modifier.height(12.dp))
                                CossPrimaryButton(
                                    if (saved.isCompleted)
                                        "שחזור מיפוי לעריכה"
                                    else "המשך מאיפה שעצרתי") {
                                    applySaved(saved, s)
                                    pendingSaved = null
                                }
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            ZipMappingStore.delete(
                                                context, s.fingerprint)
                                        }
                                        pendingSaved = null
                                        showToast("מתחיל מיפוי מחדש")
                                    }
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text("התחל מחדש", color = Coss.Danger)
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }

                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("$mapped/${s.folders.size} מופו",
                                color = Coss.Txt, fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold)
                            Text("${s.images} תמונות · " +
                                formatZipBytes(s.folders.sumOf { it.size }),
                                color = Coss.Dim, fontSize = 13.sp)
                        }
                        TextButton(onClick = {
                            selectMode = !selectMode
                            if (!selectMode) selected = emptySet()
                        }) {
                            Text(
                                if (selectMode) "סיום בחירה" else "בחירה מרובה",
                                color = Coss.Accent)
                        }
                        TextButton(onClick = { summaryOpen = true }) {
                            Text("סיכום", color = Coss.Accent)
                        }
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Coss.Muted)
                    ) {
                        Box(
                            Modifier.fillMaxWidth(
                                if (s.folders.isEmpty()) 0f
                                else mapped.toFloat() / s.folders.size)
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Coss.Accent)
                        )
                    }

                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(s.folders, key = { it.path }) { folder ->
                            val d = decisions[folder.path] ?: ZipDecision()
                            val isSel = folder.path in selected
                            CossCard(
                                Modifier.fillMaxWidth()
                                    .border(
                                        if (isSel) 2.dp else 0.dp,
                                        if (isSel) Coss.Accent
                                        else Color.Transparent,
                                        RoundedCornerShape(Coss.Radius))
                                    .clickable {
                                        if (selectMode) {
                                            selected = if (isSel) {
                                                selected - folder.path
                                            } else selected + folder.path
                                        } else {
                                            sheetFolder = folder
                                        }
                                    }
                            ) {
                                Row(Modifier.padding(12.dp)) {
                                    ZipThumb(
                                        folder.thumbs.firstOrNull(),
                                        Modifier.size(76.dp)
                                            .clip(RoundedCornerShape(12.dp)))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(folder.path, color = Coss.Txt,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${folder.count} תמונות · " +
                                                formatZipBytes(folder.size),
                                            color = Coss.Dim, fontSize = 13.sp)
                                        Spacer(Modifier.height(8.dp))
                                        Box(
                                            Modifier.clip(
                                                RoundedCornerShape(999.dp))
                                                .background(
                                                    when (d.type) {
                                                        "skip" -> Coss.Muted
                                                        "unmapped" -> Coss.Muted
                                                        else -> Color(0xFF1D3A5F)
                                                    })
                                                .padding(
                                                    horizontal = 10.dp,
                                                    vertical = 4.dp)
                                        ) {
                                            Text(decisionLabel(d),
                                                color = if (d.type == "unmapped")
                                                    Coss.Dim else Coss.Txt,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (selectMode) {
                                        Box(
                                            Modifier.size(26.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (isSel) Coss.Accent
                                                    else Color.Transparent)
                                                .border(2.dp,
                                                    if (isSel) Coss.Accent
                                                    else Coss.Dim, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSel) {
                                                Icon(Icons.Outlined.Check, null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (selectMode && selected.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth()
                                .background(Coss.CardRaised)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${selected.size} נבחרו", color = Coss.Txt,
                                fontSize = 14.sp)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = {
                                decisions = decisions + selected.associateWith {
                                    ZipDecision("skip")
                                }
                                selected = emptySet()
                                selectMode = false
                            }) { Text("דלג", color = Coss.Txt) }
                            Box(
                                Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Coss.Accent)
                                    .clickable { bulkSheet = true }
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Text("מפה", color = Color.White,
                                    fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (helpOpen) {
        ZipHelpDialog { helpOpen = false }
    }
    val toDelete = deleteTarget
    if (toDelete != null) {
        CossAlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = {
                Text(
                    if (toDelete.isCompleted) "מחיקה מההיסטוריה"
                    else "מחיקת התקדמות",
                    color = Coss.Txt, fontSize = 18.sp,
                    fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    "למחוק את \"${toDelete.fileName}\" מהטלפון? " +
                        "הקובץ עצמו והתמונות בגלריה לא נמחקים, " +
                        "רק שמירת המיפוי.",
                    color = Coss.Dim, fontSize = 14.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            ZipMappingStore.delete(
                                context, toDelete.fingerprint)
                        }
                        if (expandedHistory == toDelete.fingerprint) {
                            expandedHistory = null
                        }
                        deleteTarget = null
                        listTick++
                        showToast(
                            if (toDelete.isCompleted)
                                "נמחק מההיסטוריה" else "ההתקדמות נמחקה")
                    }
                }) { Text("מחק", color = Coss.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("ביטול", color = Coss.Txt)
                }
            }
        )
    }


    val plan = undoPlan
    if (plan != null) {
        val busy = undoBusyFp == plan.info.fingerprint
        CossAlertDialog(
            onDismissRequest = { if (!busy) undoPlan = null },
            title = {
                Text("לבטל את ההעלאה?", color = Coss.Txt,
                    fontSize = 18.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column {
                    Text(
                        "\"${plan.info.fileName}\": " +
                            "${plan.serverFileIds.size} תמונות " +
                            "שעלו מהקובץ הזה יימחקו לתמיד " +
                            "מהשרת, אי אפשר לשחזר אותן." +
                            (if (plan.favoriteCopyIds.isNotEmpty())
                                " כולל ${plan.favoriteCopyIds.size} " +
                                    "עותקי מועדפים שלהן."
                            else "") +
                            (if (plan.queuedCount > 0)
                                " עוד ${plan.queuedCount} שעוד לא " +
                                    "עלו יוסרו מהתור."
                            else ""),
                        color = Coss.Dim, fontSize = 14.sp)
                    if (plan.candidateAlbums.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "אלבומים שנוצרו בהעלאה הזו:",
                            color = Coss.Txt, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold)
                        plan.candidateAlbums.forEach { album ->
                            Row(
                                verticalAlignment =
                                    Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                                    .clickable(enabled = !busy) {
                                        undoAlbumChoice =
                                            if (album.id in
                                                undoAlbumChoice)
                                                undoAlbumChoice - album.id
                                            else
                                                undoAlbumChoice + album.id
                                    }
                            ) {
                                Checkbox(
                                    checked = album.id in
                                        undoAlbumChoice,
                                    onCheckedChange = { checked ->
                                        undoAlbumChoice =
                                            if (checked)
                                                undoAlbumChoice + album.id
                                            else
                                                undoAlbumChoice - album.id
                                    },
                                    enabled = !busy)
                                Text(
                                    "מחק גם את האלבום " +
                                        "\"${album.displayName}\"" +
                                        (if (album.memberCount > 1)
                                            " (משותף עם עוד אנשים)"
                                        else "") +
                                        (if (album.id in
                                            plan.legacyCandidateIds)
                                            " — כל התמונות בו " +
                                                "מהקובץ הזה"
                                        else ""),
                                    color = Coss.Dim, fontSize = 14.sp)
                            }
                        }
                        Text(
                            "אלבום שנוספו אליו תמונות אחרות " +
                                "מאז יישאר, רק התמונות מהקובץ " +
                                "הזה יימחקו ממנו.",
                            color = Coss.Dim, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "הרשומה תישאר בהיסטוריה כבוטלה, " +
                            "ואפשר יהיה לשחזר את המיפוי " +
                            "ולהעלות שוב.",
                        color = Coss.Dim, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        executeUndo(plan, undoAlbumChoice)
                    }
                ) {
                    Text(
                        if (busy) "מבטל…" else "בטל העלאה ומחק",
                        color = Coss.Danger)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { undoPlan = null }
                ) {
                    Text("לא, השאר", color = Coss.Txt)
                }
            }
        )
    }

    val folder = sheetFolder
    if (folder != null) {
        ZipDecisionSheet(
            title = folder.path,
            subtitle = "${folder.count} תמונות · " + formatZipBytes(folder.size),
            thumbs = folder.thumbs,
            targets = targets,
            current = decisions[folder.path] ?: ZipDecision(),
            suggestedNewName = folder.name,
            onDismiss = { sheetFolder = null },
            onDecide = { d ->
                decisions = decisions + (folder.path to d)
                sheetFolder = null
            }
        )
    }
    if (bulkSheet) {
        ZipDecisionSheet(
            title = "מיפוי ${selected.size} תיקיות",
            subtitle = "אותה החלטה לכל התיקיות שנבחרו",
            thumbs = emptyList(),
            targets = targets,
            current = ZipDecision(),
            suggestedNewName = "",
            onDismiss = { bulkSheet = false },
            onDecide = { d ->
                decisions = decisions + selected.associateWith { d }
                selected = emptySet()
                selectMode = false
                bulkSheet = false
            }
        )
    }
}

/** חלון הסבר שימוש, נפתח מכפתור ? בפינה השמאלית למעלה. */
@Composable
private fun ZipHelpDialog(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Coss.Card)
                    .border(1.dp, Coss.Border,
                        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("איך מעלים קבצים מרובים?",
                        color = Coss.Txt, fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(38.dp).clip(CircleShape)
                            .background(Coss.Muted)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Close, "סגור", tint = Coss.Txt,
                            modifier = Modifier.size(19.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.height(420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    val steps = listOf(
                        "1. טעינה" to
                            "בחלון הניהול לוחצים \"טען קובץ ZIP חדש\" " +
                                "ובוחרים קובץ עם תיקיות תמונות, למשל " +
                                "לפי שנים וסוגים. הסריקה מקומית " +
                                "בטלפון ושום דבר לא עולה לשרת בשלב הזה.",
                        "2. מיפוי" to
                            "כל תיקייה היא כרטיס עם תמונה. לוחצים " +
                                "עליה ובוחרים: אלבום קיים, אלבום " +
                                "חדש, או דלג. אפשר גם בחירה מרובה " +
                                "לכמה תיקיות ביחד. האלבום הפרטי לא " +
                                "מופיע כאן, הוא נשאר רק בתפריט.",
                        "3. שמירה אוטומטית" to
                            "כל החלטה נשמרת מיד בטלפון. אפשר לצאת " +
                                "באמצע ולחזור: המיפוי יחכה תחת " +
                                "\"התקדמות קיימת\", וגם טעינה חוזרת של " +
                                "אותו קובץ תציע להמשיך מאיפה שעצרת.",
                        "4. סיום והעלאה" to
                            "כשכל התיקיות מופו, נכנסים ל\"סיכום\" " +
                                "ולוחצים \"העלה עכשיו\", או " +
                                "\"שמור בלי להעלות עדיין\" והמיפוי " +
                                "יחכה בהיסטוריה כממתין להעלאה. " +
                                "אלבום חדש נוצר רק ברגע ההעלאה, " +
                                "ותיקייה שסומנה דלג לא עולה.",
                        "5. העלאה ברקע והמשך" to
                            "התמונות מוצפנות בטלפון ועולות ברקע, " +
                                "גם אם סוגרים את האפליקציה. על " +
                                "הרשומה בהיסטוריה רואים כמה עלו " +
                                "מתוך כמה. אם חלק נכשל, הרשומה " +
                                "תסומן \"הועלה חלקית\" וכפתור " +
                                "\"המשך העלאה\" יעלה רק את החסר, " +
                                "בלי כפילויות.",
                        "6. שחזור ומחיקה" to
                            "מההיסטוריה אפשר ללחוץ \"שחזור מיפוי\" " +
                                "כדי להחזיר את ההחלטות ולהמשיך " +
                                "לערוך, או למחוק את הרשומה ידנית " +
                                "עם כפתור הפח. מחיקה מוחקת רק את " +
                                "שמירת המיפוי בטלפון, לא את הקובץ " +
                                "ולא תמונות בגלריה.",
                        "7. ביטול העלאה" to
                            "התחרטת על העלאה? בהיסטוריה לוחצים " +
                                "\"בטל העלאה\". אחרי אישור, " +
                                "התמונות שעלו מהקובץ הזה נמחקות " +
                                "לתמיד מהשרת (גם אם הועברו לאלבום " +
                                "אחר, וגם עותקי מועדפים שלהן), מה " +
                                "שעוד מחכה בתור מוסר, ואלבומים " +
                                "שנוצרו בהעלאה נמחקים אם התרוקנו. " +
                                "הרשומה נשארת בהיסטוריה כבוטלה, " +
                                "ואפשר לשחזר את המיפוי ולהעלות שוב."
                    )
                    steps.forEach { (title, body) ->
                        Text(title, color = Coss.Txt, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(body, color = Coss.Dim, fontSize = 14.sp)
                        Spacer(Modifier.height(14.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                CossPrimaryButton("הבנתי") { onDismiss() }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZipDecisionSheet(
    title: String,
    subtitle: String,
    thumbs: List<File>,
    targets: List<EncAlbum>,
    current: ZipDecision,
    suggestedNewName: String,
    onDismiss: () -> Unit,
    onDecide: (ZipDecision) -> Unit
) {
    var newName by remember(title) {
        mutableStateOf(
            if (current.type == "new") current.albumName
            else suggestedNewName)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Coss.Card)
                    .border(1.dp, Coss.Border,
                        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Coss.Txt, fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, color = Coss.Dim, fontSize = 13.sp)
                    }
                    Box(
                        Modifier.size(38.dp).clip(CircleShape)
                            .background(Coss.Muted)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Close, "סגור", tint = Coss.Txt,
                            modifier = Modifier.size(19.dp))
                    }
                }

                if (thumbs.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth().height(172.dp)
                    ) {
                        gridItems(thumbs, key = { it.absolutePath }) { f ->
                            ZipThumb(f, Modifier.aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp)))
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text("אלבום קיים", color = Coss.Txt, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                if (targets.isEmpty()) {
                    Text("אין עדיין אלבומים. צור אלבום חדש למטה.",
                        color = Coss.Dim, fontSize = 13.sp)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        targets.forEach { album ->
                            ZipChip(
                                album.displayName.ifBlank { "אלבום" },
                                current.type == "existing" &&
                                    current.albumId == album.id
                            ) {
                                onDecide(ZipDecision(
                                    "existing", album.id, album.displayName))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text("אלבום חדש", color = Coss.Txt, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        singleLine = true,
                        placeholder = {
                            Text("שם האלבום החדש", color = Coss.Dim)
                        },
                        shape = RoundedCornerShape(Coss.RadiusSmall),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Coss.Accent,
                            unfocusedBorderColor = Coss.BorderStrong,
                            focusedContainerColor = Coss.Muted,
                            unfocusedContainerColor = Coss.Muted,
                            focusedTextColor = Coss.Txt,
                            unfocusedTextColor = Coss.Txt,
                            cursorColor = Coss.Accent),
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(
                                if (newName.isBlank()) Coss.Muted
                                else Coss.Accent)
                            .clickable(enabled = newName.isNotBlank()) {
                                onDecide(ZipDecision(
                                    "new", "", newName.trim()))
                            }
                            .padding(horizontal = 20.dp, vertical = 13.dp)
                    ) {
                        Text("צור", color = Color.White,
                            fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { onDecide(ZipDecision()) }) {
                        Text("נקה מיפוי", color = Coss.Dim)
                    }
                    TextButton(onClick = {
                        onDecide(ZipDecision("skip"))
                    }) {
                        Text("דלג על התיקייה", color = Coss.Danger)
                    }
                }
            }
        }
    }
}
