package com.rearmostp.homegallery.compose

import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Capture-time extraction shared by every upload path (2026-12-28).
 * Sorting uses taken_at when present, so a path that leaves it 0
 * scrambles the order. Fallback order per path: EXIF, media store
 * date taken, media store / file modification time, a date encoded
 * in the file name, else 0 (sorts by upload time).
 */

/** EXIF capture time in epoch millis, 0 when absent/unreadable.
 * Honours TAG_OFFSET_TIME_ORIGINAL / TAG_OFFSET_TIME when the
 * camera wrote them; otherwise parses in the device time zone,
 * as before. */
internal fun exifTakenAt(bytes: ByteArray): Long = runCatching {
    val exif = ExifInterface(ByteArrayInputStream(bytes))
    val original = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
    val raw = original ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
    if (raw.isNullOrBlank()) return@runCatching 0L
    val offset = if (original != null)
        exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
    else exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)
    val format = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
    if (!offset.isNullOrBlank()) {
        // EXIF offset looks like "+02:00"; TimeZone wants "GMT+02:00".
        format.timeZone = TimeZone.getTimeZone("GMT$offset")
    }
    format.parse(raw)?.time ?: 0L
}.getOrDefault(0L)

private val FILENAME_DATE_PATTERNS = listOf(
    // IMG-20261228-WA0001, VID-20261228-WA0001 (WhatsApp, date only)
    Regex("""(?:IMG|VID)-(\d{4})(\d{2})(\d{2})-WA"""),
    // Screenshot_20261228-101530, IMG_20261228_101530, 20261228_101530
    Regex("""(\d{4})(\d{2})(\d{2})[-_](\d{2})(\d{2})(\d{2})"""),
    // PXL_20261228_101530123 (Pixel, millis tail ignored)
    Regex("""PXL_(\d{4})(\d{2})(\d{2})_(\d{2})(\d{2})(\d{2})"""),
)

/** Capture time encoded in a file name, epoch millis in the device
 * time zone; 0 when the name carries no plausible date. */
internal fun filenameTakenAt(name: String): Long {
    for (pattern in FILENAME_DATE_PATTERNS) {
        val match = pattern.find(name) ?: continue
        val g = match.groupValues
        val text = if (g.size > 6 && g[4].isNotEmpty())
            "${g[1]}:${g[2]}:${g[3]} ${g[4]}:${g[5]}:${g[6]}"
        else "${g[1]}:${g[2]}:${g[3]} 12:00:00"
        val parsed = runCatching {
            SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
                .apply { isLenient = false }.parse(text)?.time
        }.getOrNull() ?: continue
        // Reject implausible years a random digit run could produce.
        val year = g[1].toIntOrNull() ?: continue
        if (year in 1990..2100) return parsed
    }
    return 0L
}
