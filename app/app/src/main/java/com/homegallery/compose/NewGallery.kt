package com.rearmostp.homegallery.compose

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Log
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.Cached
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset as UiOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * ממשק האבטיפוס על השרת החדש (שלב ראשון, 2026-12-23).
 * המשתמש רואה סיסמה אחת, אלבומים, פרטי רק בתפריט ומועדפים
 * כאלבום. בלי ביומטרי לעת עתה ובלי מונחי מנגנון בממשק.
 */

private val NB = Color.Black
private val NCard = Color(0xFF1C1C1F)
private val NGlass = Color(0xC7212121)
private val NBubble = Color(0xB85C5C5F)
private val NTxt = Color(0xFFF5F5F7)
private val NDim = Color(0xFFA7A7AD)
private val NAccent = Color(0xFF3E8BFF)
private val NDanger = Color(0xFFFF6B6B)
private val NHeart = Color(0xFFFF5B7F)

private data class PhotoItem(val file: EncFile, val album: EncAlbum)

/**
 * מטמון ממוזערות מפוענחות: זיכרון + דיסק לכל הגדלים
 * (thumb200/800/1600), אבל לעולם לא לאלבום הפרטי בדיסק.
 * בדיסק הממוזערות מוצפנות AES-GCM במפתח Android Keystore של
 * המכשיר (2026-12-26), לא כתמונות רגילות: חילוץ נתוני האפליקציה
 * לא נותן תמונות קריאות. שם קובץ: <file-id>-<kind>.enc; קבצי
 * .jpg ישנים מהפורמט הלא־מוצפן נמחקים בגישה/בנעילה ונטענים
 * מחדש מהשרת. תקרה ~500MB, פינוי הישנים ביותר לפי זמן גישה.
 */
private object EncThumbCache {
    private const val MAX_DISK_BYTES = 500L * 1024 * 1024
    private const val MAX_MEMORY_ENTRIES = 240
    private const val KEYSTORE_ALIAS = "home-gallery-thumb-cache"

    // תקרה לפי בתים, לא רק מספר תמונות (2026-12-26): thumb1600
    // בודד יכול להיות כמה MB, ו-240 כאלה מפילים את הזיכרון.
    // שמינית מה-heap, בין 32MB ל-96MB, כמו סדר הגודל של
    // ImageLoader הישן שכבר מוגבל לפי בתים.
    private val maxMemoryBytes: Long =
        (Runtime.getRuntime().maxMemory() / 8)
            .coerceIn(32L * 1024 * 1024, 96L * 1024 * 1024)

    // LRU בזיכרון, מוגבל בבתים ובמספר רשומות.
    val memory: MutableMap<String, Bitmap> =
        object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
            private fun totalBytes(): Long =
                values.sumOf { it.byteCount.toLong() }

            override fun put(key: String, value: Bitmap): Bitmap? {
                val previous = super.put(key, value)
                // פינוי עד התקרה; תמונה בודדת גדולה מהתקרה כולה
                // לא נשארת במטמון.
                while (isNotEmpty() &&
                    (totalBytes() > maxMemoryBytes ||
                        size > MAX_MEMORY_ENTRIES)
                ) {
                    val eldest = entries.firstOrNull() ?: break
                    remove(eldest.key)
                    if (eldest.key == key) break
                }
                return previous
            }
        }

    private var writesSinceEvictCheck = 0

    /** עולה כשממוזערת הוחלפה (תיקון EXIF) כדי שהממשק יטען מחדש. */
    var version by mutableIntStateOf(0)

    fun dir(ctx: android.content.Context) =
        File(ctx.filesDir, "enc-thumb-cache").apply { mkdirs() }

    fun clearDisk(ctx: android.content.Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
    }

    /** מחיקת ממוזערות .jpg ישנות שלא הוצפנו (לפני 2026-12-26). */
    fun clearLegacyPlaintext(ctx: android.content.Context) {
        dir(ctx).listFiles()
            ?.filter { it.name.endsWith(".jpg") }
            ?.forEach { it.delete() }
    }

    // מפתח AES ב-Android Keystore; לא יוצא מהמכשיר. בלי המכשיר
    // קבצי המטמון חסרי ערך, כמו עטיפות הגיבוי האוטומטי.
    @Synchronized
    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
            .apply { load(null) }
        (ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or
                    KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(
                    KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** IV (12 בתים) + ciphertext, כמו שאר העטיפות באפליקציה. */
    private fun encryptForDisk(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decryptFromDisk(stored: ByteArray): ByteArray? =
        runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE, keystoreKey(),
                GCMParameterSpec(128, stored.copyOfRange(0, 12)))
            cipher.doFinal(stored.copyOfRange(12, stored.size))
        }.getOrNull()

    fun size(ctx: android.content.Context): Long =
        dir(ctx).listFiles()?.sumOf { it.length() } ?: 0

    private fun diskFile(
        ctx: android.content.Context, fileId: String, kind: String
    ): File = File(dir(ctx), "$fileId-$kind.enc")

    /** מחיקת כל הגדלים מהדיסק+זיכרון (מעבר לפרטי / מחיקה סופית). */
    fun evict(ctx: android.content.Context, fileId: String) {
        synchronized(memory) {
            memory.keys.filter { it.startsWith("$fileId-") }
                .forEach { memory.remove(it) }
        }
        dir(ctx).listFiles()
            ?.filter { it.name == "$fileId.jpg" ||
                it.name.startsWith("$fileId-thumb") }
            ?.forEach { it.delete() }
    }

    /** אחרי copy: הממוזערות זהות, רק ה-id חדש — לא מורידים שוב. */
    fun rename(ctx: android.content.Context, oldId: String, newId: String) {
        if (oldId == newId) return
        synchronized(memory) {
            val keys = memory.keys.filter { it.startsWith("$oldId-") }
            for (k in keys) {
                val bmp = memory.remove(k) ?: continue
                memory["$newId-" + k.removePrefix("$oldId-")] = bmp
            }
        }
        for (kind in listOf("thumb200", "thumb800", "thumb1600")) {
            // הקובץ המוצפן מועתק כמו שהוא; .jpg ישן לא מועתק.
            val from = diskFile(ctx, oldId, kind)
            val to = File(dir(ctx), "$newId-$kind.enc")
            if (from.exists() && !to.exists()) {
                runCatching { from.copyTo(to) }
            }
            File(dir(ctx), "$oldId-$kind.jpg").delete()
        }
        File(dir(ctx), "$oldId.jpg").delete()
    }

    private fun evictOldestIfNeeded(ctx: android.content.Context) {
        val files = dir(ctx).listFiles()?.toMutableList() ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        files.sortBy { it.lastModified() }
        for (f in files) {
            if (total <= MAX_DISK_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    /** רק מהמטמון (זיכרון/דיסק), בלי רשת — ל-placeholder בצופה. */
    suspend fun cached(
        ctx: android.content.Context, item: PhotoItem, kind: String
    ): Bitmap? {
        val cacheKey = "${item.file.id}-$kind"
        synchronized(memory) { memory[cacheKey] }?.let { return it }
        if (item.album.kind == "private") return null
        return withContext(Dispatchers.IO) {
            // .jpg ישן לא נקרא יותר; נמחק ויורד מחדש מוצפן.
            File(dir(ctx), "${item.file.id}-$kind.jpg").delete()
            if (kind == "thumb200") {
                File(dir(ctx), "${item.file.id}.jpg").delete()
            }
            val f = diskFile(ctx, item.file.id, kind)
            if (!f.exists()) null
            else {
                val plain = runCatching { f.readBytes() }
                    .getOrNull()?.let { decryptFromDisk(it) }
                if (plain == null) {
                    // מפתח הוחלף/קובץ פגום: מוחקים ומורידים מחדש.
                    f.delete()
                    null
                } else {
                    BitmapFactory.decodeByteArray(
                        plain, 0, plain.size)?.also {
                        f.setLastModified(System.currentTimeMillis())
                        synchronized(memory) { memory[cacheKey] = it }
                    }
                }
            }
        }
    }

    /** מטמון, ואם אין — הורדה ופענוח, ושמירה לדיסק (לא פרטי). */
    suspend fun load(
        ctx: android.content.Context, item: PhotoItem, kind: String
    ): Bitmap? {
        cached(ctx, item, kind)?.let { return it }
        val albumKey = EncryptedSession.albumKeys[item.album.id]
            ?: return null
        val cacheKey = "${item.file.id}-$kind"
        return runCatching {
            val plain = EncryptedApi.downloadDecrypted(
                ctx, item.file, albumKey, kind)
            if (item.album.kind != "private") {
                // כתיבת המטמון מופרדת מההצגה: כשל הצפנה/דיסק
                // לא מסתיר ממוזערת שהורדה ופוענחה בהצלחה.
                runCatching {
                    withContext(Dispatchers.IO) {
                        // כתיבה אטומית: קובץ זמני ואז החלפת שם,
                        // כדי שקריאה במקביל לא תראה .enc חלקי,
                        // תיכשל בפענוח ותמחק אותו.
                        val target = diskFile(ctx, item.file.id, kind)
                        val tmp = File(
                            dir(ctx),
                            "${item.file.id}-$kind.enc.tmp-" +
                                System.nanoTime())
                        try {
                            tmp.writeBytes(encryptForDisk(plain))
                            if (!tmp.renameTo(target)) {
                                // rename מעל קובץ קיים עלול להיכשל
                                // בחלק מהמערכות; אז מחליפים ידנית.
                                target.delete()
                                if (!tmp.renameTo(target)) {
                                    tmp.copyTo(target, overwrite = true)
                                }
                            }
                        } finally {
                            tmp.delete()
                        }
                        // בדיקת תקרה לא בכל כתיבה: סריקת תיקייה
                        // גדולה יקרה, אז כל 50 כתיבות ובסוף prefetch.
                        if (++writesSinceEvictCheck >= 50) {
                            writesSinceEvictCheck = 0
                            evictOldestIfNeeded(ctx)
                        }
                    }
                }
            }
            withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(plain, 0, plain.size)
            }
        }.getOrNull()?.also {
            synchronized(memory) { memory[cacheKey] = it }
        }
    }

    suspend fun trimDisk(ctx: android.content.Context) =
        withContext(Dispatchers.IO) { evictOldestIfNeeded(ctx) }
}

/** Prefetch ממוזערות ברקע, מקביליות 4, בלי לחסום את הגריד. */
private suspend fun prefetchThumbs(
    ctx: android.content.Context, items: List<PhotoItem>, kind: String
) {
    if (items.isEmpty()) return
    val semaphore = kotlinx.coroutines.sync.Semaphore(4)
    coroutineScope {
        items.map { item ->
            async {
                semaphore.withPermit {
                    runCatching { EncThumbCache.load(ctx, item, kind) }
                }
            }
        }.awaitAll()
    }
    EncThumbCache.trimDisk(ctx)
}

private fun nDateLabel(timeMs: Long): String {
    if (timeMs <= 0) return "ללא תאריך"
    val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
    val now = Calendar.getInstance()
    fun day(c: Calendar) = Calendar.getInstance().apply {
        set(c.get(Calendar.YEAR), c.get(Calendar.MONTH),
            c.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val diff = ((day(now) - day(cal)) / 86400000L).toInt()
    if (diff == 0) return "היום"
    if (diff == 1) return "אתמול"
    val months = listOf("בינואר","בפברואר","במרץ","באפריל","במאי","ביוני",
        "ביולי","באוגוסט","בספטמבר","באוקטובר","בנובמבר","בדצמבר")
    val base = "${cal.get(Calendar.DAY_OF_MONTH)} ${months[cal.get(Calendar.MONTH)]}"
    return if (cal.get(Calendar.YEAR) != now.get(Calendar.YEAR))
        "$base ${cal.get(Calendar.YEAR)}" else base
}

@Composable
private fun EncImage(
    item: PhotoItem, kind: String = "thumb200",
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val cacheKey = "${item.file.id}-$kind"
    val cacheVersion = EncThumbCache.version
    val bitmap by produceState<Bitmap?>(
        synchronized(EncThumbCache.memory) { EncThumbCache.memory[cacheKey] },
        cacheKey, cacheVersion
    ) {
        if (value == null) value = EncThumbCache.load(context, item, kind)
    }
    // בצופה (thumb1600) ובגריד צפוף (thumb800): ממוזערת קטנה שכבר
    // במטמון מוצגת מיד כ-placeholder מתחת, עד שהגדולה מגיעה.
    val placeholderKind = when (kind) {
        "thumb1600" -> "thumb800"
        "thumb800" -> "thumb200"
        else -> null
    }
    val placeholder by produceState<Bitmap?>(
        placeholderKind?.let {
            synchronized(EncThumbCache.memory) {
                EncThumbCache.memory["${item.file.id}-$it"]
            }
        },
        cacheKey, cacheVersion
    ) {
        if (value == null && placeholderKind != null) {
            value = EncThumbCache.cached(context, item, placeholderKind)
                ?: if (placeholderKind == "thumb800") {
                    EncThumbCache.cached(context, item, "thumb200")
                } else null
        }
    }
    Box(modifier.background(NCard), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        val ph = placeholder
        // fade עדין כשהתמונה מגיעה (1.21.3): ה-placeholder נשאר מתחת
        // עד שגמר ה-fade, בלי pop חד.
        val imgAlpha by animateFloatAsState(
            if (bmp != null) 1f else 0f,
            tween(160, easing = FastOutSlowInEasing), label = "thumb")
        if (ph != null && (bmp == null || imgAlpha < 1f)) {
            Image(ph.asImageBitmap(), null,
                contentScale = contentScale, modifier = Modifier.fillMaxSize())
        }
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
                    .graphicsLayer { alpha = imgAlpha })
        } else if (ph == null) {
            Icon(Icons.Outlined.Image, null, tint = Color(0xFF55565C),
                modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun NGlassButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(Color(0xB826262A))
            .border(1.dp, Color(0x14FFFFFF), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = NTxt, modifier = Modifier.size(21.dp)) }
}

@Composable
internal fun NField(
    value: String, onChange: (String) -> Unit, label: String,
    password: Boolean = false
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label, color = NDim) }, singleLine = true,
        // סיסמת גלריה וסיסמת אלבום פרטי: מקלדת מספרים בלבד.
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.NumberPassword
            else KeyboardType.Text),
        visualTransformation = if (password) PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,
        shape = RoundedCornerShape(Coss.RadiusSmall),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = NAccent,
            unfocusedBorderColor = Coss.BorderStrong,
            focusedContainerColor = Coss.Muted,
            unfocusedContainerColor = Coss.Muted,
            focusedTextColor = NTxt, unfocusedTextColor = NTxt,
            cursorColor = NAccent),
        modifier = Modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NPhotoGrid(
    items: List<PhotoItem>, cols: Int, grouped: Boolean,
    state: LazyGridState,
    selected: Set<String>, favoriteIds: Set<String>,
    header: (@Composable () -> Unit)? = null,
    onCols: (Int) -> Unit,
    onTap: (PhotoItem, Int) -> Unit,
    onLong: (PhotoItem) -> Unit
) {
    val colsState = rememberUpdatedState(cols)
    val haptic = LocalHapticFeedback.current
    val gridContext = LocalContext.current
    // Prefetch ראשונות/הבאות ברקע (מקביליות 4 בתוך prefetchThumbs),
    // כדי שהגלילה לא תחכה לרשת על כל תא.
    LaunchedEffect(items, cols) {
        prefetchThumbs(
            gridContext, items.take(60),
            if (cols <= 3) "thumb800" else "thumb200")
    }
    val entries = remember(items, grouped) {
        val out = mutableListOf<Pair<String?, Int>>()
        var last: String? = null
        items.forEachIndexed { i, item ->
            if (grouped) {
                val label = nDateLabel(item.file.sortTime)
                if (label != last) { last = label; out.add(label to -1) }
            }
            out.add(null to i)
        }
        out
    }
    LazyVerticalGrid(
        state = state,
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    var startDist = 0f
                    var startCols = colsState.value
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val d = (pressed[0].position -
                                pressed[1].position).getDistance()
                            if (startDist == 0f) {
                                startDist = d; startCols = colsState.value
                            } else if (d > 0f) {
                                val ratio = d / startDist
                                val delta = when {
                                    ratio < 0.72f -> 2; ratio < 0.88f -> 1
                                    ratio > 1.38f -> -2; ratio > 1.14f -> -1
                                    else -> 0
                                }
                                val target = (startCols + delta).coerceIn(2, 7)
                                if (target != colsState.value) {
                                    onCols(target)
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove)
                                    startDist = d; startCols = target
                                }
                            }
                            event.changes.forEach {
                                if (it.positionChanged()) it.consume()
                            }
                        } else startDist = 0f
                    }
                }
            }
    ) {
        if (header != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") { header() }
        }
        items(entries,
            key = { (label, i) -> label?.let { "h:$it" } ?: "p:${items[i].file.id}" },
            span = { (label, _) ->
                if (label != null) GridItemSpan(maxLineSpan) else GridItemSpan(1)
            }
        ) { (label, i) ->
            if (label != null) {
                Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFE8E8EA),
                    modifier = Modifier.padding(
                        start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp))
            } else {
                val item = items[i]
                val isSel = item.file.id in selected
                val scale by animateFloatAsState(
                    if (isSel) 0.86f else 1f,
                    spring(dampingRatio = 0.8f), label = "cell")
                Box(Modifier.aspectRatio(1f).combinedClickable(
                    onClick = { onTap(item, i) },
                    onLongClick = { onLong(item) }
                )) {
                    Box(Modifier.fillMaxSize()
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(RoundedCornerShape(if (isSel) 14.dp else 0.dp))) {
                        EncImage(item, if (cols <= 3) "thumb800" else "thumb200",
                            Modifier.fillMaxSize())
                    }
                    if (item.file.id in favoriteIds ||
                        item.album.kind == "favorites") {
                        Icon(Icons.Filled.Favorite, "מועדף", tint = Color.White,
                            modifier = Modifier.align(Alignment.BottomStart)
                                .padding(5.dp).size(16.dp))
                    }
                    if (selected.isNotEmpty()) {
                        Box(Modifier.align(Alignment.TopStart).padding(6.dp)
                            .size(24.dp).clip(CircleShape)
                            .background(if (isSel) NAccent else Color(0x66000000))
                            .border(2.dp, if (isSel) NAccent else Color.White,
                                CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (isSel) Icon(Icons.Filled.Check, null,
                                tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NZoomPage(item: PhotoItem, onTap: () -> Unit,
                      onScale: (Float) -> Unit) {
    val scope = rememberCoroutineScope()
    val scale = remember(item.file.id) { Animatable(1f) }
    val offset = remember(item.file.id) {
        Animatable(UiOffset.Zero, UiOffset.VectorConverter)
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun clamp(o: UiOffset, s: Float): UiOffset {
        if (s <= 1f || size == IntSize.Zero) return UiOffset.Zero
        val mx = size.width * (s - 1f) / 2f
        val my = size.height * (s - 1f) / 2f
        return UiOffset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it }
        .pointerInput(item.file.id) {
            awaitPointerEventScope {
                var prevDist = 0f; var prevCentroid = UiOffset.Zero
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val pressed = event.changes.filter { it.pressed }
                    when {
                        pressed.size >= 2 -> {
                            val dist = (pressed[0].position -
                                pressed[1].position).getDistance()
                            val centroid =
                                (pressed[0].position + pressed[1].position) / 2f
                            if (prevDist > 0f && dist > 0f) {
                                val ns = (scale.value * dist / prevDist)
                                    .coerceIn(1f, 4f)
                                scope.launch {
                                    scale.snapTo(ns)
                                    offset.snapTo(clamp(
                                        offset.value + (centroid - prevCentroid), ns))
                                }
                                onScale(ns)
                            }
                            prevDist = dist; prevCentroid = centroid
                            event.changes.forEach {
                                if (it.positionChanged()) it.consume()
                            }
                        }
                        pressed.size == 1 && scale.value > 1.01f -> {
                            val c = pressed[0]
                            if (c.positionChanged()) {
                                val delta = c.position - c.previousPosition
                                scope.launch {
                                    offset.snapTo(clamp(
                                        offset.value + delta, scale.value))
                                }
                                c.consume()
                            }
                            prevDist = 0f
                        }
                        else -> prevDist = 0f
                    }
                }
            }
        }
        .pointerInput(item.file.id) {
            detectTapGestures(onTap = { onTap() }, onDoubleTap = {
                scope.launch {
                    if (scale.value > 1.01f) {
                        launch { scale.animateTo(1f, tween(280)) }
                        launch { offset.animateTo(UiOffset.Zero, tween(280)) }
                        onScale(1f)
                    } else {
                        scale.animateTo(2.2f, tween(300)); onScale(2.2f)
                    }
                }
            })
        },
        contentAlignment = Alignment.Center
    ) {
        EncImage(item, "thumb1600",
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale.value; scaleY = scale.value
                translationX = offset.value.x; translationY = offset.value.y
            }, contentScale = ContentScale.Fit)
    }
}

@Composable
private fun NViewer(
    items: List<PhotoItem>, initial: Int, inTrash: Boolean,
    myId: String?,
    isFavorite: (PhotoItem) -> Boolean,
    onClose: () -> Unit,
    onFavorite: (PhotoItem) -> Unit,
    onPrivate: (PhotoItem) -> Unit,
    onTrash: (PhotoItem) -> Unit,
    onRestore: (PhotoItem) -> Unit,
    onPermanent: (PhotoItem) -> Unit,
    onDownload: (PhotoItem) -> Unit
) {
    val pager = rememberPagerState(
        initialPage = initial.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
        pageCount = { items.size })
    var chrome by remember { mutableStateOf(true) }
    var scale by remember { mutableStateOf(1f) }
    var menu by remember { mutableStateOf(false) }
    val viewerContext = LocalContext.current
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { scale = 1f }
    }
    // Prefetch thumb1600 של הנוכחית והשכנות, שהחלקה תהיה מיידית.
    LaunchedEffect(pager.currentPage, items) {
        val around = listOf(
            pager.currentPage, pager.currentPage + 1,
            pager.currentPage - 1, pager.currentPage + 2
        ).mapNotNull { items.getOrNull(it) }
        prefetchThumbs(viewerContext, around, "thumb1600")
    }
    val current = items.getOrNull(pager.currentPage)
    Box(Modifier.fillMaxSize().background(NB)) {
        HorizontalPager(state = pager, userScrollEnabled = scale <= 1.01f,
            beyondViewportPageCount = 1, modifier = Modifier.fillMaxSize()
        ) { page ->
            items.getOrNull(page)?.let { item ->
                NZoomPage(item, onTap = { chrome = !chrome },
                    onScale = { if (page == pager.currentPage) scale = it })
            }
        }
        AnimatedVisibility(chrome && current != null,
            enter = fadeIn(tween(220)), exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter)) {
            Box(Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(
                    listOf(Color(0xB3000000), Color.Transparent)))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(14.dp)) {
                NGlassButton(Icons.Outlined.ChevronRight, "חזרה", onClose)
                Text(current?.let { nDateLabel(it.file.sortTime) } ?: "",
                    color = NTxt, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.Center))
                Box(Modifier.align(Alignment.TopEnd)) {
                    NGlassButton(Icons.Outlined.MoreVert, "פעולות") { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false },
                        containerColor = Color(0xF21F1F23),
                        shape = RoundedCornerShape(Coss.RadiusSmall),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, Coss.Border)) {
                        val item = current
                        if (item != null) {
                            if (inTrash) {
                                DropdownMenuItem(
                                    text = { Text("שחזר מהסל", color = NTxt) },
                                    onClick = { menu = false; onRestore(item) })
                                DropdownMenuItem(
                                    text = { Text("מחק סופית", color = NDanger) },
                                    onClick = { menu = false; onPermanent(item) })
                            } else {
                                val isOwner = item.album.ownerId == myId
                                if (item.album.canDownload ||
                                    item.album.kind == "favorites" ||
                                    isFavorite(item)) {
                                    DropdownMenuItem(text = {
                                        Text(if (isFavorite(item) ||
                                            item.album.kind == "favorites")
                                            "הסר ממועדפים" else "הוסף למועדפים",
                                            color = NTxt)
                                    }, onClick = {
                                        menu = false; onFavorite(item)
                                    })
                                }
                                if (isOwner) {
                                    DropdownMenuItem(text = {
                                        Text(if (item.album.kind == "private")
                                            "הוצא מהאלבום הפרטי"
                                            else "העבר לאלבום הפרטי",
                                            color = NTxt)
                                    }, onClick = {
                                        menu = false; onPrivate(item)
                                    })
                                }
                                if (item.album.canDownload) {
                                    DropdownMenuItem(
                                        text = {
                                            Text("הורד לטלפון", color = NTxt)
                                        },
                                        onClick = {
                                            menu = false; onDownload(item)
                                        })
                                }
                                if (isOwner) {
                                    DropdownMenuItem(text = {
                                        Text("העבר לסל המיחזור",
                                            color = NDanger)
                                    }, onClick = {
                                        menu = false; onTrash(item)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private enum class NTab { Photos, Albums }

/**
 * הגדרות כמו סמסונג (1.15.0, עיצוב 1.16.0): חלון ראשי אחד, וממנו חלון
 * נפרד לכל הגדרה. חיבור ביחד בחלון אחד, שינוי/שחזור סיסמה
 * ביחד בחלון אחד, והעלאת קבצים מרובים נפתחת מההגדרות.
 */
private enum class SettingsPage(val title: String) {
    Main("הגדרות"),
    Account("חשבון"),
    Password("סיסמה ושחזור"),
    Display("תצוגה"),
    Connection("שרת וחיבור"),
    Backup("גיבוי ושחזור"),
    Cache("מטמון"),
    About("אודות")
}

/**
 * שורת ניווט בחלון ההגדרות הראשי כמו סמסונג (1.16.0):
 * שם עם אייקון חמוד בעיגול צבעוני בצד ימין (תחילת RTL),
 * פאנל קטן וקומפקטי, בלי תיאור ובלי חץ.
 * 1.17.0: פאנלים קטנים ב-15% ובלי מסגרת עדינה סביבם.
 */
@Composable
private fun SettingsNavRow(
    icon: ImageVector, iconBg: Color, title: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = Color.White,
                modifier = Modifier.size(18.dp))
        }
        Text(title, color = NTxt, fontSize = 16.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f))
    }
}

/** כרטיס קטן של קבוצת שורות ניווט, כמו אשכולות הגדרות סמסונג. */
@Composable
private fun SettingsCluster(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF17171A))
            .padding(vertical = 3.dp)
    ) { content() }
}

/**
 * כרטיס חשבון גדול בראש ההגדרות, כמו סמסונג: מקום לתמונת
 * פרופיל בעתיד (כרגע אין תמונה, רק מקום ריק עם אייקון),
 * שם המשתמש, ולחיצה נכנסת לפרטי החשבון.
 */
@Composable
private fun SettingsAccountHeader(name: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = 7.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF17171A))
            .clickable { onClick() }
            .padding(horizontal = 15.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = NTxt, fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("חשבון גלריה", color = NDim, fontSize = 13.5.sp,
                modifier = Modifier.padding(top = 3.dp))
        }
        // מקום לתמונת פרופיל בעתיד; כרגע ריק בכוונה.
        Box(
            Modifier.size(54.dp).clip(CircleShape)
                .background(Color(0xFF26262B)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Person, "תמונת פרופיל",
                tint = NDim, modifier = Modifier.size(29.dp))
        }
    }
}

/** גרסת האפליקציה כפי שהיא מותקנת בפועל (versionName מהחבילה),
 *  כדי שהממשק לא יציג מספר ישן שנכתב קשיח בקוד. */
internal fun appVersionName(context: android.content.Context): String =
    try {
        context.packageManager
            .getPackageInfo(context.packageName, 0).versionName ?: "—"
    } catch (e: Exception) {
        "—"
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NewGalleryApp(onSignOut: () -> Unit, initialMasterKey: ByteArray? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val prefs = remember {
        context.getSharedPreferences("gallery", android.content.Context.MODE_PRIVATE)
    }
    val info = remember { Account.info(context) }
    var unlocked by remember { mutableStateOf(initialMasterKey != null) }
    var password by remember { mutableStateOf("") }
    // שגיאת סיסמה במסך הנעילה: מוצגת מתחת לשדה, לא בטוסט
    // בתחתית שהמקלדת מסתירה.
    var unlockError by remember { mutableStateOf<String?>(null) }
    var recoveryOpen by remember { mutableStateOf(false) }
    var albums by remember { mutableStateOf<List<EncAlbum>>(emptyList()) }
    var filesByAlbum by remember {
        mutableStateOf<Map<String, List<EncFile>>>(emptyMap())
    }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(NTab.Photos) }
    var openAlbumId by remember { mutableStateOf<String?>(null) }
    var privateOpen by remember { mutableStateOf(false) }
    var trashMode by remember { mutableStateOf<String?>(null) } // general|private
    var trashItems by remember { mutableStateOf<List<PhotoItem>>(emptyList()) }
    var settingsOpen by remember { mutableStateOf(false) }
    var settingsPage by remember { mutableStateOf(SettingsPage.Main) }
    var zipMappingOpen by remember { mutableStateOf(false) }
    var manageId by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var privateDialog by remember { mutableStateOf(false) }
    var pendingPrivateItems by remember {
        mutableStateOf<List<PhotoItem>>(emptyList())
    }
    var newAlbumOpen by remember { mutableStateOf(false) }
    // קטגוריות אלבומים (1.21.0): נשמרות מקומית בלבד, ממופה לפי
    // album id. ברירת מחדל (main/favorites/private) לא משויכות.
    var categories by remember {
        mutableStateOf(AlbumCategoryStore.loadCategories(context))
    }
    var albumCategory by remember {
        mutableStateOf(AlbumCategoryStore.loadAssignments(context))
    }
    var activeCategory by remember { mutableStateOf<String?>(null) }
    var categoryDialogAlbum by remember {
        mutableStateOf<EncAlbum?>(null)
    }
    var newCategoryOpen by remember { mutableStateOf(false) }
    var categoryAfterCreate by remember { mutableStateOf(false) }
    var renameCategory by remember {
        mutableStateOf<AlbumCategory?>(null)
    }
    var deleteCategory by remember {
        mutableStateOf<AlbumCategory?>(null)
    }
    var chipMenu by remember { mutableStateOf<AlbumCategory?>(null) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var viewerItems by remember { mutableStateOf<List<PhotoItem>>(emptyList()) }
    var viewerIndex by remember { mutableIntStateOf(0) }
    var viewerOpen by remember { mutableStateOf(false) }
    var cols by remember {
        mutableIntStateOf(prefs.getInt("cols", 4).coerceIn(2, 7))
    }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var confirmEmptyTrash by remember { mutableStateOf(false) }

    fun showToast(msg: String) { toast = msg }
    // ממוזערות .jpg ישנות שלא הוצפנו נמחקות כבר בהפעלה, לא רק
    // בגישה/בנעילה: עד אז הן תמונות קריאות על הדיסק.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { EncThumbCache.clearLegacyPlaintext(context) }
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) { delay(2400); toast = null }
    }
    // מטמון רשימה מתעדכן על כל שינוי מצב (כולל אופטימי); פרטי
    // מסונן בתוך GalleryListCache.save עצמו.
    LaunchedEffect(albums, filesByAlbum, unlocked) {
        if (unlocked && albums.isNotEmpty()) {
            runCatching {
                GalleryListCache.save(context, albums, filesByAlbum)
            }
        }
    }
    fun setCols(c: Int) {
        cols = c.coerceIn(2, 7); prefs.edit().putInt("cols", cols).apply()
    }

    // ---- פעולות קטגוריות (מקומי בלבד, בלי רשת) ----

    /** שיוך אלבום לקטגוריה; null מסיר את השיוך. נשמר מיד. */
    fun assignAlbumCategory(albumId: String, categoryId: String?) {
        val next = albumCategory.toMutableMap()
        if (categoryId == null) next.remove(albumId)
        else next[albumId] = categoryId
        albumCategory = next
        AlbumCategoryStore.saveAssignments(context, next)
    }

    /** יצירת קטגוריה חדשה; null אם השם ריק או כבר קיים. */
    fun createCategory(name: String): AlbumCategory? {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return null
        if (categories.any {
                it.name.equals(trimmed, ignoreCase = true) }) {
            showToast("כבר יש קטגוריה בשם הזה")
            return null
        }
        val cat = AlbumCategoryStore.newCategory(trimmed)
        categories = categories + cat
        AlbumCategoryStore.saveCategories(context, categories)
        return cat
    }

    fun renameCategoryTo(cat: AlbumCategory, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isBlank() || trimmed == cat.name) return false
        if (categories.any { it.id != cat.id &&
                it.name.equals(trimmed, ignoreCase = true) }) {
            showToast("כבר יש קטגוריה בשם הזה")
            return false
        }
        categories = categories.map {
            if (it.id == cat.id) it.copy(name = trimmed) else it
        }
        AlbumCategoryStore.saveCategories(context, categories)
        return true
    }

    /** מחיקת קטגוריה: האלבומים לא נמחקים, רק מאבדים שיוך. */
    fun deleteCategoryNow(cat: AlbumCategory) {
        categories = categories.filter { it.id != cat.id }
        AlbumCategoryStore.saveCategories(context, categories)
        val next = albumCategory.filterValues { it != cat.id }
        albumCategory = next
        AlbumCategoryStore.saveAssignments(context, next)
        if (activeCategory == cat.id) activeCategory = null
        showToast("הקטגוריה נמחקה; האלבומים נשארו ללא שיוך")
    }

    fun albumMetaJson(album: EncAlbum): JSONObject = JSONObject()
        .put("name", album.displayName)
        .put("sort_new_first", album.sortNewFirst)
        .put("cover_file_id", album.coverFileId)

    suspend fun decryptMeta(album: EncAlbum, files: List<EncFile>) {
        val key = EncryptedSession.albumKeys[album.id] ?: return
        withContext(Dispatchers.Default) {
            for (f in files) {
                f.albumKind = album.kind; f.albumName = album.displayName
                runCatching {
                    val fileKey = EncryptedCrypto.decrypt(key, f.wrappedFileKey)
                    try {
                        val meta = JSONObject(String(
                            EncryptedCrypto.decrypt(fileKey, f.encryptedMeta!!),
                            Charsets.UTF_8))
                        f.name = meta.optString("name")
                        f.mime = meta.optString("mime", "image/jpeg")
                        f.uploadedAt = meta.optLong("uploaded_at")
                        f.takenAt = meta.optLong("taken_at")
                        f.sourceFileId = meta.optString("source_file_id")
                        f.size = meta.optLong("size")
                    } finally { fileKey.fill(0) }
                }
            }
        }
    }

    suspend fun loadAlbumFiles(album: EncAlbum) {
        val list = EncryptedApi.files(context, album.id, album.kind)
        decryptMeta(album, list)
        filesByAlbum = filesByAlbum + (album.id to list)
    }

    /**
     * פותח מפתחות אלבומים (חוץ מפרטי) ומפענח מטא אלבום.
     * allowSetup=false במטמון: אלבום בלי wrapped key מחכה לרענון
     * מהשרת ולא יוצר מפתח על סמך מטמון ישן.
     */
    suspend fun openAlbumKeys(
        list: List<EncAlbum>, allowSetup: Boolean
    ): Boolean {
        val master = EncryptedSession.masterKey ?: return false
        val myId = Account.info(context)?.userId
        var failed = false
        for (album in list) {
            album.displayName = encryptedAlbumTitle(album.kind)
            if (album.kind == "private") continue
            if (album.wrappedKey == null && !allowSetup) continue
            // אלבום של מישהו אחר בלי מפתח עטוף אליי: לא ממציאים
            // מפתח חדש לאלבום לא שלי.
            if (album.wrappedKey == null && album.ownerId != myId) {
                failed = true; continue
            }
            val opened = runCatching {
                val key = if (album.wrappedKey != null &&
                    EncryptedCrypto.isSealed(album.wrappedKey)) {
                    // אלבום ששותף איתי: המפתח חתום למפתח הציבורי
                    // שלי, ונפתח במפתח הזהות הפרטי מהכספת.
                    val priv = EncryptedApi.identityPrivateKey(context)
                        ?: throw RuntimeException("no identity key")
                    val pub = EncryptedSession.identityPublicKey
                        ?: X25519.publicKey(priv)
                    withContext(Dispatchers.Default) {
                        EncryptedCrypto.unsealAlbumKey(
                            album.wrappedKey, priv, pub)
                    }
                } else if (album.wrappedKey != null) {
                    withContext(Dispatchers.Default) {
                        EncryptedCrypto.decrypt(master, album.wrappedKey)
                    }
                } else {
                    val fresh = EncryptedCrypto.randomKey()
                    val meta = EncryptedCrypto.encrypt(fresh,
                        JSONObject().put("name", album.displayName)
                            .toString().toByteArray(Charsets.UTF_8))
                    EncryptedApi.setAlbumKey(context, album.id,
                        EncryptedCrypto.encrypt(master, fresh), meta)
                    fresh
                }
                EncryptedSession.albumKeys[album.id] = key
                if (album.encryptedMeta != null) runCatching {
                    val meta = JSONObject(String(
                        EncryptedCrypto.decrypt(key, album.encryptedMeta),
                        Charsets.UTF_8))
                    if (album.kind == "regular") {
                        album.displayName = meta.optString("name")
                            .ifBlank { album.displayName }
                    }
                    album.sortNewFirst =
                        meta.optBoolean("sort_new_first", true)
                    album.coverFileId = meta.optString("cover_file_id")
                }
            }
            if (opened.isFailure) failed = true
        }
        return failed
    }

    /**
     * פתיחה מהירה: קודם מטמון רשימה אטום מהדיסק (בלי פרטי) מוצג
     * מיד אחרי unlock, ואז רענון שקט מהשרת ברקע שמעדכן מסך
     * ומטמון. אם השרת לא זמין והמטמון הוצג — נשארים על המטמון
     * בלי מסך שגיאה.
     */
    /**
     * חיבור גיבוי אוטומטי (1.20.0): לכל תיקיית טלפון שנבחרה מוצאים
     * או יוצרים אלבום יעד כשהגלריה פתוחה — מצלמה לגלריה הכללית,
     * אחרות לאלבום רגיל בשמן בבעלות המשתמש — ושומרים מיפוי +
     * מפתח אלבום עטוף ב-Keystore, כדי שהסריקה וההצפנה ירוצו ברקע
     * גם כשהגלריה נעולה. פרטי ומועדפים אינם יעדים.
     */
    suspend fun provisionAutoBackup(): Boolean {
        if (!Backup.isEnabled(context)) return false
        val master = EncryptedSession.masterKey ?: run {
            Backup.recordError(context, "פתח את הגלריה כדי לחבר את התיקיות לאלבומים")
            return false
        }
        val selected = Backup.selectedBuckets(context)
        if (selected.isEmpty()) {
            Backup.saveTargets(context, emptyList())
            return true
        }
        val buckets = withContext(Dispatchers.IO) {
            Backup.listBuckets(context)
        }.filter { it.id in selected }
        if (buckets.isEmpty()) {
            Backup.recordError(context, "לא נמצאו התיקיות שנבחרו לגיבוי")
            return false
        }
        // תיקייה שנבחרה וכבר לא קיימת בטלפון לא תחסום את כל
        // הגיבוי לנצח: מנקים אותה מהבחירה.
        if (buckets.size < selected.size) {
            Backup.setSelectedBuckets(context, buckets.map { it.id }.toSet())
        }
        val myId = Account.info(context)?.userId
        val targets = mutableListOf<BackupTarget>()
        var firstError = ""
        // כל תיקייה בנפרד: כשל באחת לא מבטל חיבור של האחרות,
        // והמיפוי נשמר מיד אחרי כל תיקייה שהתחברה.
        for (bucket in buckets) {
            try {
                val album = if (bucket.isCamera) {
                    albums.firstOrNull { it.kind == "main" && it.ownerId == myId }
                        ?: albums.firstOrNull { it.kind == "main" }
                        ?: throw RuntimeException("אלבום גלריה כללית לא נמצא")
                } else {
                    val name = backupAlbumName(bucket.name)
                    albums.firstOrNull {
                        it.kind == "regular" && it.canUpload &&
                            it.displayName == name &&
                            (it.ownerId == myId || it.ownerId.isBlank())
                    } ?: run {
                        val albumKey = EncryptedCrypto.randomKey()
                        val meta = EncryptedCrypto.encrypt(albumKey,
                            JSONObject().put("name", name)
                                .put("sort_new_first", true)
                                .toString().toByteArray(Charsets.UTF_8))
                        val wrapped = EncryptedCrypto.encrypt(master, albumKey)
                        val id = EncryptedApi.createRegularAlbum(
                            context, meta, wrapped)
                        EncryptedSession.albumKeys[id] = albumKey
                        val created = EncAlbum(
                            id = id, kind = "regular", encryptedMeta = meta,
                            wrappedKey = wrapped, canUpload = true,
                            canDownload = true, displayName = name,
                            ownerId = myId ?: "")
                        albums = albums + created
                        filesByAlbum = filesByAlbum + (id to emptyList())
                        created
                    }
                }
                // מפתח מהסשן, ואם חסר (מטמון/פתיחה חלקית) פותחים
                // ישירות מהעטיפה במקום להיכשל בשקט.
                val key = EncryptedSession.albumKeys[album.id]
                    ?: album.wrappedKey?.let { wrapped ->
                        val opened = if (EncryptedCrypto.isSealed(wrapped)) {
                            val priv = EncryptedApi.identityPrivateKey(context)
                                ?: throw RuntimeException("מפתח זהות חסר")
                            val pub = EncryptedSession.identityPublicKey
                                ?: X25519.publicKey(priv)
                            withContext(Dispatchers.Default) {
                                EncryptedCrypto.unsealAlbumKey(wrapped, priv, pub)
                            }
                        } else withContext(Dispatchers.Default) {
                            EncryptedCrypto.decrypt(master, wrapped)
                        }
                        EncryptedSession.albumKeys[album.id] = opened
                        opened
                    } ?: throw RuntimeException(
                        "מפתח האלבום \"${album.displayName}\" לא נפתח")
                AutoBackupKeys.store(context, album.id, key)
                targets += BackupTarget(
                    bucketId = bucket.id,
                    folderName = bucket.name,
                    albumId = album.id,
                    albumName = if (bucket.isCamera) "גלריה כללית"
                        else album.displayName,
                    wrappedKeyHash = album.wrappedKey?.let {
                        EncryptedCrypto.sha256Hex(it)
                    } ?: ""
                )
                Backup.saveTargets(context, targets)
            } catch (e: Exception) {
                Log.e("AutoBackup", "provision ${bucket.name} failed", e)
                if (firstError.isBlank()) firstError =
                    "חיבור \"${bucket.name}\" נכשל: ${e.message ?: "שגיאה"}"
            }
        }
        Backup.saveTargets(context, targets)
        if (firstError.isNotBlank()) Backup.recordError(context, firstError)
        else if (targets.isNotEmpty()) Backup.recordError(context, "")
        return targets.size == buckets.size
    }

    /**
     * תיקון חד-פעמי לממוזערות שנוצרו לפני 1.20.1 בלי סיבוב EXIF:
     * תמונות מאונכות הוצגו על הצד. לכל קובץ ישן שטרם נבדק בטלפון
     * הזה מורידים מקור, ואם יש כיוון EXIF מייצרים ממוזערות מחדש
     * ומחליפים בשרת. רק עם הרשאת הורדה+העלאה; חבר צפייה-בלבד
     * יראה תיקון אחרי שהבעלים יפתח את הגלריה. רץ ברקע, לא חוסם.
     */
    fun repairOldThumbs(items: List<PhotoItem>) {
        // קבצים שהועלו אחרי התיקון כבר נכונים; לא מורידים אותם.
        val cutoff = 1798142400000L // 2026-12-24 22:00 IST, לפני 1.20.1
        val candidates = items.filter {
            (it.file.uploadedAt == 0L || it.file.uploadedAt < cutoff) &&
                it.album.canUpload && it.album.canDownload &&
                EncryptedSession.albumKeys.containsKey(it.album.id)
        }
        if (candidates.isEmpty()) return
        scope.launch {
            val prefsFile = java.io.File(
                context.filesDir, "exif-thumb-checked.txt")
            val checked = withContext(Dispatchers.IO) {
                if (prefsFile.exists()) prefsFile.readLines()
                    .filter { it.isNotBlank() }.toMutableSet()
                else mutableSetOf()
            }
            var repaired = 0
            for (item in candidates) {
                if (item.file.id in checked) continue
                val key = EncryptedSession.albumKeys[item.album.id]
                    ?: continue
                val done = runCatching {
                    val original = EncryptedApi.downloadDecrypted(
                        context, item.file, key, "original")
                    val orientation = withContext(Dispatchers.Default) {
                        exifOrientation(original)
                    }
                    if (orientation !=
                        android.media.ExifInterface.ORIENTATION_NORMAL &&
                        orientation !=
                        android.media.ExifInterface.ORIENTATION_UNDEFINED
                    ) {
                        val (thumbs, _, _) = withContext(
                            Dispatchers.Default) {
                            makeEncryptedThumbs(original)
                        }
                        if (thumbs.isNotEmpty()) {
                            EncryptedApi.replaceThumbs(
                                context, item.file, key, thumbs)
                            EncThumbCache.evict(context, item.file.id)
                            repaired++
                        }
                    }
                }.isSuccess
                if (done) {
                    checked.add(item.file.id)
                    withContext(Dispatchers.IO) {
                        runCatching {
                            prefsFile.appendText(item.file.id + "\n")
                        }
                    }
                }
            }
            if (repaired > 0) EncThumbCache.version++
        }
    }

    fun loadAll() {
        loading = true; error = null
        scope.launch {
            var shownFromCache = false
            if (albums.isEmpty()) {
                val snapshot = runCatching {
                    GalleryListCache.load(context)
                }.getOrNull()
                if (snapshot != null) {
                    openAlbumKeys(snapshot.albums, allowSetup = false)
                    for ((albumId, files) in snapshot.filesByAlbum) {
                        val album = snapshot.albums
                            .firstOrNull { it.id == albumId } ?: continue
                        decryptMeta(album, files)
                    }
                    albums = snapshot.albums
                    filesByAlbum = snapshot.filesByAlbum
                    shownFromCache = true
                    loading = false
                }
            }
            try {
                if (GalleryTsnet.isEnabled(context) &&
                    !GalleryTsnet.status(force = true).isConnected) {
                    GalleryTsnet.ensureConnected(context, waitMs = 20_000)
                }
                // זהות בשרת = חשבון הגלריה: מחדשים סשן מהוכחת
                // הכספת לפני הטעינה, בלי תלות בחשבון Tailscale.
                EncryptedSession.masterKey?.let { master ->
                    Account.establishSession(context, master)
                }
                val list = EncryptedApi.albums(context)
                    .filter { it.kind != "ai" }
                val albumSetupFailed =
                    openAlbumKeys(list, allowSetup = true)
                if (albumSetupFailed && !shownFromCache) {
                    showToast("פתיחת האלבומים נכשלה. בדוק חיבור ונסה שוב")
                }
                // פרטי פתוח נשמר ברענון: לא מוחקים את הקבצים שלו.
                val privateId = list.firstOrNull { it.kind == "private" }?.id
                val keepPrivate = if (privateOpen && privateId != null) {
                    filesByAlbum[privateId]
                } else null
                albums = list
                if (keepPrivate != null && privateId != null) {
                    filesByAlbum = filesByAlbum + (privateId to keepPrivate)
                }
                for (album in list.filter {
                    it.kind != "private" &&
                        EncryptedSession.albumKeys.containsKey(it.id)
                }) {
                    runCatching { loadAlbumFiles(album) }
                }
                error = null
                repairOldThumbs(list.flatMap { album ->
                    (filesByAlbum[album.id] ?: emptyList()).map {
                        PhotoItem(it, album)
                    }
                })
                // גיבוי אוטומטי: חיבור/רענון מיפוי ומפתחות כשהגלריה
                // פתוחה, ואז סריקת השלמה ברקע.
                if (Backup.isEnabled(context)) {
                    runCatching { provisionAutoBackup() }
                    BackupScheduler.catchUp(context)
                }
                runCatching {
                    GalleryListCache.save(context, albums, filesByAlbum)
                }
            } catch (e: Exception) {
                if (!shownFromCache && albums.isEmpty()) {
                    error = Account.connectionFailureMessage(
                        Account.server(context))
                }
            }
            loading = false
        }
    }

    /** רענון שקט של אלבומים אחרי פעולה מהירה / העלאה ברקע. */
    fun quietRefresh(albumIds: Collection<String>) {
        val targets = albums.filter {
            it.id in albumIds &&
                EncryptedSession.albumKeys.containsKey(it.id)
        }
        if (targets.isEmpty()) return
        scope.launch {
            for (album in targets) runCatching { loadAlbumFiles(album) }
            runCatching {
                GalleryListCache.save(context, albums, filesByAlbum)
            }
        }
    }

    fun quietRefreshAll() {
        quietRefresh(albums.map { it.id })
    }

    // העלאה ברקע הסתיימה -> רענון שקט של האלבומים.
    var uploadWasRunning by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(unlocked) {
        if (!unlocked) {
            onDispose { }
        } else {
            val live = androidx.work.WorkManager.getInstance(context)
                .getWorkInfosForUniqueWorkLiveData(UploadQueue.WORK_NAME)
            val observer = androidx.lifecycle.Observer<
                List<androidx.work.WorkInfo>> { infos ->
                val running = infos.any {
                    it.state == androidx.work.WorkInfo.State.RUNNING ||
                        it.state == androidx.work.WorkInfo.State.ENQUEUED
                }
                if (uploadWasRunning && !running && infos.any {
                        it.state ==
                            androidx.work.WorkInfo.State.SUCCEEDED
                    }) {
                    quietRefreshAll()
                }
                uploadWasRunning = running
            }
            live.observeForever(observer)
            onDispose { live.removeObserver(observer) }
        }
    }

    // While a long backup/upload is running, refresh quietly every
    // few seconds so finished photos appear one by one instead of
    // only when the whole queue drains (which can take an hour).
    LaunchedEffect(uploadWasRunning, unlocked) {
        if (uploadWasRunning && unlocked) {
            while (true) {
                delay(8000)
                quietRefreshAll()
            }
        }
    }

    fun unlockWith(master: ByteArray, pass: String?) {
        EncryptedSession.masterKey = master
        unlocked = true; password = ""
        scope.launch {
            // סשן חשבון קודם, ואז סנכרון עטיפות ותור העלאה
            // שנשאר מסשן קודם (ciphertext בלבד, עם טוקן הסשן).
            Account.establishSession(context, master)
            if (pass != null) Account.completeVault(context, pass)
            if (UploadQueue.pendingCount(context) > 0) {
                UploadQueue.enqueueWork(context)
            }
        }
        loadAll()
    }

    // כניסה מיד אחרי יצירת חשבון/התחברות: כבר הקלידו סיסמה,
    // נכנסים פתוח בלי לבקש אותה שוב. המפתח בזיכרון בלבד.
    LaunchedEffect(Unit) {
        if (initialMasterKey != null && EncryptedSession.masterKey == null) {
            unlockWith(initialMasterKey, null)
        }
    }

    fun lockGallery() {
        EncryptedSession.lockAll()
        EncThumbCache.memory.clear()
        // מטמון הדיסק מוצפן ב-Keystore ונשאר; רק .jpg ישנים
        // שלא הוצפנו נמחקים בנעילה.
        EncThumbCache.clearLegacyPlaintext(context)
        unlocked = false; privateOpen = false; openAlbumId = null
        trashMode = null; settingsOpen = false
        settingsPage = SettingsPage.Main; manageId = null
        selected = emptySet(); viewerOpen = false; menuOpen = false
        filesByAlbum = emptyMap()
        activeCategory = null; categoryDialogAlbum = null
        chipMenu = null; newCategoryOpen = false
        renameCategory = null; deleteCategory = null
    }

    fun closePrivate() {
        albums.firstOrNull { it.kind == "private" }?.let { priv ->
            EncryptedSession.lockAlbum(priv.id)
            filesByAlbum = filesByAlbum - priv.id
        }
        EncThumbCache.memory.clear()
        privateOpen = false
        if (openAlbumId == albums.firstOrNull { it.kind == "private" }?.id) {
            openAlbumId = null
        }
        if (trashMode == "private") trashMode = null
        selected = emptySet(); viewerOpen = false
    }

    val favoriteSourceIds: Set<String> = remember(filesByAlbum, albums) {
        val fav = albums.firstOrNull { it.kind == "favorites" }
        if (fav == null) emptySet()
        else (filesByAlbum[fav.id] ?: emptyList())
            .map { it.sourceFileId }.filter { it.isNotBlank() }.toSet()
    }

    fun itemsFor(album: EncAlbum): List<PhotoItem> {
        val files = filesByAlbum[album.id] ?: emptyList()
        val sorted = if (album.sortNewFirst)
            files.sortedByDescending { it.sortTime }
        else files.sortedBy { it.sortTime }
        return sorted.map { PhotoItem(it, album) }
    }

    fun photoItems(): List<PhotoItem> {
        val all = albums.filter { it.kind == "main" || it.kind == "regular" }
            .flatMap { itemsFor(it) }
            .sortedByDescending { it.file.sortTime }
        return if (query.isBlank()) all else all.filter {
            it.file.name.contains(query.trim(), ignoreCase = true)
        }
    }

    fun openViewer(items: List<PhotoItem>, index: Int) {
        viewerItems = items; viewerIndex = index; viewerOpen = true
    }

    // ---- פעולות מהירות (1.10.0) ----
    // בכל פעולה: יציאה מבחירה מיד, עדכון מקומי אופטימי, עבודת
    // רשת ברקע, טוסט בסיום ורענון שקט שמיישר עם השרת. אין יותר
    // הורדת מקור + העלאה מחדש (copyItem הישן הוסר).

    /** rewrap: fileKey נפתח במפתח המקור ונעטף במפתח היעד. בלבד. */
    fun rewrapFileKey(item: PhotoItem, target: EncAlbum): ByteArray {
        val sourceKey = EncryptedSession.albumKeys[item.album.id]
            ?: throw RuntimeException("locked")
        val targetKey = EncryptedSession.albumKeys[target.id]
            ?: throw RuntimeException("locked")
        val fileKey = EncryptedCrypto.decrypt(
            sourceKey, item.file.wrappedFileKey)
        try {
            return EncryptedCrypto.encrypt(targetKey, fileKey)
        } finally {
            fileKey.fill(0)
        }
    }

    /** מטא מוצפן חדש לאותו fileKey, עם source_file_id למועדפים. */
    fun newEncryptedMeta(item: PhotoItem, sourceFileId: String): ByteArray {
        val sourceKey = EncryptedSession.albumKeys[item.album.id]
            ?: throw RuntimeException("locked")
        val fileKey = EncryptedCrypto.decrypt(
            sourceKey, item.file.wrappedFileKey)
        try {
            val meta = JSONObject()
                .put("name", item.file.name)
                .put("mime", item.file.mime)
                .put("size", item.file.size)
                .put("uploaded_at", item.file.uploadedAt)
                .put("taken_at", item.file.takenAt)
                .put("source_file_id", sourceFileId)
            return EncryptedCrypto.encrypt(
                fileKey, meta.toString().toByteArray(Charsets.UTF_8))
        } finally {
            fileKey.fill(0)
        }
    }

    fun removeLocally(items: List<PhotoItem>) {
        val ids = items.map { it.file.id }.toSet()
        val affected = items.map { it.album.id }.toSet()
        filesByAlbum = filesByAlbum.mapValues { (albumId, files) ->
            if (albumId in affected) files.filter { it.id !in ids }
            else files
        }
        trashItems = trashItems.filter { it.file.id !in ids }
    }

    fun addLocally(album: EncAlbum, files: List<EncFile>) {
        if (files.isEmpty()) return
        val existing = filesByAlbum[album.id] ?: emptyList()
        val existingIds = existing.map { it.id }.toSet()
        filesByAlbum = filesByAlbum + (album.id to
            (existing + files.filter { it.id !in existingIds }))
    }

    fun cloneForAlbum(
        item: PhotoItem, target: EncAlbum,
        wrapped: ByteArray, encMeta: ByteArray?,
        newId: String = item.file.id, sourceFileId: String? = null
    ): EncFile = EncFile(
        id = newId, albumId = target.id,
        wrappedFileKey = wrapped,
        encryptedMeta = encMeta ?: item.file.encryptedMeta,
        createdAt = item.file.createdAt,
        name = item.file.name, uploadedAt = item.file.uploadedAt,
        takenAt = item.file.takenAt, mime = item.file.mime,
        sourceFileId = sourceFileId ?: item.file.sourceFileId,
        size = item.file.size,
        albumKind = target.kind, albumName = target.displayName
    )

    /** מועדף: copy לשרת עם מטא חדש, או trash להסרה. מרובה בבקשה. */
    fun toggleFavoritesAllowed(items: List<PhotoItem>) {
        val fav = albums.firstOrNull { it.kind == "favorites" } ?: return
        val favFiles = filesByAlbum[fav.id] ?: emptyList()
        // כל פריט: או שהוא עצמו במועדפים, או שיש לו עותק שם,
        // או שצריך להוסיף עותק.
        val toRemove = mutableListOf<PhotoItem>()
        val toAdd = mutableListOf<PhotoItem>()
        for (item in items) {
            when {
                item.album.kind == "favorites" -> toRemove += item
                else -> {
                    val existing = favFiles.firstOrNull {
                        it.sourceFileId == item.file.id
                    }
                    if (existing != null) {
                        toRemove += PhotoItem(existing, fav)
                    } else toAdd += item
                }
            }
        }
        // אופטימי מיד: הלב מופיע/נעלם לפני הרשת.
        removeLocally(toRemove)
        val placeholders = toAdd.map { item ->
            val wrapped = runCatching { rewrapFileKey(item, fav) }
                .getOrNull()
            val meta = runCatching {
                newEncryptedMeta(item, item.file.id)
            }.getOrNull()
            Triple(item, wrapped, meta)
        }
        val placeholderFiles = placeholders.mapNotNull { (item, w, m) ->
            if (w == null) null else cloneForAlbum(
                item, fav, w, m,
                newId = "pending-" + java.util.UUID.randomUUID(),
                sourceFileId = item.file.id)
        }
        addLocally(fav, placeholderFiles)
        scope.launch {
            try {
                if (toRemove.isNotEmpty()) {
                    EncryptedApi.trashFiles(
                        context, toRemove.map { it.file.id })
                }
                val valid = placeholders.filter { it.second != null }
                if (valid.isNotEmpty()) {
                    val newIds = EncryptedApi.copyFiles(
                        context, fav.id,
                        valid.map { (item, w, m) ->
                            Triple(item.file.id, w!!, m)
                        })
                    // placeholder מקבל את ה-id האמיתי והממוזערות
                    // עוברות אליו במטמון בלי הורדה חוזרת.
                    if (newIds.size == valid.size) {
                        val renames = placeholderFiles.map { it.id }
                            .zip(newIds)
                        renames.forEach { (oldId, newId) ->
                            EncThumbCache.rename(context, oldId, newId)
                        }
                        val renameMap = renames.toMap()
                        filesByAlbum = filesByAlbum.mapValues { (_, files) ->
                            files.map { f ->
                                renameMap[f.id]?.let { realId ->
                                    EncFile(
                                        id = realId, albumId = f.albumId,
                                        wrappedFileKey = f.wrappedFileKey,
                                        encryptedMeta = f.encryptedMeta,
                                        createdAt = f.createdAt,
                                        name = f.name,
                                        uploadedAt = f.uploadedAt,
                                        takenAt = f.takenAt, mime = f.mime,
                                        sourceFileId = f.sourceFileId,
                                        size = f.size,
                                        albumKind = f.albumKind,
                                        albumName = f.albumName)
                                } ?: f
                            }
                        }
                    }
                }
                showToast(when {
                    toAdd.isNotEmpty() && toRemove.isEmpty() ->
                        "נוסף למועדפים"
                    toRemove.isNotEmpty() && toAdd.isEmpty() ->
                        "הוסר ממועדפים"
                    else -> "המועדפים עודכנו"
                })
            } catch (e: Exception) {
                showToast("הפעולה נכשלה")
            }
            quietRefresh(listOf(fav.id))
        }
    }

    /** לפרטי/מהפרטי: move עם rewrap בלבד, בלי הורדה/העלאה. */
    fun toggleFavorites(items: List<PhotoItem>) {
        selected = emptySet()
        if (items.isEmpty()) return
        // עותק למועדפים דורש הרשאת הורדה מהאלבום המקורי.
        val allowed = items.filter {
            it.album.kind == "favorites" || it.album.canDownload ||
                it.file.id in favoriteSourceIds
        }
        if (allowed.size < items.size) {
            showToast("אין הרשאת הורדה מהאלבום המשותף")
            if (allowed.isEmpty()) return
        }
        return toggleFavoritesAllowed(allowed)
    }

    fun toggleFavorite(item: PhotoItem) = toggleFavorites(listOf(item))

    fun movePrivateOwn(items: List<PhotoItem>) {
        val priv = albums.firstOrNull { it.kind == "private" } ?: return
        val toPrivate = items.filter { it.album.kind != "private" }
        val fromPrivate = items.filter { it.album.kind == "private" }
        if (toPrivate.isNotEmpty() && !privateOpen) {
            pendingPrivateItems = items; privateDialog = true; return
        }
        viewerOpen = false
        val main = albums.firstOrNull { it.kind == "main" }
        // אופטימי: נעלם מהמקור ומופיע ביעד מיד.
        val moves = mutableListOf<Triple<PhotoItem, EncAlbum, ByteArray>>()
        for (item in toPrivate) {
            runCatching { rewrapFileKey(item, priv) }.getOrNull()
                ?.let { moves += Triple(item, priv, it) }
        }
        if (main != null) {
            for (item in fromPrivate) {
                runCatching { rewrapFileKey(item, main) }.getOrNull()
                    ?.let { moves += Triple(item, main, it) }
            }
        }
        removeLocally(moves.map { it.first })
        for ((item, target, wrapped) in moves) {
            addLocally(target, listOf(
                cloneForAlbum(item, target, wrapped, null)))
            if (target.kind == "private") {
                // ממוזערות פרטיות לא נשארות בדיסק.
                scope.launch(Dispatchers.IO) {
                    EncThumbCache.evict(context, item.file.id)
                }
            }
        }
        val affected = (moves.map { it.first.album.id } +
            moves.map { it.second.id }).toSet()
        scope.launch {
            try {
                // move אחד לכל יעד.
                for ((target, group) in moves.groupBy { it.second }) {
                    EncryptedApi.moveFiles(
                        context, target.id,
                        group.map { it.first.file.id to it.third })
                }
                showToast(if (toPrivate.isNotEmpty())
                    "הועבר לאלבום הפרטי" else "הוצא מהאלבום הפרטי")
            } catch (e: Exception) {
                showToast("ההעברה נכשלה")
            }
            quietRefresh(affected)
        }
    }

    /** מחיקה לסל: בקשה מרובה אחת, יציאה מיידית מהבחירה. */
    fun movePrivate(items: List<PhotoItem>) {
        selected = emptySet()
        if (items.isEmpty()) return
        // העברה מוחקת מהמקור: בעלים בלבד.
        val myId = Account.info(context)?.userId
        val own = items.filter { it.album.ownerId == myId }
        if (own.size < items.size) {
            showToast("רק בעל האלבום יכול להעביר ממנו תמונות")
            if (own.isEmpty()) return
        }
        return movePrivateOwn(own)
    }

    fun trashOwnItems(items: List<PhotoItem>) {
        viewerOpen = false
        removeLocally(items)
        val affected = items.map { it.album.id }.toSet()
        scope.launch {
            try {
                EncryptedApi.trashFiles(
                    context, items.map { it.file.id })
                showToast("הועבר לסל המיחזור")
            } catch (e: Exception) {
                showToast("המחיקה נכשלה")
            }
            quietRefresh(affected)
        }
    }

    fun loadTrash(privateTrash: Boolean) {
        trashMode = if (privateTrash) "private" else "general"
        busy = "טוען סל…"
        scope.launch {
            try {
                val files = EncryptedApi.trash(context, privateTrash)
                    .filter { if (privateTrash) it.albumKind == "private"
                        else it.albumKind != "private" }
                val items = files.mapNotNull { f ->
                    val album = albums.firstOrNull { it.id == f.albumId }
                        ?: return@mapNotNull null
                    PhotoItem(f, album)
                }
                for ((album, group) in items.groupBy { it.album }) {
                    decryptMeta(album, group.map { it.file })
                }
                trashItems = items.sortedByDescending { it.file.sortTime }
            } catch (e: Exception) { showToast("טעינת הסל נכשלה") }
            busy = null
        }
    }

    /** שחזור מרובה מהסל: אופטימי מיד, בקשות ברקע. */
    fun trashItemsAction(items: List<PhotoItem>) {
        selected = emptySet()
        if (items.isEmpty()) return
        // מחיקה היא של בעל האלבום בלבד, גם באלבום משותף.
        val myId = Account.info(context)?.userId
        val own = items.filter { it.album.ownerId == myId }
        if (own.size < items.size) {
            showToast("רק בעל האלבום יכול למחוק ממנו תמונות")
            if (own.isEmpty()) return
        }
        return trashOwnItems(own)
    }

    fun restoreItems(items: List<PhotoItem>) {
        selected = emptySet()
        if (items.isEmpty()) return
        viewerOpen = false
        removeLocally(items)
        for ((album, group) in items.groupBy { it.album }) {
            addLocally(album, group.map { it.file })
        }
        val affected = items.map { it.album.id }.toSet()
        scope.launch {
            try {
                for (item in items) {
                    EncryptedApi.restoreFile(context, item.file.id)
                }
                showToast("שוחזר")
            } catch (e: Exception) {
                showToast("השחזור נכשל")
            }
            quietRefresh(affected)
        }
    }

    fun restoreItem(item: PhotoItem) = restoreItems(listOf(item))

    /** מחיקה סופית מרובה מהסל: אופטימי מיד, בקשות ברקע. */
    fun permanentItems(items: List<PhotoItem>) {
        selected = emptySet()
        if (items.isEmpty()) return
        viewerOpen = false
        removeLocally(items)
        scope.launch(Dispatchers.IO) {
            items.forEach { EncThumbCache.evict(context, it.file.id) }
        }
        scope.launch {
            try {
                for (item in items) {
                    EncryptedApi.deletePermanent(context, item.file.id)
                }
                showToast("נמחק סופית")
            } catch (e: Exception) {
                showToast("המחיקה נכשלה")
            }
        }
    }

    fun permanentItem(item: PhotoItem) = permanentItems(listOf(item))

    fun downloadItem(item: PhotoItem) {
        if (!item.album.canDownload) {
            showToast("אין הרשאת הורדה מהאלבום הזה")
            return
        }
        scope.launch {
            try {
                val key = EncryptedSession.albumKeys[item.album.id]
                    ?: throw RuntimeException("locked")
                val bytes = EncryptedApi.downloadDecrypted(
                    context, item.file, key, "original")
                withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT < 29)
                        throw RuntimeException("old android")
                    val name = item.file.name.ifBlank { "IMG.jpg" }
                    val mime = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(
                            name.substringAfterLast('.', "").lowercase())
                        ?: item.file.mime
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/גלריה")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(
                        MediaStore.Images.Media.getContentUri(
                            MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                        ?: throw RuntimeException("insert failed")
                    context.contentResolver.openOutputStream(uri)
                        ?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                }
                showToast("נשמר לגלריית הטלפון")
            } catch (e: Exception) { showToast("ההורדה נכשלה") }
        }
    }

    var uploadTargetId by remember { mutableStateOf<String?>(null) }
    // הרשאת התראות להתקדמות ההעלאה ברקע (Android 13+).
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    /**
     * העלאה ברקע (1.10.0): מצפינים מיד כשהמפתח בזיכרון (לפרטי
     * רק כשהוא פתוח), כותבים ciphertext לתור בדיסק, ו-WorkManager
     * מעלה בלי מפתחות. busy רק בזמן ההצפנה/התור, אחר כך טוסט
     * "מעלה ברקע" והמסך חופשי. רענון בסיום דרך מעקב WorkInfo.
     */
    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val target = albums.firstOrNull { it.id == uploadTargetId }
            ?: albums.firstOrNull { it.kind == "main" }
        if (target == null) {
            showToast("האלבום עוד לא נטען. נסה שוב בעוד רגע")
            loadAll()
            return@rememberLauncherForActivityResult
        }
        val key = EncryptedSession.albumKeys[target.id]
        if (key == null) {
            // כולל פרטי סגור: בלי מפתח בזיכרון אין הצפנה ואין תור.
            showToast("האלבום לא פתוח עדיין. מרענן, נסה שוב")
            loadAll()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            var queued = 0; var failed = 0
            for ((index, uri) in uris.withIndex()) {
                busy = "מצפין ${index + 1} מתוך ${uris.size}…"
                try {
                    val (name, mime, bytes, taken) =
                        withContext(Dispatchers.IO) {
                            var n = "IMG_${System.currentTimeMillis()}.jpg"
                            context.contentResolver.query(
                                uri, null, null, null, null)?.use { c ->
                                val idx = c.getColumnIndex(
                                    OpenableColumns.DISPLAY_NAME)
                                if (idx >= 0 && c.moveToFirst())
                                    n = c.getString(idx) ?: n
                            }
                            val type = context.contentResolver.getType(uri)
                                ?: "image/jpeg"
                            val data = context.contentResolver
                                .openInputStream(uri)?.use { it.readBytes() }
                                ?: throw RuntimeException("read failed")
                            if (data.size > 95 * 1024 * 1024)
                                throw RuntimeException("too large")
                            // EXIF, then MediaStore dates (DATE_TAKEN
                            // millis, DATE_MODIFIED seconds), then a
                            // date in the file name (screenshots,
                            // WhatsApp), else 0 = upload time.
                            var mediaTaken = 0L
                            var mediaModified = 0L
                            context.contentResolver.query(
                                uri, null, null, null, null)?.use { c ->
                                if (c.moveToFirst()) {
                                    val tIdx = c.getColumnIndex(
                                        MediaStore.Images.Media.DATE_TAKEN)
                                    if (tIdx >= 0)
                                        mediaTaken = c.getLong(tIdx)
                                    val mIdx = c.getColumnIndex(
                                        MediaStore.Images.Media.DATE_MODIFIED)
                                    if (mIdx >= 0)
                                        mediaModified = c.getLong(mIdx)
                                }
                            }
                            val takenAt = exifTakenAt(data)
                                .takeIf { it > 0 }
                                ?: mediaTaken.takeIf { it > 0 }
                                ?: (mediaModified * 1000).takeIf { it > 0 }
                                ?: filenameTakenAt(n)
                            listOf(n, type, data, takenAt)
                        }.let { Quad(it[0] as String, it[1] as String,
                            it[2] as ByteArray, it[3] as Long) }
                    val (thumbs, w, h) = withContext(Dispatchers.Default) {
                        makeEncryptedThumbs(bytes)
                    }
                    UploadQueue.enqueueEncrypted(
                        context, target, key, name, mime, bytes, thumbs,
                        w, h, takenAt = taken)
                    queued++
                } catch (e: CancellationException) { throw e
                } catch (_: Throwable) { failed++ }
            }
            busy = null
            if (queued > 0) {
                UploadQueue.enqueueWork(context)
                showToast(when {
                    failed == 0 && queued == 1 -> "מעלה ברקע"
                    failed == 0 -> "מעלה $queued תמונות ברקע"
                    else -> "מעלה $queued ברקע, $failed נכשלו בהכנה"
                })
            } else {
                showToast("ההעלאה נכשלה")
            }
        }
    }
    fun startUpload(target: EncAlbum?) {
        if (target != null && !target.canUpload) {
            showToast("אין הרשאת העלאה לאלבום הזה")
            return
        }
        uploadTargetId = target?.id
        if (Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notifLauncher.launch(
                android.Manifest.permission.POST_NOTIFICATIONS)
        }
        uploadLauncher.launch("image/*")
    }


    suspend fun ensureRegularAlbum(name: String): EncAlbum {
        albums.firstOrNull {
            it.kind == "regular" && it.displayName == name
        }?.let { return it }
        val master = EncryptedSession.masterKey
            ?: throw RuntimeException("locked")
        val albumKey = EncryptedCrypto.randomKey()
        val meta = EncryptedCrypto.encrypt(albumKey,
            JSONObject().put("name", name)
                .put("sort_new_first", true)
                .toString().toByteArray(Charsets.UTF_8))
        val wrapped = EncryptedCrypto.encrypt(master, albumKey)
        val id = EncryptedApi.createRegularAlbum(context, meta, wrapped)
        EncryptedSession.albumKeys[id] = albumKey
        val album = EncAlbum(
            id = id, kind = "regular", encryptedMeta = meta,
            wrappedKey = wrapped, canUpload = true,
            canDownload = true, displayName = name)
        albums = albums + album
        filesByAlbum = filesByAlbum + (id to emptyList())
        return album
    }

    fun importZip(uri: Uri) {
        if (busy != null) return
        scope.launch {
            busy = "קורא את קובץ הגיבוי…"
            var restored = 0
            var skipped = 0
            var failed = 0
            var createdAlbums = 0
            try {
                val master = EncryptedSession.masterKey
                    ?: throw RuntimeException("locked")
                val main = albums.firstOrNull { it.kind == "main" }
                    ?: throw RuntimeException("main missing")
                if (EncryptedSession.albumKeys[main.id] == null) {
                    throw RuntimeException("main locked")
                }
                val imageExts = setOf("jpg", "jpeg", "png", "heic",
                    "heif", "webp", "gif", "bmp", "avif")
                fun cleanPath(raw: String): String = raw
                    .replace('\\', '/').trimStart('/')
                    .removePrefix("./")
                fun isImage(path: String): Boolean =
                    path.substringAfterLast('.', "").lowercase() in imageExts
                fun targetName(path: String): Pair<String?, Boolean>? {
                    val parts = path.split('/').filter { it.isNotBlank() }
                    if (parts.isEmpty()) return null
                    if (parts.size == 1) return null to false
                    return when (parts.first()) {
                        ".main" -> null to false
                        ".trash" -> null to true
                        else -> {
                            if (parts.dropLast(1).any {
                                    it.startsWith(".") }) null
                            else {
                                val folders = parts.dropLast(1)
                                    .mapIndexed { i, part ->
                                        if (i == 0 && part == "ai") "AI"
                                        else part
                                    }
                                folders.joinToString(" · ") to false
                            }
                        }
                    }
                }

                val dirs = linkedSetOf<String>()
                val imagePaths = mutableListOf<String>()
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver
                        .openInputStream(uri)
                        ?: throw RuntimeException("cannot open zip")
                    ZipInputStream(input.buffered()).use { zip ->
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            val path = cleanPath(entry.name)
                            if (entry.isDirectory || path.endsWith("/")) {
                                val dir = path.trimEnd('/')
                                if (dir.isNotBlank()) dirs.add(dir)
                            } else if (isImage(path) &&
                                targetName(path) != null) {
                                imagePaths.add(path)
                            }
                            zip.closeEntry()
                        }
                    }
                }
                if (imagePaths.isEmpty() && dirs.isEmpty()) {
                    busy = null
                    showToast("לא נמצאו תמונות בקובץ")
                    return@launch
                }

                // אלבומים ריקים מהגיבוי נשמרים גם בלי תמונות.
                for (dir in dirs) {
                    val parts = dir.split('/').filter { it.isNotBlank() }
                    if (parts.isEmpty() || parts.first() == ".main" ||
                        parts.first() == ".trash" ||
                        parts.any { it.startsWith(".") }) continue
                    val hasContent = imagePaths.any {
                        it.startsWith("$dir/") } ||
                        dirs.any { it != dir && it.startsWith("$dir/") }
                    if (hasContent) continue
                    val name = parts.mapIndexed { i, part ->
                        if (i == 0 && part == "ai") "AI" else part
                    }.joinToString(" · ")
                    val before = albums.size
                    ensureRegularAlbum(name)
                    if (albums.size > before) createdAlbums++
                }

                val seen = mutableMapOf<String, MutableSet<String>>()
                fun seenFor(label: String): MutableSet<String> =
                    seen.getOrPut(label) { mutableSetOf() }
                for (album in albums.filter {
                    it.kind == "main" || it.kind == "regular"
                }) {
                    val label = if (album.kind == "main") "__main__"
                        else album.displayName
                    for (file in filesByAlbum[album.id] ?: emptyList()) {
                        if (file.name.isNotBlank() && file.size > 0) {
                            seenFor(label).add(
                                file.name.lowercase() + "|" + file.size)
                        }
                    }
                }
                runCatching {
                    val trashFiles = EncryptedApi.trash(context, false)
                    val items = trashFiles.mapNotNull { f ->
                        albums.firstOrNull { it.id == f.albumId }
                            ?.let { PhotoItem(f, it) }
                    }
                    for ((album, group) in items.groupBy { it.album }) {
                        decryptMeta(album, group.map { it.file })
                    }
                    for (item in items) {
                        if (item.file.name.isNotBlank() &&
                            item.file.size > 0) {
                            seenFor("__trash__").add(
                                item.file.name.lowercase() + "|" +
                                    item.file.size)
                        }
                    }
                }

                var done = 0
                val input = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)
                } ?: throw RuntimeException("cannot reopen zip")
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val path = cleanPath(entry.name)
                        val target = if (!entry.isDirectory &&
                            isImage(path)) targetName(path) else null
                        if (target == null) {
                            zip.closeEntry(); continue
                        }
                        done++
                        busy = "משחזר $done מתוך ${imagePaths.size}…"
                        try {
                            val bytes = withContext(Dispatchers.IO) {
                                val out = ByteArrayOutputStream()
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read < 0) break
                                    out.write(buffer, 0, read)
                                    if (out.size() > 95 * 1024 * 1024) {
                                        throw RuntimeException("too large")
                                    }
                                }
                                out.toByteArray()
                            }
                            val name = path.substringAfterLast('/')
                            val label = when {
                                target.second -> "__trash__"
                                target.first == null -> "__main__"
                                else -> target.first!!
                            }
                            val dedupeKey = name.lowercase() + "|" +
                                bytes.size
                            if (dedupeKey in seenFor(label)) {
                                skipped++
                            } else {
                                val album = if (target.first == null) main
                                    else {
                                        val before = albums.size
                                        val found = ensureRegularAlbum(
                                            target.first!!)
                                        if (albums.size > before) {
                                            createdAlbums++
                                        }
                                        found
                                    }
                                val key = EncryptedSession
                                    .albumKeys[album.id]
                                    ?: throw RuntimeException("locked")
                                val ext = name.substringAfterLast('.', "")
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
                                val takenAt = exifTakenAt(bytes)
                                    .takeIf { it > 0 }
                                    ?: entry.time.coerceAtLeast(0L)
                                val (thumbs, w, h) =
                                    withContext(Dispatchers.Default) {
                                        makeEncryptedThumbs(bytes)
                                    }
                                val fileId = EncryptedApi.uploadEncrypted(
                                    context, album, key, name, mime,
                                    bytes, thumbs, w, h,
                                    takenAt = takenAt)
                                if (target.second) {
                                    EncryptedApi.deleteFile(context, fileId)
                                }
                                seenFor(label).add(dedupeKey)
                                restored++
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            failed++
                        }
                        zip.closeEntry()
                    }
                }
                busy = null
                loadAll()
                showToast(buildString {
                    append("השחזור הסתיים: $restored תמונות")
                    if (createdAlbums > 0) {
                        append(", $createdAlbums אלבומים חדשים")
                    }
                    if (skipped > 0) append(", $skipped כבר היו כאן")
                    if (failed > 0) append(", $failed נכשלו")
                })
            } catch (e: CancellationException) {
                busy = null; throw e
            } catch (_: Throwable) {
                busy = null
                showToast("השחזור נכשל. בדוק שהקובץ תקין ונסה שוב")
            }
        }
    }

    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importZip(uri)
    }

    BackHandler(enabled = unlocked) {
        when {
            zipMappingOpen -> zipMappingOpen = false
            viewerOpen -> viewerOpen = false
            menuOpen -> menuOpen = false
            categoryDialogAlbum != null -> categoryDialogAlbum = null
            newCategoryOpen -> newCategoryOpen = false
            renameCategory != null -> renameCategory = null
            deleteCategory != null -> deleteCategory = null
            selected.isNotEmpty() -> selected = emptySet()
            manageId != null -> manageId = null
            settingsOpen -> {
                if (settingsPage != SettingsPage.Main) {
                    settingsPage = SettingsPage.Main
                } else settingsOpen = false
            }
            trashMode != null -> {
                if (trashMode == "private") closePrivate()
                else trashMode = null
            }
            openAlbumId != null -> {
                val album = albums.firstOrNull { it.id == openAlbumId }
                if (album?.kind == "private") closePrivate()
                else openAlbumId = null
            }
            searchOpen -> { searchOpen = false; query = "" }
            else -> lockGallery()
        }
    }

    val screenKey = when {
        !unlocked -> "locked"
        zipMappingOpen -> "zip-mapping"
        settingsOpen -> "settings:$settingsPage"
        manageId != null -> "manage:$manageId"
        trashMode != null -> "trash:$trashMode"
        openAlbumId != null -> "album:$openAlbumId"
        else -> "tab:$tab"
    }
    // מעבר מסכים אחיד (תיקון 1.21.3): AnimatedContent עושה crossfade
    // אמיתי — המסך הישן יוצר (fadeOut) והחדש נכנס (fadeIn) באותה עקומה,\n    // בלי פריים שבו ה-alpha הישן נשאר על התוכן החדש (ה"רפאים") ובלי
    // snap אחרי החלפת התוכן (הקפיצה). החלקה עדינה it/14 כך שהכותרת
    // לא טסת יותר מדי. משך קצר ואחיד בכל המסכים.
    val screenTransition = remember {
        (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
            slideInVertically(tween(240,
                easing = FastOutSlowInEasing)) { it / 14 }) togetherWith
        (fadeOut(tween(150, easing = FastOutSlowInEasing)) +
            slideOutVertically(tween(200,
                easing = FastOutSlowInEasing)) { it / 14 })
    }
    // מצבי גלילה פר-מסך (1.21.3): נשמרים ברמת ההורה כך שחזרה מאלבום/
    // טאב/סל לא תקפץ לראש הרשימה.
    val gridStates = remember { mutableMapOf<String, LazyGridState>() }
    val listStates = remember { mutableMapOf<String, LazyListState>() }

    Box(Modifier.fillMaxSize().background(NB)) {
        if (!unlocked) {
            // מסך נעילה (1.21.2): רקע שחור נקי בלי כרטיס, ויזואל מרכזי
            // עם הילה כחולה, כותרת גדולה, ושדה/כפתור pill מלאי רוחב.
            Column(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .imePadding()
                .padding(horizontal = 32.dp)
                .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(56.dp))
                // הילה רכה מאחורי הטבעת (blur על gradient רדיאלי).
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(230.dp)
                            .blur(46.dp)
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        NAccent.copy(alpha = 0.5f),
                                        NAccent.copy(alpha = 0.16f),
                                        Color.Transparent
                                    )
                                ),
                                CircleShape
                            )
                    )
                    // טבעת: עיגול עם gradient כסוף-כהה וגבול זוהר.
                    Box(
                        Modifier
                            .size(150.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(
                                listOf(Color(0xFF2B2B31), Color(0xFF131316))
                            ))
                            .border(
                                1.5.dp,
                                Brush.linearGradient(
                                    listOf(
                                        Color(0x77FFFFFF),
                                        NAccent.copy(alpha = 0.6f),
                                        Color(0x22FFFFFF)
                                    )
                                ),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Lock, null,
                            tint = Color(0xFFE9E9EE),
                            modifier = Modifier.size(56.dp))
                    }
                }
                Spacer(Modifier.height(36.dp))
                Text("הגלריה נעולה", color = NTxt, fontSize = 30.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("שלום ${info?.displayName ?: ""}. הסיסמה פותחת " +
                    "את כל האלבומים והתמונות.",
                    color = NDim, fontSize = 15.sp,
                    textAlign = TextAlign.Center)
                Spacer(Modifier.height(32.dp))
                // שדה סיסמה pill מלא־רוחב.
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; unlockError = null },
                    label = { Text("סיסמה", color = NDim) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(percent = 50),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NAccent,
                        unfocusedBorderColor = Coss.BorderStrong,
                        focusedContainerColor = Coss.Muted,
                        unfocusedContainerColor = Coss.Muted,
                        focusedTextColor = NTxt, unfocusedTextColor = NTxt,
                        cursorColor = NAccent),
                    modifier = Modifier.fillMaxWidth()
                )
                if (unlockError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(unlockError!!, color = NDanger, fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(20.dp))
                // כפתור pill מלא־רוחב בצבע המבטא.
                val unlockInteraction = remember { MutableInteractionSource() }
                val unlockPressed by unlockInteraction.collectIsPressedAsState()
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(percent = 50))
                        .background(
                            if (password.isEmpty()) Coss.Muted
                            else if (unlockPressed) Color(0xFF2F78E6)
                            else NAccent
                        )
                        .clickable(
                            enabled = password.isNotEmpty(),
                            interactionSource = unlockInteraction,
                            indication = null
                        ) {
                            scope.launch {
                                val master = withContext(Dispatchers.Default) {
                                    Account.masterKeyWithPassword(context, password)
                                }
                                if (master == null) {
                                    unlockError = "הסיסמה לא נכונה"
                                } else {
                                    unlockError = null
                                    unlockWith(master, password)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("פתח את הגלריה", fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (password.isNotEmpty()) Color.White
                        else Coss.Dim)
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { recoveryOpen = true }) {
                    Text("שכחת סיסמה?", color = NAccent)
                }
                Spacer(Modifier.height(24.dp))
            }
        } else {
            AnimatedContent(
                targetState = screenKey,
                transitionSpec = { screenTransition },
                label = "screen"
            ) { screen ->
                // רקע אטום לכל מסך: במהלך ה-crossfade המסך הנכנס מסתיר
                // את הישן במקום לחשוף דרכו (ה"רפאים" של הגריד/האלבומים).
                Column(Modifier.fillMaxSize().background(NB)) {
                when {
                    screen == "zip-mapping" -> {
                        ZipMappingScreen(
                            albums = albums,
                            ensureAlbum = { name ->
                                ensureRegularAlbum(name)
                            },
                            onAlbumsChanged = { loadAll() },
                            onBack = { zipMappingOpen = false },
                            showToast = { showToast(it) }
                        )
                    }
                    screen.startsWith("settings:") -> {
                        // קריאת העמוד מתוך המפתח (לא מה-state החי) כדי
                        // שהמסך הישן לא "יזנק" לעמוד החדש באמצע המעבר.
                        val page = SettingsPage.values().firstOrNull {
                            it.name ==
                                screen.removePrefix("settings:")
                        } ?: SettingsPage.Main
                        Row(Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            NGlassButton(Icons.Outlined.ChevronRight, "חזרה") {
                                if (settingsPage != SettingsPage.Main) {
                                    settingsPage = SettingsPage.Main
                                } else settingsOpen = false
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(page.title, color = NTxt,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold)
                        }
                        var serverText by remember {
                            mutableStateOf(Account.server(context))
                        }
                        var cacheTick by remember { mutableIntStateOf(0) }
                        val cacheSize by produceState(0L, cacheTick) {
                            value = withContext(Dispatchers.IO) {
                                ImageLoader.cacheSizeBytes() +
                                    EncThumbCache.size(context)
                            }
                        }
                        LazyColumn(
                            state = listStates.getOrPut(
                                "settings:$page") {
                                LazyListState()
                            },
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 44.dp)) {
                            when (page) {
                                SettingsPage.Main -> item {
                                    SettingsAccountHeader(
                                        info?.displayName ?: "—") {
                                        settingsPage = SettingsPage.Account
                                    }
                                    SettingsCluster {
                                        SettingsNavRow(Icons.Outlined.Lock,
                                            Color(0xFF7B61FF),
                                            "סיסמה ושחזור") {
                                            settingsPage =
                                                SettingsPage.Password
                                        }
                                        SettingsDivider()
                                        SettingsNavRow(
                                            Icons.Outlined.PhotoLibrary,
                                            Color(0xFF34C759), "תצוגה") {
                                            settingsPage =
                                                SettingsPage.Display
                                        }
                                    }
                                    SettingsCluster {
                                        SettingsNavRow(Icons.Outlined.Wifi,
                                            Color(0xFF2E7CF6),
                                            "שרת וחיבור") {
                                            settingsPage =
                                                SettingsPage.Connection
                                        }
                                        SettingsDivider()
                                        SettingsNavRow(
                                            Icons.Outlined.CloudUpload,
                                            Color(0xFFFF7A59),
                                            "גיבוי ושחזור") {
                                            settingsPage =
                                                SettingsPage.Backup
                                        }
                                    }
                                    SettingsCluster {
                                        SettingsNavRow(Icons.Outlined.Cached,
                                            Color(0xFF00A8A8), "מטמון") {
                                            settingsPage =
                                                SettingsPage.Cache
                                        }
                                        SettingsDivider()
                                        SettingsNavRow(Icons.Outlined.Info,
                                            Color(0xFF8E8E93), "אודות") {
                                            settingsPage =
                                                SettingsPage.About
                                        }
                                    }
                                }
                                SettingsPage.Account -> item {
                                    SettingsGroup("חשבון", topPadding = 8.dp) {
                                        SettingsRow("משתמש",
                                            info?.displayName ?: "—")
                                        SettingsDivider()
                                        SettingsRow("יציאה מהחשבון",
                                            "בחזרה בוחרים משתמש " +
                                                "ומקלידים סיסמה") {
                                            TextButton(onClick = {
                                                scope.launch {
                                                    Account.revokeSession(
                                                        context)
                                                }
                                                lockGallery()
                                                EncThumbCache
                                                    .clearDisk(context)
                                                GalleryListCache
                                                    .clear(context)
                                                Account.signOut(context)
                                                onSignOut()
                                            }) {
                                                Text("צא", color = NDanger)
                                            }
                                        }
                                    }
                                }
                                SettingsPage.Password -> item {
                                    SettingsGroup("סיסמה ושחזור",
                                        topPadding = 8.dp) {
                                        AccountSettingsSection(
                                            onCreateAccount = {})
                                    }
                                }
                                SettingsPage.Display -> item {
                                    SettingsGroup("תצוגה", topPadding = 8.dp) {
                                        SettingsRow("צפיפות גריד",
                                            "אפשר גם בצביטה על הגריד") {
                                            Segmented(listOf(3, 4, 5), cols) {
                                                setCols(it)
                                            }
                                        }
                                    }
                                }
                                SettingsPage.Connection -> item {
                                    SettingsGroup("שרת וחיבור",
                                        topPadding = 8.dp) {
                                        SettingsBlock {
                                            Text("כתובת שרת", color = NTxt,
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.SemiBold)
                                            Text("השרת שלך, דרך ה-Tailscale " +
                                                "שבאפליקציה או של המכשיר",
                                                color = NDim, fontSize = 13.sp,
                                                modifier = Modifier.padding(top = 3.dp))
                                            Spacer(Modifier.height(12.dp))
                                            Row(verticalAlignment =
                                                Alignment.CenterVertically,
                                                horizontalArrangement =
                                                    Arrangement.spacedBy(10.dp)) {
                                                androidx.compose.runtime
                                                    .CompositionLocalProvider(
                                                        LocalLayoutDirection provides
                                                            LayoutDirection.Ltr) {
                                                    OutlinedTextField(
                                                        value = serverText,
                                                        onValueChange = {
                                                            serverText = it
                                                        },
                                                        singleLine = true,
                                                        placeholder = {
                                                            Text(
                                                                "http://100.x.x.x:8769",
                                                                color = NDim)
                                                        },
                                                        keyboardOptions =
                                                            KeyboardOptions(
                                                                keyboardType =
                                                                    KeyboardType.Uri),
                                                        modifier = Modifier.weight(1f),
                                                        colors =
                                                            OutlinedTextFieldDefaults
                                                                .colors(
                                                                    focusedBorderColor =
                                                                        NAccent,
                                                                    unfocusedBorderColor =
                                                                        Color(0xFF3A3A40),
                                                                    focusedTextColor =
                                                                        NTxt,
                                                                    unfocusedTextColor =
                                                                        NTxt,
                                                                    cursorColor = NAccent)
                                                    )
                                                }
                                                Box(Modifier.clip(
                                                    RoundedCornerShape(999.dp))
                                                    .background(NAccent)
                                                    .clickable {
                                                        val addr = Account
                                                            .normalizeServer(serverText)
                                                        if (addr != null) {
                                                            serverText = addr
                                                            Account.setServer(
                                                                context, addr)
                                                            showToast(
                                                                "כתובת השרת נשמרה")
                                                            loadAll()
                                                        } else showToast(
                                                            "כתובת שרת לא תקינה")
                                                    }
                                                    .padding(horizontal = 20.dp,
                                                        vertical = 11.dp)) {
                                                    Text("שמור", color = Color.White)
                                                }
                                            }
                                        }
                                        SettingsDivider()
                                        TsnetSettingsSection { showToast(it) }
                                    }
                                }
                                SettingsPage.Backup -> item {
                                    AutoBackupSection(
                                        provision = {
                                            provisionAutoBackup()
                                        },
                                        onToast = { showToast(it) }
                                    )
                                    SettingsGroup("העלאה ושחזור",
                                        topPadding = 8.dp) {
                                        SettingsRow(
                                            "העלאת קבצים מרובים (ZIP)",
                                            "מיפוי תיקיות לאלבומים, " +
                                                "העלאה ברקע, היסטוריה " +
                                                "וביטול העלאה") {
                                            TextButton(onClick = {
                                                zipMappingOpen = true
                                            }) {
                                                Text("פתח", color = NAccent)
                                            }
                                        }
                                        SettingsDivider()
                                        SettingsRow("שחזור",
                                            "לא פעיל כרגע") {
                                            TextButton(onClick = {},
                                                enabled = false) {
                                                Text("בקרוב",
                                                    color = NDim)
                                            }
                                        }
                                    }
                                }
                                SettingsPage.Cache -> item {
                                    SettingsGroup("מטמון", topPadding = 8.dp) {
                                        SettingsRow(
                                            "מטמון ממוזערות בטלפון",
                                            formatCacheBytes(cacheSize)) {
                                            TextButton(onClick = {
                                                ImageLoader.clearCache()
                                                EncThumbCache
                                                    .clearDisk(context)
                                                EncThumbCache.memory.clear()
                                                cacheTick++
                                                showToast("המטמון נוקה")
                                            }) {
                                                Text("נקה", color = NAccent)
                                            }
                                        }
                                    }
                                }
                                SettingsPage.About -> item {
                                    SettingsGroup("אודות", topPadding = 8.dp) {
                                        SettingsRow("גרסה", appVersionName(context))
                                    }
                                }
                            }
                        }
                    }
                    screen.startsWith("manage:") -> {
                        val manageAlbum = albums.firstOrNull {
                            it.id == screen.removePrefix("manage:")
                        } ?: return@Column
                        AlbumManage(
                            album = manageAlbum,
                            items = itemsFor(manageAlbum),
                            onBack = { manageId = null },
                            onSaveMeta = { updated ->
                                scope.launch {
                                    try {
                                        val key = EncryptedSession
                                            .albumKeys[updated.id]
                                            ?: throw RuntimeException("locked")
                                        val meta = EncryptedCrypto.encrypt(key,
                                            albumMetaJson(updated).toString()
                                                .toByteArray(Charsets.UTF_8))
                                        EncryptedApi.updateAlbumMeta(
                                            context, updated.id, meta)
                                        albums = albums.map {
                                            if (it.id == updated.id) updated
                                            else it
                                        }
                                        showToast("נשמר")
                                    } catch (e: Exception) {
                                        showToast("השמירה נכשלה")
                                    }
                                }
                            },
                            onAddPhoto = {
                                manageId = null
                                openAlbumId = manageAlbum.id
                                startUpload(manageAlbum)
                            },
                            onClearFavorites = {
                                val favItems = itemsFor(manageAlbum)
                                removeLocally(favItems)
                                scope.launch {
                                    try {
                                        EncryptedApi.trashFiles(context,
                                            favItems.map { it.file.id })
                                        showToast("המועדפים נוקו")
                                    } catch (e: Exception) {
                                        showToast("הניקוי נכשל")
                                    }
                                    quietRefresh(listOf(manageAlbum.id))
                                }
                            },
                            onLockPrivate = {
                                manageId = null; closePrivate()
                            },
                            onPrivateTrash = {
                                manageId = null; loadTrash(true)
                            },
                            onToast = { showToast(it) },
                            onSharingChanged = { loadAll() }
                        )
                    }
                    screen.startsWith("trash:") -> {
                        val privateTrash =
                            screen.removePrefix("trash:") == "private"
                        Row(Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            NGlassButton(Icons.Outlined.ChevronRight, "חזרה") {
                                if (privateTrash) closePrivate()
                                else trashMode = null
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(if (privateTrash) "סל האלבום הפרטי"
                                    else "סל מיחזור",
                                    color = NTxt, fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold)
                                Text("${trashItems.size} תמונות",
                                    color = NDim, fontSize = 13.sp)
                            }
                            if (trashItems.isNotEmpty()) {
                                NGlassButton(Icons.Outlined.DeleteOutline,
                                    "רוקן סל") { confirmEmptyTrash = true }
                            }
                        }
                        if (trashItems.isEmpty() && busy == null) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Text("סל המיחזור ריק.", color = NDim)
                            }
                        } else {
                            NPhotoGrid(trashItems, cols, grouped = false,
                                state = gridStates.getOrPut(
                                    "trash:$trashMode") {
                                    LazyGridState()
                                },
                                selected = selected,
                                favoriteIds = favoriteSourceIds,
                                onCols = { setCols(it) },
                                onTap = { item, i ->
                                    if (selected.isNotEmpty()) {
                                        selected = if (item.file.id in selected)
                                            selected - item.file.id
                                            else selected + item.file.id
                                    } else openViewer(trashItems, i)
                                },
                                onLong = { item ->
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.LongPress)
                                    selected = selected + item.file.id
                                })
                        }
                    }
                    screen.startsWith("album:") -> {
                        val openAlbum = albums.firstOrNull {
                            it.id == screen.removePrefix("album:")
                        } ?: return@Column
                        val items = itemsFor(openAlbum)
                        Row(Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            NGlassButton(Icons.Outlined.ChevronRight, "חזרה") {
                                if (openAlbum.kind == "private") closePrivate()
                                else openAlbumId = null
                                selected = emptySet()
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(openAlbum.displayName, color = NTxt,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                                Text("${items.size} תמונות" +
                                    if (openAlbum.isShared) " · משותף" else "",
                                    color = NDim, fontSize = 13.sp)
                            }
                            if (openAlbum.canUpload &&
                                openAlbum.kind != "favorites") {
                                NGlassButton(Icons.Outlined.CloudUpload,
                                    "העלה תמונה") {
                                    startUpload(openAlbum)
                                }
                                Spacer(Modifier.width(8.dp))
                            }
                            NGlassButton(Icons.Outlined.MoreVert,
                                "ניהול אלבום") { manageId = openAlbum.id }
                        }
                        if (items.isEmpty() && !loading) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                Text("אין כאן תמונות עדיין.\n" +
                                    "אפשר להעלות תמונה בכפתור ההעלאה למעלה.",
                                    color = NDim, textAlign = TextAlign.Center)
                            }
                        } else {
                            NPhotoGrid(items, cols, grouped = false,
                                state = gridStates.getOrPut(
                                    "album:${openAlbum.id}") {
                                    LazyGridState()
                                },
                                selected = selected,
                                favoriteIds = favoriteSourceIds,
                                onCols = { setCols(it) },
                                onTap = { item, i ->
                                    if (selected.isNotEmpty()) {
                                        selected = if (item.file.id in selected)
                                            selected - item.file.id
                                            else selected + item.file.id
                                    } else openViewer(items, i)
                                },
                                onLong = { item ->
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.LongPress)
                                    selected = selected + item.file.id
                                })
                        }
                    }
                    screen == "tab:albums" -> {
                        Row(Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("אלבומים", color = NTxt, fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            NGlassButton(Icons.Outlined.Add, "אלבום חדש") {
                                newAlbumOpen = true
                            }
                        }
                        if (loading && albums.isEmpty()) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) {
                                CircularProgressIndicator(color = NAccent)
                            }
                        } else if (error != null && albums.isEmpty()) {
                            Column(Modifier.fillMaxSize().padding(24.dp),
                                horizontalAlignment =
                                    Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                Text(error!!, color = NDim,
                                    textAlign = TextAlign.Center)
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = { loadAll() }) {
                                    Text("נסה שוב")
                                }
                            }
                        } else {
                            // מועדפים תמיד מוצגים; אלבומים רגילים
                            // מסוננים לפי הקטגוריה הפעילה.
                            val visible = albums.filter {
                                it.kind == "favorites" ||
                                    (it.kind == "regular" &&
                                        (activeCategory == null ||
                                            albumCategory[it.id] ==
                                                activeCategory))
                            }.sortedBy {
                                if (it.kind == "favorites") 0 else 1
                            }
                            Column(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 14.dp),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp),
                                    verticalAlignment =
                                        Alignment.CenterVertically) {
                                    CategoryChip("הכול",
                                        activeCategory == null,
                                        onClick = {
                                            activeCategory = null
                                        })
                                    categories.forEach { cat ->
                                        CategoryChip(cat.name,
                                            activeCategory == cat.id,
                                            onClick = {
                                                activeCategory = cat.id
                                            },
                                            onLongClick = {
                                                chipMenu = cat
                                            })
                                    }
                                    CategoryChip("+", false,
                                        onClick = {
                                            categoryAfterCreate = false
                                            newCategoryOpen = true
                                        })
                                }
                                // לחיצה ארוכה על צ'יפ: ניהול הקטגוריה.
                                DropdownMenu(
                                    expanded = chipMenu != null,
                                    onDismissRequest = { chipMenu = null },
                                    containerColor = Color(0xF21F1F23),
                                    shape = RoundedCornerShape(
                                        Coss.RadiusSmall),
                                    border = androidx.compose.foundation
                                        .BorderStroke(1.dp, Coss.Border)) {
                                    chipMenu?.let { cat ->
                                        DropdownMenuItem(
                                            text = {
                                                Text("שינוי שם",
                                                    color = NTxt)
                                            },
                                            onClick = {
                                                renameCategory = cat
                                                chipMenu = null
                                            })
                                        DropdownMenuItem(
                                            text = {
                                                Text("מחיקה",
                                                    color = NDanger)
                                            },
                                            onClick = {
                                                deleteCategory = cat
                                                chipMenu = null
                                            })
                                    }
                                }
                            }
                            LazyVerticalGrid(
                                state = gridStates.getOrPut(
                                    "albums-tab") { LazyGridState() },
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(
                                    start = 16.dp, end = 16.dp, bottom = 112.dp),
                                horizontalArrangement =
                                    Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(18.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(visible, key = { it.id }) { album ->
                                    val albumItems = itemsFor(album)
                                    val cover = albumItems.firstOrNull {
                                        it.file.id == album.coverFileId
                                    } ?: albumItems.firstOrNull()
                                    Column(Modifier.combinedClickable(
                                        onClick = {
                                            openAlbumId = album.id
                                            selected = emptySet()
                                        },
                                        onLongClick = {
                                            if (album.kind == "regular") {
                                                haptic.performHapticFeedback(
                                                    HapticFeedbackType.LongPress)
                                                categoryDialogAlbum = album
                                            }
                                        }
                                    )) {
                                        Box(Modifier.fillMaxWidth()
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(NCard),
                                            contentAlignment = Alignment.Center) {
                                            if (cover != null) {
                                                EncImage(cover, "thumb800",
                                                    Modifier.fillMaxSize())
                                            } else {
                                                Icon(
                                                    if (album.kind == "favorites")
                                                        Icons.Outlined.LocalFlorist
                                                    else Icons.Outlined.PhotoLibrary,
                                                    null, tint = Color(0xFF55565C),
                                                    modifier = Modifier.size(36.dp))
                                            }
                                            if (album.isShared) {
                                                Text("משותף", color = Color.White,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .padding(8.dp)
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(Color(0x99000000))
                                                        .padding(horizontal = 8.dp,
                                                            vertical = 3.dp))
                                            }
                                            // כפתור ⋯ יחיד לניהול הקטגוריה.
                                            if (album.kind == "regular") {
                                                Box(Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(8.dp)
                                                    .size(30.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0x99000000))
                                                    .clickable {
                                                        categoryDialogAlbum = album
                                                    },
                                                    contentAlignment =
                                                        Alignment.Center) {
                                                    Icon(
                                                        Icons.Outlined.MoreVert,
                                                        "קטגוריה",
                                                        tint = Color.White,
                                                        modifier = Modifier
                                                            .size(16.dp))
                                                }
                                            }
                                        }
                                        Text(album.displayName, color = NTxt,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.fillMaxWidth()
                                                .padding(top = 7.dp))
                                        Text(albumItems.size.toString(),
                                            color = NDim, fontSize = 12.sp,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                            } // Column: שורת צ'יפים + גריד
                        }
                    }
                    else -> {
                        Row(Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("תמונות", color = NTxt, fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            NGlassButton(Icons.Outlined.CloudUpload,
                                "העלה תמונה") {
                                startUpload(albums.firstOrNull {
                                    it.kind == "main"
                                })
                            }
                            Spacer(Modifier.width(8.dp))
                            NGlassButton(Icons.Outlined.Search, "חיפוש") {
                                searchOpen = !searchOpen
                                if (!searchOpen) query = ""
                            }
                        }
                        AnimatedVisibility(searchOpen,
                            enter = expandVertically(tween(260,
                                easing = FastOutSlowInEasing)) +
                                fadeIn(tween(200)),
                            exit = shrinkVertically(tween(200)) +
                                fadeOut(tween(140))) {
                            Box(Modifier.padding(horizontal = 14.dp,
                                vertical = 4.dp)) {
                                NField(query, { query = it }, "חיפוש לפי שם")
                            }
                        }
                        val items = photoItems()
                        when {
                            loading && items.isEmpty() ->
                                Box(Modifier.fillMaxSize(), Alignment.Center) {
                                    CircularProgressIndicator(color = NAccent)
                                }
                            error != null && items.isEmpty() ->
                                Column(Modifier.fillMaxSize().padding(24.dp),
                                    horizontalAlignment =
                                        Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center) {
                                    Text(error!!, color = NDim,
                                        textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(16.dp))
                                    Button(onClick = { loadAll() }) {
                                        Text("נסה שוב")
                                    }
                                }
                            items.isEmpty() ->
                                Box(Modifier.fillMaxSize(), Alignment.Center) {
                                    Text("אין תמונות עדיין.\n" +
                                        "אפשר להעלות תמונה בכפתור ההעלאה למעלה.",
                                        color = NDim,
                                        textAlign = TextAlign.Center)
                                }
                            else -> NPhotoGrid(items, cols, grouped = true,
                                state = gridStates.getOrPut("photos") {
                                    LazyGridState()
                                },
                                selected = selected,
                                favoriteIds = favoriteSourceIds,
                                onCols = { setCols(it) },
                                onTap = { item, i ->
                                    if (selected.isNotEmpty()) {
                                        selected = if (item.file.id in selected)
                                            selected - item.file.id
                                            else selected + item.file.id
                                    } else openViewer(items, i)
                                },
                                onLong = { item ->
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.LongPress)
                                    selected = selected + item.file.id
                                })
                        }
                    }
                }
                }
            }

            // פאנל תחתון שקוף, בלי הגדרות וניהול וסל ופרטי פתוח.
            val showNav = !settingsOpen && manageId == null &&
                trashMode == null &&
                albums.firstOrNull { it.id == openAlbumId }?.kind != "private"
            AnimatedVisibility(showNav && selected.isEmpty(),
                enter = slideInVertically(tween(240,
                    easing = FastOutSlowInEasing)) { it / 3 } +
                    fadeIn(tween(200)) +
                    scaleIn(tween(240, easing = FastOutSlowInEasing),
                        initialScale = 0.97f,
                        transformOrigin = TransformOrigin(0.5f, 1f)),
                exit = slideOutVertically(tween(180,
                    easing = FastOutSlowInEasing)) { it / 4 } +
                    fadeOut(tween(140)) +
                    scaleOut(tween(180, easing = FastOutSlowInEasing),
                        targetScale = 0.97f,
                        transformOrigin = TransformOrigin(0.5f, 1f)),
                modifier = Modifier.align(Alignment.BottomCenter)) {
                Box(Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 14.dp)) {
                    Row(Modifier.clip(RoundedCornerShape(999.dp))
                        .background(NGlass)
                        .border(1.dp, Color(0x14FFFFFF),
                            RoundedCornerShape(999.dp))
                        .padding(6.dp)) {
                        NNavItem(Icons.Outlined.Image, "תמונות",
                            tab == NTab.Photos && openAlbumId == null) {
                            tab = NTab.Photos; openAlbumId = null
                        }
                        NNavItem(Icons.Outlined.Collections, "אלבומים",
                            tab == NTab.Albums || openAlbumId != null) {
                            tab = NTab.Albums; openAlbumId = null
                        }
                        NNavItem(Icons.Outlined.Menu, "תפריט", false) {
                            menuOpen = true
                        }
                    }
                }
            }
            AnimatedVisibility(selected.isNotEmpty(),
                enter = slideInVertically(tween(240,
                    easing = FastOutSlowInEasing)) { it / 3 } +
                    fadeIn(tween(200)) +
                    scaleIn(tween(240, easing = FastOutSlowInEasing),
                        initialScale = 0.97f,
                        transformOrigin = TransformOrigin(0.5f, 1f)),
                exit = slideOutVertically(tween(180,
                    easing = FastOutSlowInEasing)) { it / 4 } +
                    fadeOut(tween(140)) +
                    scaleOut(tween(180, easing = FastOutSlowInEasing),
                        targetScale = 0.97f,
                        transformOrigin = TransformOrigin(0.5f, 1f)),
                modifier = Modifier.align(Alignment.BottomCenter)) {
                val allItems = when {
                    trashMode != null -> trashItems
                    openAlbumId != null -> albums.firstOrNull {
                        it.id == openAlbumId }?.let { itemsFor(it) } ?: emptyList()
                    else -> photoItems()
                }
                val chosen = allItems.filter { it.file.id in selected }
                Box(Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 14.dp)) {
                    Row(Modifier.clip(RoundedCornerShape(999.dp))
                        .background(NGlass)
                        .border(1.dp, Color(0x14FFFFFF),
                            RoundedCornerShape(999.dp))
                        .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${selected.size}", color = NTxt,
                            modifier = Modifier.padding(horizontal = 12.dp))
                        if (trashMode != null) {
                            NNavItem(Icons.Outlined.RestoreFromTrash,
                                "שחזור", false) {
                                restoreItems(chosen)
                            }
                            NNavItem(Icons.Outlined.DeleteOutline,
                                "מחק סופית", false) {
                                permanentItems(chosen)
                            }
                        } else {
                            val myId = Account.info(context)?.userId
                            if (chosen.all {
                                    it.album.canDownload ||
                                        it.album.kind == "favorites" ||
                                        it.file.id in favoriteSourceIds
                                }) {
                                NNavItem(Icons.Outlined.FavoriteBorder,
                                    "מועדף", false) {
                                    toggleFavorites(chosen)
                                }
                            }
                            if (chosen.all { it.album.ownerId == myId }) {
                                NNavItem(Icons.Outlined.Lock, "לפרטי",
                                    false) { movePrivate(chosen) }
                                NNavItem(Icons.Outlined.DeleteOutline,
                                    "מחיקה", false) {
                                    trashItemsAction(chosen)
                                }
                            }
                        }
                        NNavItem(Icons.Outlined.Close, "ביטול", false) {
                            selected = emptySet()
                        }
                    }
                }
            }
        }

        AnimatedVisibility(menuOpen,
            enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) {
            Box(Modifier.fillMaxSize().background(Color(0x8C000000))
                .clickable(interactionSource = remember {
                    MutableInteractionSource()
                }, indication = null) { menuOpen = false })
        }
        Box(Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 104.dp, start = 14.dp, end = 14.dp),
            contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(menuOpen,
                enter = slideInVertically(tween(240,
                    easing = FastOutSlowInEasing)) { 72 } +
                    fadeIn(tween(200)) +
                    scaleIn(tween(240, easing = FastOutSlowInEasing),
                        initialScale = 0.98f,
                        transformOrigin = TransformOrigin(0.5f, 1f)),
                exit = slideOutVertically(tween(200,
                    easing = FastOutSlowInEasing)) { 72 } +
                    fadeOut(tween(160)) +
                    scaleOut(tween(200, easing = FastOutSlowInEasing),
                        targetScale = 0.98f,
                        transformOrigin = TransformOrigin(0.5f, 1f))) {
                    Row(Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0xE61F1F23))
                        .border(1.dp, Coss.BorderStrong,
                            RoundedCornerShape(28.dp))
                        .clickable(interactionSource = remember {
                            MutableInteractionSource()
                        }, indication = null) {}
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                        horizontalArrangement = Arrangement.SpaceAround) {
                        NMenuItem(Icons.Outlined.Lock, "אלבום פרטי") {
                            menuOpen = false; privateDialog = true
                        }
                        NMenuItem(Icons.Outlined.DeleteOutline, "סל מיחזור") {
                            menuOpen = false; loadTrash(false)
                        }
                        NMenuItem(Icons.Outlined.Settings, "הגדרות") {
                            menuOpen = false
                            settingsPage = SettingsPage.Main
                            settingsOpen = true
                        }
                        NMenuItem(Icons.Outlined.Lock, "נעילת גלריה") {
                            menuOpen = false; lockGallery()
                        }
                    }
            }
        }

        AnimatedVisibility(viewerOpen && viewerItems.isNotEmpty(),
            enter = fadeIn(tween(200)) +
                scaleIn(tween(240, easing = FastOutSlowInEasing),
                    initialScale = 0.97f),
            exit = fadeOut(tween(160)) +
                scaleOut(tween(200, easing = FastOutSlowInEasing),
                    targetScale = 0.97f)) {
            key(viewerItems.map { it.file.id }.hashCode()) {
                NViewer(viewerItems, viewerIndex, trashMode != null,
                    myId = Account.info(context)?.userId,
                    isFavorite = { it.file.id in favoriteSourceIds },
                    onClose = { viewerOpen = false },
                    onFavorite = { toggleFavorite(it) },
                    onPrivate = { movePrivate(listOf(it)) },
                    onTrash = { trashItemsAction(listOf(it)) },
                    onRestore = { restoreItem(it) },
                    onPermanent = { permanentItem(it) },
                    onDownload = { downloadItem(it) })
            }
        }

        AnimatedVisibility(busy != null,
            enter = slideInVertically(tween(260)) { it / 2 } +
                fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it / 2 } +
                fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter)) {
            Row(Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .padding(bottom = 92.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xE62E2E34))
                .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = NAccent,
                    modifier = Modifier.size(18.dp))
                Text(busy ?: "", color = NTxt, fontSize = 14.sp)
            }
        }
        AnimatedVisibility(toast != null,
            enter = slideInVertically(tween(260)) { it / 2 } +
                fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it / 2 } +
                fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.BottomCenter)) {
            Box(Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .padding(bottom = 92.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xE62E2E34))
                .padding(horizontal = 18.dp, vertical = 11.dp)) {
                Text(toast ?: "", color = NTxt, fontSize = 14.sp)
            }
        }
    }

    if (recoveryOpen) {
        var recovery by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }
        CossAlertDialog(onDismissRequest = { recoveryOpen = false },
            title = { Text("שכחת סיסמה?", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("הקלד את מפתח השחזור שכתבת על נייר ובחר " +
                        "סיסמה חדשה.", color = NDim)
                    NField(recovery, { recovery = it }, "מפתח שחזור")
                    NField(newPass, { newPass = it }, "סיסמה חדשה",
                        password = true)
                }
            },
            confirmButton = {
                TextButton(enabled = recovery.isNotBlank() &&
                    newPass.length >= 4, onClick = {
                    val userId = info?.userId ?: return@TextButton
                    recoveryOpen = false; busy = "משחזר…"
                    scope.launch {
                        val result = Account.login(context, userId,
                            password = "", recoveryKeyText = recovery,
                            newPassword = newPass,
                            serverAddr = Account.server(context))
                        busy = null
                        when (result) {
                            is Account.Result.Success -> {
                                val master = withContext(Dispatchers.Default) {
                                    Account.masterKeyWithPassword(
                                        context, newPass)
                                }
                                if (master != null) unlockWith(master, newPass)
                                else showToast("השחזור נכשל")
                            }
                            is Account.Result.FieldErrors ->
                                showToast("הפרטים לא נכונים")
                            is Account.Result.Failure ->
                                showToast(result.message)
                        }
                    }
                }) { Text("אפס סיסמה ופתח", color = NAccent) }
            },
            dismissButton = {
                TextButton(onClick = { recoveryOpen = false }) {
                    Text("ביטול", color = NDim)
                }
            })
    }

    if (privateDialog) {
        val priv = albums.firstOrNull { it.kind == "private" }
        if (priv != null) {
            PrivatePasswordDialog(
                setup = priv.wrappedKey == null,
                onDismiss = {
                    privateDialog = false; pendingPrivateItems = emptyList()
                },
                onConfirm = { pass ->
                    privateDialog = false; busy = "פותח אלבום פרטי…"
                    scope.launch {
                        try {
                            val pair = withContext(Dispatchers.Default) {
                                if (priv.wrappedKey == null) {
                                    val fresh = EncryptedCrypto.randomKey()
                                    fresh to EncryptedCrypto
                                        .wrapPrivateAlbumKey(pass, fresh)
                                } else {
                                    EncryptedCrypto.unwrapPrivateAlbumKey(
                                        pass, priv.wrappedKey) to null
                                }
                            }
                            if (pair.second != null) {
                                EncryptedApi.setAlbumKey(
                                    context, priv.id, pair.second!!, null)
                                albums = albums.map {
                                    if (it.id == priv.id)
                                        it.copy(wrappedKey = pair.second)
                                    else it
                                }
                            }
                            EncryptedSession.albumKeys[priv.id] = pair.first
                            privateOpen = true
                            val freshPriv = albums.first {
                                it.id == priv.id }
                            loadAlbumFiles(freshPriv)
                            repairOldThumbs(
                                (filesByAlbum[freshPriv.id]
                                    ?: emptyList()).map {
                                    PhotoItem(it, freshPriv)
                                })
                            busy = null
                            val pending = pendingPrivateItems
                            pendingPrivateItems = emptyList()
                            if (pending.isNotEmpty()) movePrivate(pending)
                            else openAlbumId = priv.id
                        } catch (e: Exception) {
                            busy = null
                            pendingPrivateItems = emptyList()
                            showToast(if (priv.wrappedKey == null)
                                "הגדרת האלבום הפרטי נכשלה"
                                else "הסיסמה לא נכונה")
                        }
                    }
                })
        } else {
            privateDialog = false
            showToast("האלבום הפרטי עוד לא נטען. נסה שוב")
        }
    }

    if (newAlbumOpen) {
        var name by remember { mutableStateOf("") }
        CossAlertDialog(onDismissRequest = { newAlbumOpen = false },
            title = { Text("אלבום חדש", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = { NField(name, { name = it }, "שם האלבום") },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val albumName = name.trim(); newAlbumOpen = false
                    val master = EncryptedSession.masterKey
                        ?: return@TextButton
                    busy = "יוצר אלבום…"
                    scope.launch {
                        try {
                            val albumKey = EncryptedCrypto.randomKey()
                            val meta = EncryptedCrypto.encrypt(albumKey,
                                JSONObject().put("name", albumName)
                                    .put("sort_new_first", true)
                                    .toString().toByteArray(Charsets.UTF_8))
                            val id = EncryptedApi.createRegularAlbum(
                                context, meta,
                                EncryptedCrypto.encrypt(master, albumKey))
                            EncryptedSession.albumKeys[id] = albumKey
                            busy = null; loadAll()
                            showToast("האלבום נוצר")
                        } catch (e: Exception) {
                            busy = null; showToast("יצירת האלבום נכשלה")
                        }
                    }
                }) { Text("צור", color = NAccent) }
            },
            dismissButton = {
                TextButton(onClick = { newAlbumOpen = false }) {
                    Text("ביטול", color = NDim)
                }
            })
    }

    if (confirmEmptyTrash) {
        val privateTrash = trashMode == "private"
        CossAlertDialog(onDismissRequest = { confirmEmptyTrash = false },
            title = { Text("לרוקן את סל המיחזור?", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = {
                Text("כל התמונות בסל יימחקו לתמיד. אי אפשר לשחזר.",
                    color = NDim)
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmptyTrash = false
                    scope.launch {
                        try {
                            EncryptedApi.emptyTrash(context, privateTrash)
                            trashItems = emptyList(); selected = emptySet()
                            showToast("הסל רוקן")
                        } catch (e: Exception) {
                            showToast("ריקון הסל נכשל")
                        }
                    }
                }) { Text("רוקן", color = NDanger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmptyTrash = false }) {
                    Text("ביטול", color = NDim)
                }
            })
    }

    // ---- דיאלוגי קטגוריות ----
    categoryDialogAlbum?.let { album ->
        AlbumCategoryDialog(
            albumName = album.displayName,
            categories = categories,
            currentCategoryId = albumCategory[album.id],
            onAssign = { catId ->
                assignAlbumCategory(album.id, catId)
                categoryDialogAlbum = null
                showToast(if (catId == null) "השיוך הוסר"
                    else "האלבום שויך לקטגוריה")
            },
            onCreateNew = {
                categoryAfterCreate = true
                newCategoryOpen = true
            },
            onDismiss = { categoryDialogAlbum = null }
        )
    }

    if (newCategoryOpen) {
        CategoryNameDialog(
            title = "קטגוריה חדשה",
            initial = "",
            confirmLabel = "צור",
            onConfirm = { name ->
                val cat = createCategory(name)
                if (cat != null) {
                    if (categoryAfterCreate) {
                        categoryDialogAlbum?.let {
                            assignAlbumCategory(it.id, cat.id)
                        }
                        showToast("הקטגוריה נוצרה והאלבום שויך אליה")
                    } else {
                        showToast("הקטגוריה נוצרה")
                    }
                    categoryDialogAlbum = null
                }
                newCategoryOpen = false
                categoryAfterCreate = false
            },
            onDismiss = {
                newCategoryOpen = false
                categoryAfterCreate = false
            }
        )
    }

    renameCategory?.let { cat ->
        CategoryNameDialog(
            title = "שינוי שם קטגוריה",
            initial = cat.name,
            confirmLabel = "שמור",
            onConfirm = { name ->
                if (renameCategoryTo(cat, name)) {
                    showToast("השם שונה")
                }
                renameCategory = null
            },
            onDismiss = { renameCategory = null }
        )
    }

    deleteCategory?.let { cat ->
        DeleteCategoryDialog(
            category = cat,
            onConfirm = {
                deleteCategoryNow(cat)
                deleteCategory = null
            },
            onDismiss = { deleteCategory = null }
        )
    }
}

private data class Quad(val a: String, val b: String,
                        val c: ByteArray, val d: Long)

private fun formatCacheBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1e3)
    else -> "$bytes B"
}

@Composable
private fun NNavItem(icon: ImageVector, label: String, selected: Boolean,
                     onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg by animateColorAsState(
        if (selected) Color(0x26FFFFFF) else Color.Transparent,
        tween(220), label = "navBg")
    val tint by animateColorAsState(
        if (selected) Color.White else Color(0xFFCFCFD4),
        tween(220), label = "navTint")
    val scale by animateFloatAsState(
        when { pressed -> 0.92f; selected -> 1.06f; else -> 1f },
        spring(dampingRatio = 0.72f), label = "navScale")
    Column(Modifier.width(76.dp).height(52.dp)
        .clip(RoundedCornerShape(999.dp))
        .background(bg)
        .clickable(interactionSource = interaction,
            indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Icon(icon, label, tint = tint,
            modifier = Modifier.size(22.dp).graphicsLayer {
                scaleX = scale; scaleY = scale
            })
        Text(label, fontSize = 11.sp, color = tint)
    }
}

@Composable
private fun NMenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f,
        spring(dampingRatio = 0.7f), label = "menuScale")
    val circle by animateColorAsState(
        if (pressed) Color(0xFF3A3A40) else Coss.Muted,
        tween(150), label = "menuCircle")
    Column(Modifier.clickable(interactionSource = interaction,
        indication = null, onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(58.dp).graphicsLayer {
                scaleX = scale; scaleY = scale
            }.clip(CircleShape)
            .background(circle)
            .border(1.dp, Coss.Border, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun PrivatePasswordDialog(
    setup: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit
) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val valid = pass.length >= 4 && (!setup || pass == confirm)
    CossAlertDialog(onDismissRequest = onDismiss,
        title = {
            Text(if (setup) "הגדר סיסמת אלבום פרטי" else "אלבום פרטי",
                color = NTxt, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (setup)
                    "זו הפעם הראשונה, אז עדיין אין סיסמה לאלבום " +
                        "הפרטי — בחר עכשיו סיסמה חדשה. היא נפרדת " +
                        "מסיסמת החשבון, לא נפתחת ממנה ולא ממפתח " +
                        "השחזור, לא נשמרת בטלפון ולא בשרת, וצריך " +
                        "להקליד אותה בכל פתיחה. אם תשכח אותה, " +
                        "תמונות האלבום הפרטי אבודות."
                    else
                    "הקלד את סיסמת האלבום הפרטי. היא לא נשמרת " +
                        "בטלפון, ולכן צריך אותה בכל פתיחה מחדש.",
                    color = NDim)
                NField(pass, { pass = it }, "סיסמת האלבום הפרטי",
                    password = true)
                if (setup) {
                    NField(confirm, { confirm = it }, "אימות סיסמה",
                        password = true)
                    if (confirm.isNotEmpty() && pass != confirm) {
                        Text("הסיסמאות לא זהות", color = NDanger)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(pass) }) {
                Text(if (setup) "הגדר ופתח" else "פתח את הפרטי",
                    color = NAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ביטול", color = NDim)
            }
        })
}

@Composable
private fun AlbumManage(
    album: EncAlbum, items: List<PhotoItem>,
    onBack: () -> Unit,
    onSaveMeta: (EncAlbum) -> Unit,
    onAddPhoto: () -> Unit,
    onClearFavorites: () -> Unit,
    onLockPrivate: () -> Unit,
    onPrivateTrash: () -> Unit,
    onToast: (String) -> Unit,
    onSharingChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(album.id) { mutableStateOf(album.displayName) }
    var members by remember(album.id) {
        mutableStateOf<List<EncMember>>(emptyList())
    }
    var confirmClear by remember { mutableStateOf(false) }
    val myId = Account.info(context)?.userId
    val isOwner = album.ownerId == myId
    val canShare = album.kind == "regular" && isOwner
    var users by remember(album.id) {
        mutableStateOf<List<EncUser>>(emptyList())
    }
    var shareOpen by remember { mutableStateOf(false) }
    var editMember by remember { mutableStateOf<EncMember?>(null) }
    var removeMember by remember { mutableStateOf<EncMember?>(null) }
    var shareBusy by remember { mutableStateOf(false) }
    var shareUser by remember { mutableStateOf<EncUser?>(null) }
    var shareUpload by remember { mutableStateOf(false) }
    var shareDownload by remember { mutableStateOf(true) }
    suspend fun reloadMembers() {
        members = runCatching {
            EncryptedApi.members(context, album.id)
        }.getOrDefault(emptyList())
    }
    LaunchedEffect(album.id) {
        reloadMembers()
        if (canShare) {
            users = runCatching {
                EncryptedApi.directoryUsers(context)
            }.getOrDefault(emptyList())
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            NGlassButton(Icons.Outlined.ChevronRight, "חזרה", onBack)
            Spacer(Modifier.width(12.dp))
            Text("ניהול אלבום", color = NTxt, fontSize = 24.sp,
                fontWeight = FontWeight.Bold)
        }
        LazyColumn(Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 44.dp)) {
            item {
                SettingsGroup("פרטי אלבום", topPadding = 8.dp) {
                    SettingsBlock {
                        if (album.kind == "regular" && isOwner) {
                            NField(name, { name = it }, "שם האלבום")
                            Spacer(Modifier.height(10.dp))
                            TextButton(enabled = name.isNotBlank() &&
                                name.trim() != album.displayName,
                                onClick = {
                                    onSaveMeta(album.copy(
                                        displayName = name.trim()))
                                }) {
                                Text("שמור שם", color = NAccent)
                            }
                        } else {
                            Text(album.displayName, color = NTxt,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold)
                        }
                    }
                    SettingsDivider()
                    SettingsRow("סוג", when (album.kind) {
                        "main" -> "גלריה כללית"
                        "favorites" -> "מועדפים"
                        "private" -> "פרטי"
                        else -> if (album.isShared) "משותף" else "אלבום"
                    })
                    SettingsDivider()
                    SettingsRow("תמונות", items.size.toString())
                    SettingsDivider()
                    SettingsRow("סדר לפי ישן/חדש",
                        if (album.sortNewFirst) "חדש קודם" else "ישן קודם") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(true to "חדש קודם",
                                false to "ישן קודם").forEach { (value, label) ->
                                Box(Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(if (album.sortNewFirst == value)
                                        Color.White else Color(0xFF2E2E34))
                                    .clickable(enabled = isOwner) {
                                        if (album.sortNewFirst != value) {
                                            onSaveMeta(album.copy(
                                                sortNewFirst = value))
                                        }
                                    }
                                    .padding(horizontal = 12.dp,
                                        vertical = 7.dp)) {
                                    Text(label, fontSize = 13.sp,
                                        color = if (album.sortNewFirst == value)
                                            Color.Black else NTxt)
                                }
                            }
                        }
                    }
                    if (items.isNotEmpty()) {
                        SettingsDivider()
                        SettingsRow("תמונת כיסוי", "לחץ להחלפה") {
                            val cover = items.firstOrNull {
                                it.file.id == album.coverFileId
                            } ?: items.first()
                            Box(Modifier.size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = isOwner) {
                                    val idx = items.indexOf(cover)
                                    val next = items[(idx + 1) % items.size]
                                    onSaveMeta(album.copy(
                                        coverFileId = next.file.id))
                                }) {
                                EncImage(cover, "thumb200",
                                    Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
            item {
                SettingsGroup("חברים והרשאות") {
                    if (album.kind != "regular") {
                        SettingsRow("חברים",
                            "אין חברים באלבום הזה. רק אתה רואה אותו.")
                    } else if (members.isEmpty()) {
                        SettingsRow("חברים", "טוען…")
                    } else {
                        members.forEachIndexed { index, member ->
                            if (index > 0) SettingsDivider()
                            val isAlbumOwner = member.userId == album.ownerId
                            SettingsRow(
                                member.name +
                                    if (isAlbumOwner) " (בעלים)" else "",
                                when {
                                    member.canUpload &&
                                        member.canDownload ->
                                        "צפייה, העלאה והורדה"
                                    member.canUpload -> "צפייה והעלאה"
                                    member.canDownload -> "צפייה והורדה"
                                    else -> "צפייה בלבד"
                                } + if (!isAlbumOwner &&
                                    member.fingerprint.isNotBlank())
                                    " · טביעת אצבע ${member.fingerprint}"
                                else "") {
                                if (canShare && !isAlbumOwner) {
                                    TextButton(
                                        enabled = !shareBusy,
                                        onClick = {
                                            shareUpload = member.canUpload
                                            shareDownload =
                                                member.canDownload
                                            editMember = member
                                        }) {
                                        Text("הרשאות", color = NAccent)
                                    }
                                    TextButton(
                                        enabled = !shareBusy,
                                        onClick = {
                                            removeMember = member
                                        }) {
                                        Text("הסר", color = NDanger)
                                    }
                                }
                            }
                        }
                        if (canShare) {
                            SettingsDivider()
                            SettingsRow("הזמן חבר",
                                "צפייה תמיד; העלאה והורדה לבחירתך") {
                                TextButton(
                                    enabled = !shareBusy,
                                    onClick = { shareOpen = true }) {
                                    Text("הזמן", color = NAccent)
                                }
                            }
                        } else if (!isOwner) {
                            SettingsDivider()
                            SettingsRow("שיתוף",
                                "רק בעל האלבום יכול לשתף ולהסיר חברים")
                        }
                    }
                }
            }
            item {
                SettingsGroup("פעולות") {
                    SettingsRow("הוסף תמונה",
                        if (album.canUpload) ""
                        else "אין לך הרשאת העלאה לאלבום הזה") {
                        TextButton(onClick = onAddPhoto,
                            enabled = album.canUpload) {
                            Text("הוסף",
                                color = if (album.canUpload) NAccent
                                else NDim)
                        }
                    }
                    if (album.kind == "favorites") {
                        SettingsDivider()
                        SettingsRow("נקה מועדפים",
                            "התמונות נשארות באלבומים שלהן") {
                            TextButton(onClick = { confirmClear = true }) {
                                Text("נקה", color = NDanger)
                            }
                        }
                    }
                    if (album.kind == "private") {
                        SettingsDivider()
                        SettingsRow("סל האלבום הפרטי",
                            "נראה רק כשהפרטי פתוח") {
                            TextButton(onClick = onPrivateTrash) {
                                Text("פתח", color = NAccent)
                            }
                        }
                        SettingsDivider()
                        SettingsRow("נעל עכשיו",
                            "בפתיחה הבאה צריך סיסמה שוב") {
                            TextButton(onClick = onLockPrivate) {
                                Text("נעל", color = NAccent)
                            }
                        }
                    }
                }
            }
        }
    }

    if (shareOpen) {
        val candidates = users.filter { u ->
            u.userId != myId && members.none { it.userId == u.userId }
        }
        CossAlertDialog(onDismissRequest = { shareOpen = false },
            title = { Text("הזמן חבר לאלבום", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    if (candidates.isEmpty()) {
                        Text("אין עוד משתמשים בשרת שאפשר להזמין. " +
                            "חבר צריך קודם ליצור חשבון בגלריה.",
                            color = NDim)
                    } else {
                        candidates.forEach { u ->
                            Row(Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (shareUser?.userId == u.userId)
                                        Color(0xFF2E2E34)
                                    else Color.Transparent)
                                .clickable { shareUser = u }
                                .padding(horizontal = 12.dp,
                                    vertical = 10.dp),
                                verticalAlignment =
                                    Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(u.name, color = NTxt,
                                        fontWeight = FontWeight.SemiBold)
                                    Text("טביעת אצבע ${u.fingerprint}",
                                        color = NDim, fontSize = 12.sp)
                                }
                                if (shareUser?.userId == u.userId) {
                                    Text("✓", color = NAccent)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("צפייה תמיד. מחיקה תמיד רק של הבעלים.",
                            color = NDim, fontSize = 13.sp)
                        Row(Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("העלאה", color = NTxt,
                                modifier = Modifier.weight(1f))
                            Switch(checked = shareUpload,
                                onCheckedChange = { shareUpload = it })
                        }
                        Row(Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("הורדת מקור", color = NTxt,
                                modifier = Modifier.weight(1f))
                            Switch(checked = shareDownload,
                                onCheckedChange = { shareDownload = it })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = shareUser != null && !shareBusy,
                    onClick = {
                        val user = shareUser ?: return@TextButton
                        val key = EncryptedSession.albumKeys[album.id]
                        if (key == null) {
                            onToast("האלבום לא פתוח עדיין")
                            return@TextButton
                        }
                        shareBusy = true
                        scope.launch {
                            try {
                                EncryptedApi.shareAlbum(
                                    context, album.id, key, user,
                                    shareUpload, shareDownload)
                                shareOpen = false; shareUser = null
                                reloadMembers(); onSharingChanged()
                                onToast("האלבום שותף עם ${user.name}")
                            } catch (e: Exception) {
                                onToast("השיתוף נכשל")
                            }
                            shareBusy = false
                        }
                    }) {
                    Text(if (shareBusy) "משתף…" else "שתף",
                        color = NAccent)
                }
            },
            dismissButton = {
                TextButton(onClick = { shareOpen = false }) {
                    Text("ביטול", color = NDim)
                }
            })
    }
    editMember?.let { member ->
        CossAlertDialog(onDismissRequest = { editMember = null },
            title = { Text("הרשאות ${member.name}", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("צפייה תמיד. מחיקה תמיד רק של הבעלים.",
                        color = NDim, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("העלאה", color = NTxt,
                            modifier = Modifier.weight(1f))
                        Switch(checked = shareUpload,
                            onCheckedChange = { shareUpload = it })
                    }
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("הורדת מקור", color = NTxt,
                            modifier = Modifier.weight(1f))
                        Switch(checked = shareDownload,
                            onCheckedChange = { shareDownload = it })
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !shareBusy, onClick = {
                    val user = users.firstOrNull {
                        it.userId == member.userId
                    }
                    val key = EncryptedSession.albumKeys[album.id]
                    if (user == null || key == null) {
                        onToast("האלבום לא פתוח עדיין")
                        return@TextButton
                    }
                    shareBusy = true
                    scope.launch {
                        try {
                            EncryptedApi.shareAlbum(
                                context, album.id, key, user,
                                shareUpload, shareDownload)
                            editMember = null
                            reloadMembers(); onSharingChanged()
                            onToast("ההרשאות עודכנו")
                        } catch (e: Exception) {
                            onToast("עדכון ההרשאות נכשל")
                        }
                        shareBusy = false
                    }
                }) { Text("שמור", color = NAccent) }
            },
            dismissButton = {
                TextButton(onClick = { editMember = null }) {
                    Text("ביטול", color = NDim)
                }
            })
    }
    removeMember?.let { member ->
        CossAlertDialog(onDismissRequest = { removeMember = null },
            title = { Text("להסיר את ${member.name}?", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = {
                Text("הגישה לאלבום תיסגר ומפתח האלבום יוחלף, " +
                    "כך שהמפתח הישן לא יפתח תמונות מהשרת. " +
                    "תמונות שכבר הורדו לטלפון שלו נשארות אצלו.",
                    color = NDim)
            },
            confirmButton = {
                TextButton(enabled = !shareBusy, onClick = {
                    val key = EncryptedSession.albumKeys[album.id]
                    if (key == null) {
                        onToast("האלבום לא פתוח עדיין")
                        return@TextButton
                    }
                    shareBusy = true
                    scope.launch {
                        try {
                            val metaPlain = JSONObject()
                                .put("name", album.displayName)
                                .put("sort_new_first",
                                    album.sortNewFirst)
                                .put("cover_file_id", album.coverFileId)
                                .toString().toByteArray(Charsets.UTF_8)
                            val newKey =
                                EncryptedApi.removeMemberWithRotation(
                                    context, album, key,
                                    member.userId, metaPlain)
                            EncryptedSession.albumKeys[album.id] = newKey
                            key.fill(0)
                            removeMember = null
                            reloadMembers(); onSharingChanged()
                            onToast("${member.name} הוסר מהאלבום")
                        } catch (e: Exception) {
                            onToast("ההסרה נכשלה")
                        }
                        shareBusy = false
                    }
                }) {
                    Text(if (shareBusy) "מסיר…" else "הסר",
                        color = NDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { removeMember = null }) {
                    Text("ביטול", color = NDim)
                }
            })
    }
    if (confirmClear) {
        CossAlertDialog(onDismissRequest = { confirmClear = false },
            title = { Text("לנקות מועדפים?", color = NTxt,
                fontWeight = FontWeight.Bold) },
            text = {
                Text("התמונות יישארו באלבומים שלהן.",
                    color = NDim)
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false; onClearFavorites()
                }) { Text("נקה", color = NDanger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("ביטול", color = NDim)
                }
            })
    }
}
