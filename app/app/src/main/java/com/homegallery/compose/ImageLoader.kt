package com.rearmostp.homegallery.compose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * טעינת ממוזערות עם מטמון זיכרון + מטמון דיסק עמיד בטלפון.
 * הממוזערות בשרת immutable, אז מטמון הדיסק לא מתיישן.
 *
 * הגנת קריסה (1.3.1): שרת שלא מצליח לייצר ממוזערת (למשל HEIC בלי
 * תמיכת HEIF ב-Pillow) החזיר בעבר את המקור המלא, והאפליקציה פענחה
 * אותו ל-bitmap מלא בגריד — כמה כאלה במקביל = OutOfMemoryError,
 * שהוא Error ולא Exception, אז ה-catch הישן לא תפס אותו והאפליקציה
 * קרסה, גם בכל פתיחה מחדש מהמטמון. עכשיו הפענוח תמיד בדגימה
 * (inSampleSize) לגודל היעד של ה-URL, וכל כשל — כולל OOM — מחזיר
 * null ומציג placeholder במקום להפיל את האפליקציה.
 */
object ImageLoader {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024 / 6).toInt()
    private val mem = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val gate = Semaphore(6)

    /** תקרה לתשובת ממוזערת; מקור מלא שחזר בטעות לא נכנס לזיכרון/מטמון. */
    private const val MAX_THUMB_BYTES = 32 * 1024 * 1024

    /** תקרה לפיקסלים אחרי דגימה (צופה 1600 + זום), ~24MB ל-bitmap. */
    private const val MAX_PIXELS = 6_000_000L

    @Volatile
    private var cacheDir: File? = null

    fun init(context: Context) {
        cacheDir = File(context.filesDir, "thumbs").apply { mkdirs() }
    }

    private fun diskFile(url: String): File? {
        val dir = cacheDir ?: return null
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, hash)
    }

    /** רוחב היעד מה-URL (?w=200/800/1600); ברירת מחדל שמרנית. */
    private fun targetWidth(url: String): Int {
        val w = Regex("""[?&]w=(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull()
        return (w ?: 800).coerceIn(200, 1600)
    }

    /**
     * פענוח בדגימה: קודם גבולות בלבד, אז inSampleSize בחזקת 2 כך
     * שהצד הארוך לא עובר פי שניים מרוחב היעד, ובסוף הקטנה מדויקת
     * אם עדיין מעל תקרת הפיקסלים. מחזיר null על כל כשל, כולל OOM.
     */
    /** חתימת HEIF/HEIC: ftyp עם brand של heic/heix/mif1 וכו'. */
    private fun isHeif(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        if (String(bytes, 4, 4, Charsets.US_ASCII) != "ftyp") return false
        val brand = String(bytes, 8, 4, Charsets.US_ASCII)
        return brand in setOf("heic", "heix", "hevc", "hevx", "mif1", "mif2", "heim", "heis")
    }

    private fun decodeSampled(bytes: ByteArray, target: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            // inSampleSize לא תמיד מכובד בפענוח HEIF באנדרואיד; מקור
            // HEIC ענק (למשל 123MP) לא מפוענח בכלל — placeholder,
            // והקורא מוחק מהמטמון ומושך ממוזערת אמיתית מהשרת.
            if (isHeif(bytes) &&
                bounds.outWidth.toLong() * bounds.outHeight > 20_000_000L
            ) return null
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / (sample * 2) > target * 2 && sample < 64) sample *= 2
            // גם תקרת פיקסלים: תמונה ריבועית ענקית לא תיכנס שלמה.
            while (sample < 64 &&
                (bounds.outWidth / sample).toLong() * (bounds.outHeight / sample) > MAX_PIXELS * 4
            ) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: return null
            val pixels = bmp.width.toLong() * bmp.height
            if (pixels > MAX_PIXELS) {
                val scale = kotlin.math.sqrt(MAX_PIXELS.toDouble() / pixels)
                val nw = maxOf(1, (bmp.width * scale).toInt())
                val nh = maxOf(1, (bmp.height * scale).toInt())
                val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
                if (scaled !== bmp) bmp.recycle()
                bmp = scaled
            }
            bmp
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // כולל OutOfMemoryError: placeholder עדיף על קריסה.
            null
        }
    }

    private fun readLimited(input: InputStream, max: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun putMem(url: String, bmp: Bitmap) {
        // bitmap בודד לא ימלא יותר מחצי מטמון הזיכרון.
        if (bmp.byteCount / 1024 < maxKb / 2) {
            try {
                mem.put(url, bmp)
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun load(url: String): Bitmap? {
        mem.get(url)?.let { return it }
        return try {
            withContext(Dispatchers.IO) {
                mem.get(url)?.let { return@withContext it }
                val target = targetWidth(url)
                val file = diskFile(url)
                if (file != null && file.exists() && file.length() > 0) {
                    // מטמון ישן יכול להכיל מקור מלא (HEIC); הדגימה
                    // מטפלת בו, וכשל פענוח מוחק אותו במקום לקרוס שוב.
                    val cached = try {
                        if (file.length() <= MAX_THUMB_BYTES) file.readBytes() else null
                    } catch (_: Throwable) {
                        null
                    }
                    val bmp = cached?.let { decodeSampled(it, target) }
                    if (bmp != null) {
                        putMem(url, bmp)
                        return@withContext bmp
                    }
                    try {
                        file.delete()
                    } catch (_: Throwable) {
                    }
                }
                gate.withPermit {
                    mem.get(url)?.let { return@withPermit it }
                    try {
                        // דרך הצומת המוטמע כשהוא מחובר; null = fallback למכשיר.
                        // כשל דרך הצומת לא נופל למכשיר (זהות אחרת בשרת).
                        val bytes = GalleryTsnet.httpBytes(
                            url, mapOf("X-Client" to "gallery")
                        ) ?: run {
                            val c = URL(url).openConnection() as HttpURLConnection
                            c.connectTimeout = 8000
                            c.readTimeout = 30000
                            c.setRequestProperty("X-Client", "gallery")
                            if (c.responseCode !in 200..299) {
                                c.disconnect()
                                return@withPermit null
                            }
                            val b = c.inputStream.use { readLimited(it, MAX_THUMB_BYTES) }
                            c.disconnect()
                            b ?: return@withPermit null
                        }
                        if (bytes.size > MAX_THUMB_BYTES) return@withPermit null
                        val bmp = decodeSampled(bytes, target)
                            ?: return@withPermit null
                        // למטמון הדיסק נכנס רק מה שהתפענח בהצלחה.
                        if (file != null) {
                            try {
                                val tmp = File(file.parentFile, file.name + ".tmp")
                                tmp.writeBytes(bytes)
                                tmp.renameTo(file)
                            } catch (_: Throwable) {
                            }
                        }
                        putMem(url, bmp)
                        bmp
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    fun cacheSizeBytes(): Long =
        cacheDir?.listFiles()?.sumOf { it.length() } ?: 0L

    fun clearCache() {
        mem.evictAll()
        cacheDir?.listFiles()?.forEach { it.delete() }
    }
}
