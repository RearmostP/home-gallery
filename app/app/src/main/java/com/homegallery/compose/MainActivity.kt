package com.rearmostp.homegallery.compose

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset as UiOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val Bg = Color.Black
private val SurfaceCard = Color(0xFF17171A)
private val Glass = Color(0xB826262A)
private val GlassSheet = Color(0xE62E2E34)
private val Txt = Color(0xFFF5F5F7)
private val Dim = Color(0xFFA7A7AD)
private val Accent = Color(0xFF3E8BFF)
private val HeartPink = Color(0xFFFF5B7F)
private val Danger = Color(0xFFFF6B6B)

private val HebrewMonths = listOf(
    "בינואר", "בפברואר", "במרץ", "באפריל", "במאי", "ביוני",
    "ביולי", "באוגוסט", "בספטמבר", "באוקטובר", "בנובמבר", "בדצמבר"
)

private fun dateLabel(mtimeSec: Long): String {
    if (mtimeSec <= 0) return ""
    val cal = Calendar.getInstance().apply { timeInMillis = mtimeSec * 1000 }
    val now = Calendar.getInstance()
    fun dayStart(c: Calendar) = Calendar.getInstance().apply {
        set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val diffDays = ((dayStart(now) - dayStart(cal)) / 86400000L).toInt()
    if (diffDays == 0) return "היום"
    if (diffDays == 1) return "אתמול"
    val base = "${cal.get(Calendar.DAY_OF_MONTH)} ${HebrewMonths[cal.get(Calendar.MONTH)]}"
    return if (cal.get(Calendar.YEAR) != now.get(Calendar.YEAR)) {
        "$base ${cal.get(Calendar.YEAR)}"
    } else base
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
    bytes >= 1_000 -> "%.0f KB".format(bytes / 1e3)
    else -> "$bytes B"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ImageLoader.init(this)
        val prefs = getSharedPreferences("gallery", MODE_PRIVATE)
        Api.base = prefs.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER
        // צומת tsnet מוטמע: אם המתג נשאר דלוק, מתחבר אוטומטית מהמצב השמור.
        GalleryTsnet.init(this)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            GalleryTsnet.autoStart(this@MainActivity)
        }
        BackupScheduler.onAppStart(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Bg, surface = SurfaceCard,
                    onBackground = Txt, onSurface = Txt, primary = Accent
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(color = Bg, modifier = Modifier.fillMaxSize()) {
                        AppRoot()
                    }
                }
            }
        }
    }
}

/** תמונה מהשרת עם הופעה רכה (fade) כשנטענת מהמטמון או מהרשת. */
@Composable
private fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholder: Color = SurfaceCard
) {
    val bitmap by produceState<Bitmap?>(null, url) {
        // כשל טעינה/פענוח (כולל OOM) = placeholder, לא קריסת אפליקציה.
        value = try {
            ImageLoader.load(url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (bitmap != null) 1f else 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "imgFade"
    )
    Box(modifier.background(placeholder)) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
            )
        }
    }
}

@Composable
private fun GlassIconButton(
    icon: ImageVector,
    description: String,
    size: Int = 42,
    iconSize: Int = 21,
    tint: Color = Txt,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(Glass)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = tint, modifier = Modifier.size(iconSize.dp))
    }
}

/** מעבר מסך עדין בסגנון סמסונג: fade + scale קל + עלייה קטנה. */
@Composable
private fun ScreenEnter(screenKey: String, content: @Composable () -> Unit) {
    key(screenKey) {
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val alpha by animateFloatAsState(
            if (shown) 1f else 0f, tween(280, easing = FastOutSlowInEasing), label = "screenAlpha"
        )
        val scale by animateFloatAsState(
            if (shown) 1f else 0.985f, tween(320, easing = FastOutSlowInEasing), label = "screenScale"
        )
        val rise by animateDpAsState(
            if (shown) 0.dp else 12.dp, tween(320, easing = FastOutSlowInEasing), label = "screenRise"
        )
        val density = LocalDensity.current
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                translationY = with(density) { rise.toPx() }
            }
        ) { content() }
    }
}

@Composable
private fun TopBar(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            title, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Txt,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        actions()
    }
}

@Composable
private fun SearchBar(visible: Boolean, query: String, onQuery: (String) -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { -it / 2 },
        exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1C1C1F))
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Search, null, tint = Dim, modifier = Modifier.size(20.dp))
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("חיפוש לפי שם", color = Dim) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = Txt,
                    unfocusedTextColor = Txt,
                    cursorColor = Accent
                )
            )
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Outlined.Close, "נקה", tint = Dim,
                    modifier = Modifier.size(20.dp).clickable { onQuery("") }
                )
            }
        }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Photos("תמונות", Icons.Outlined.Image),
    Albums("אלבומים", Icons.Outlined.Collections),
    Collections("אוספים", Icons.Outlined.GridView)
}

/** לשוניות צפות שקופות עם מחוון שמחליק בעדינות, כמו בסמסונג. */
@Composable
private fun BottomNav(
    selectedIndex: Int,
    onTab: (Tab) -> Unit,
    onMenu: () -> Unit
) {
    val itemWidth = 76.dp
    val indicatorX by animateDpAsState(
        targetValue = if (selectedIndex >= 0) itemWidth * selectedIndex else 0.dp,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "navIndicator"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Glass)
                .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(999.dp))
                .padding(6.dp)
        ) {
            if (selectedIndex >= 0) {
                Box(
                    Modifier
                        .offset(x = -indicatorX)
                        .width(itemWidth)
                        .height(52.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x26FFFFFF))
                )
            }
            Row {
                Tab.entries.forEachIndexed { i, tab ->
                    NavItem(tab.icon, tab.label, selectedIndex == i, itemWidth) { onTab(tab) }
                }
                NavItem(Icons.Outlined.Menu, "תפריט", false, itemWidth, onMenu)
            }
        }
    }
}

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val tint by animateColorAsState(
        if (selected) Color.White else Color(0xFFCFCFD4), tween(220), label = "navTint"
    )
    val iconScale by animateFloatAsState(
        if (selected) 1.08f else 1f,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "navIconScale"
    )
    Column(
        modifier = Modifier
            .width(width)
            .height(52.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            icon, label, tint = tint,
            modifier = Modifier.size(22.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
        )
        Text(label, fontSize = 11.sp, color = tint)
    }
}

/** כפתור פעולה בעיגול/גלולה צפה (בחירה מרובה וצופה). */
@Composable
private fun PillAction(
    icon: ImageVector,
    label: String,
    tint: Color = Color(0xFFECECF0),
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(21.dp))
        Text(label, fontSize = 11.sp, color = tint)
    }
}

@Composable
private fun ActionPill(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Glass)
            .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(999.dp))
            .padding(6.dp),
        content = content
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    file: GFile,
    cols: Int,
    selected: Boolean,
    selectionMode: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    val scale by animateFloatAsState(
        if (selected) 0.86f else 1f,
        spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "cellScale"
    )
    val radius by animateDpAsState(
        if (selected) 14.dp else 0.dp, tween(220, easing = FastOutSlowInEasing), label = "cellRadius"
    )
    Box(
        Modifier
            .aspectRatio(1f)
            .combinedClickable(onClick = onTap, onLongClick = onLongPress)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(radius))
        ) {
            RemoteImage(
                url = Api.thumbUrl(file, if (cols <= 3) 800 else 200),
                modifier = Modifier.fillMaxSize()
            )
        }
        if (file.favorite) {
            Box(Modifier.align(Alignment.BottomStart).padding(5.dp)) {
                Icon(
                    Icons.Filled.Favorite, null, tint = Color(0x66000000),
                    modifier = Modifier.size(16.dp).offset(x = 0.5.dp, y = 0.5.dp)
                )
                Icon(Icons.Filled.Favorite, "מועדף", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        AnimatedVisibility(
            visible = selectionMode,
            enter = fadeIn(tween(160)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.6f),
            exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.6f),
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) Accent else Color(0x66000000))
                    .border(2.dp, if (selected) Accent else Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

private sealed interface GridEntry {
    data class Header(val label: String) : GridEntry
    data class Photo(val file: GFile, val index: Int) : GridEntry
}

/** גריד תמונות עם כותרות תאריך וצביטה לצפיפות (2–7 עמודות). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(
    files: List<GFile>,
    cols: Int,
    grouped: Boolean,
    selected: Set<String>,
    header: (@Composable () -> Unit)?,
    onColsChange: (Int) -> Unit,
    onTap: (GFile, Int) -> Unit,
    onLongPress: (GFile) -> Unit
) {
    val entries = remember(files, grouped) {
        val list = mutableListOf<GridEntry>()
        var lastLabel: String? = null
        files.forEachIndexed { i, f ->
            if (grouped) {
                val label = dateLabel(f.mtime)
                if (label != lastLabel) {
                    lastLabel = label
                    list.add(GridEntry.Header(label))
                }
            }
            list.add(GridEntry.Photo(f, i))
        }
        list
    }
    val colsState = rememberUpdatedState(cols)
    val haptic = LocalHapticFeedback.current
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(bottom = 108.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 2.dp)
            .pointerInput(Unit) {
                // צביטה: שני אצבעות משנות צפיפות, אצבע אחת נשארת לגלילה.
                awaitPointerEventScope {
                    var startDist = 0f
                    var startCols = colsState.value
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size >= 2) {
                            val d = (pressed[0].position - pressed[1].position).getDistance()
                            if (startDist == 0f) {
                                startDist = d
                                startCols = colsState.value
                            } else if (d > 0f) {
                                val ratio = d / startDist
                                val delta = when {
                                    ratio < 0.72f -> 2
                                    ratio < 0.88f -> 1
                                    ratio > 1.38f -> -2
                                    ratio > 1.14f -> -1
                                    else -> 0
                                }
                                val target = (startCols + delta).coerceIn(2, 7)
                                if (target != colsState.value) {
                                    onColsChange(target)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    startDist = d
                                    startCols = target
                                }
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            startDist = 0f
                        }
                    }
                }
            }
    ) {
        if (header != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") { header() }
        }
        items(
            entries,
            key = { e ->
                when (e) {
                    is GridEntry.Header -> "h:${e.label}"
                    is GridEntry.Photo -> "p:${e.file.key}"
                }
            },
            span = { e -> if (e is GridEntry.Header) GridItemSpan(maxLineSpan) else GridItemSpan(1) }
        ) { entry ->
            when (entry) {
                is GridEntry.Header -> Text(
                    entry.label,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFE8E8EA),
                    modifier = Modifier
                        .animateItem(
                            placementSpec = spring(
                                dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow
                            )
                        )
                        .padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 8.dp)
                )
                is GridEntry.Photo -> Box(
                    Modifier.animateItem(
                        placementSpec = spring(
                            dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow
                        )
                    )
                ) {
                    PhotoCell(
                        file = entry.file,
                        cols = cols,
                        selected = entry.file.key in selected,
                        selectionMode = selected.isNotEmpty(),
                        onTap = { onTap(entry.file, entry.index) },
                        onLongPress = { onLongPress(entry.file) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCard(
    name: String,
    count: Int,
    coverUrl: String?,
    icon: ImageVector,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.96f else 1f,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "albumPress"
    )
    Column(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1C1C20)),
            contentAlignment = Alignment.Center
        ) {
            if (coverUrl != null) {
                RemoteImage(coverUrl, Modifier.fillMaxSize())
            } else {
                Icon(icon, null, tint = Color(0xFF55565C), modifier = Modifier.size(34.dp))
            }
        }
        Text(
            name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Txt,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp)
        )
        Text(
            count.toString(), fontSize = 12.sp, color = Dim, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 1.dp)
        )
    }
}

/** גיליון תחתון שקוף עם אנימציית עלייה רכה. */
@Composable
private fun BottomSheetOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(180)),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x66000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(340, easing = FastOutSlowInEasing)) { it } +
                fadeIn(tween(240)),
            exit = slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { it } +
                fadeOut(tween(180))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(GlassSheet)
                    .border(
                        1.dp, Color(0x1CFFFFFF),
                        RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0x40FFFFFF))
                )
                Spacer(Modifier.height(14.dp))
                content()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** פריט תפריט קטן: עיגול 46dp, אייקון 20dp (קטן מהגרסה הקודמת). */
@Composable
private fun MenuItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.92f else 1f,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "menuPress"
    )
    Column(
        modifier = Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color(0x1AFFFFFF)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Text(label, fontSize = 11.sp, color = Color(0xFFECECF0), maxLines = 1)
    }
}

@Composable
private fun SheetRow(
    icon: ImageVector,
    label: String,
    sub: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = if (danger) Danger else Txt, modifier = Modifier.size(22.dp))
        Text(
            label, fontSize = 16.sp, color = if (danger) Danger else Txt,
            modifier = Modifier.weight(1f)
        )
        if (sub != null) Text(sub, fontSize = 13.sp, color = Dim)
    }
}

/** עמוד צופה: החלקה בין תמונות (pager), צביטה לזום, הקשה כפולה, גרירה בזום. */
@Composable
private fun ZoomablePage(file: GFile, onTap: () -> Unit, onScaleChange: (Float) -> Unit) {
    val scope = rememberCoroutineScope()
    val scale = remember(file.key) { Animatable(1f) }
    val offset = remember(file.key) { Animatable(UiOffset.Zero, UiOffset.VectorConverter) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffset(o: UiOffset, s: Float): UiOffset {
        if (s <= 1f || size == IntSize.Zero) return UiOffset.Zero
        val maxX = size.width * (s - 1f) / 2f
        val maxY = size.height * (s - 1f) / 2f
        return UiOffset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(file.key) {
                awaitPointerEventScope {
                    var prevDist = 0f
                    var prevCentroid = UiOffset.Zero
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val pressed = event.changes.filter { it.pressed }
                        when {
                            pressed.size >= 2 -> {
                                val dist = (pressed[0].position - pressed[1].position).getDistance()
                                val centroid = (pressed[0].position + pressed[1].position) / 2f
                                if (prevDist > 0f && dist > 0f) {
                                    val newScale = (scale.value * dist / prevDist).coerceIn(1f, 4f)
                                    scope.launch {
                                        scale.snapTo(newScale)
                                        offset.snapTo(
                                            clampOffset(
                                                offset.value + (centroid - prevCentroid), newScale
                                            )
                                        )
                                    }
                                    onScaleChange(newScale)
                                }
                                prevDist = dist
                                prevCentroid = centroid
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            pressed.size == 1 && scale.value > 1.01f -> {
                                val change = pressed[0]
                                if (change.positionChanged()) {
                                    val delta = change.position - change.previousPosition
                                    scope.launch {
                                        offset.snapTo(clampOffset(offset.value + delta, scale.value))
                                    }
                                    change.consume()
                                }
                                prevDist = 0f
                            }
                            else -> prevDist = 0f
                        }
                    }
                }
            }
            .pointerInput(file.key) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        scope.launch {
                            if (scale.value > 1.01f) {
                                launch { scale.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
                                launch {
                                    offset.animateTo(
                                        UiOffset.Zero, tween(280, easing = FastOutSlowInEasing)
                                    )
                                }
                                onScaleChange(1f)
                            } else {
                                scale.animateTo(2.2f, tween(300, easing = FastOutSlowInEasing))
                                onScaleChange(2.2f)
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        RemoteImage(
            url = Api.thumbUrl(file, 1600),
            contentScale = ContentScale.Fit,
            placeholder = Color.Transparent,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                translationX = offset.value.x
                translationY = offset.value.y
            }
        )
    }
}

@Composable
private fun Viewer(
    files: List<GFile>,
    initialIndex: Int,
    session: Int,
    inTrash: Boolean,
    onPageChanged: (Int) -> Unit,
    onClose: () -> Unit,
    onDownload: (GFile) -> Unit,
    onFavorite: (GFile) -> Unit,
    onHideToggle: (GFile) -> Unit,
    onMove: (GFile) -> Unit,
    onDelete: (GFile) -> Unit,
    onRestore: (GFile) -> Unit,
    onDeletePermanent: (GFile) -> Unit
) {
    key(session) {
        val pagerState = rememberPagerState(
            initialPage = initialIndex.coerceIn(0, (files.size - 1).coerceAtLeast(0)),
            pageCount = { files.size }
        )
        var chrome by remember { mutableStateOf(true) }
        var currentScale by remember { mutableStateOf(1f) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(pagerState) {
            snapshotFlow { pagerState.currentPage }.collect { page ->
                onPageChanged(page)
                currentScale = 1f
                // טעינה מוקדמת של שכנים
                listOf(page - 1, page + 1).forEach { j ->
                    files.getOrNull(j)?.let { n ->
                        scope.launch { ImageLoader.load(Api.thumbUrl(n, 1600)) }
                    }
                }
            }
        }

        val current = files.getOrNull(pagerState.currentPage)
        Box(Modifier.fillMaxSize().background(Bg)) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = currentScale <= 1.01f,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                files.getOrNull(page)?.let { f ->
                    ZoomablePage(
                        file = f,
                        onTap = { chrome = !chrome },
                        onScaleChange = { s -> if (page == pagerState.currentPage) currentScale = s }
                    )
                }
            }

            AnimatedVisibility(
                visible = chrome && current != null,
                enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { -it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 2 },
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))
                        )
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassIconButton(Icons.Outlined.ChevronRight, "חזרה") { onClose() }
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            current?.let { dateLabel(it.mtime) } ?: "",
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Txt
                        )
                        Text(
                            current?.let {
                                (if (it.album == MAIN_ALBUM) "הגלריה הראשית" else it.album) +
                                    " · " + it.name
                            } ?: "",
                            fontSize = 12.5.sp, color = Dim, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    GlassIconButton(Icons.Outlined.Download, "הורדה") {
                        current?.let(onDownload)
                    }
                }
            }

            AnimatedVisibility(
                visible = chrome && current != null,
                enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(200)) { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Box(
                    Modifier
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 16.dp)
                ) {
                    ActionPill {
                        val f = current
                        if (f != null) {
                            if (inTrash) {
                                PillAction(Icons.Outlined.RestoreFromTrash, "שחזור") { onRestore(f) }
                                PillAction(Icons.Outlined.Delete, "מחק לתמיד", Danger) {
                                    onDeletePermanent(f)
                                }
                            } else {
                                val favTint by animateColorAsState(
                                    if (f.favorite) HeartPink else Color(0xFFECECF0),
                                    tween(200), label = "favTint"
                                )
                                PillAction(
                                    if (f.favorite) Icons.Filled.Favorite
                                    else Icons.Outlined.FavoriteBorder,
                                    "מועדף", favTint
                                ) { onFavorite(f) }
                                PillAction(
                                    if (f.hidden) Icons.Outlined.Visibility
                                    else Icons.Outlined.VisibilityOff,
                                    if (f.hidden) "הצג" else "הסתר"
                                ) { onHideToggle(f) }
                                PillAction(
                                    Icons.AutoMirrored.Outlined.DriveFileMove, "העבר"
                                ) { onMove(f) }
                                PillAction(Icons.Outlined.Delete, "מחיקה") { onDelete(f) }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val SettingsCardColor = Color(0xFF17171A)
private val SettingsDividerColor = Color(0x14FFFFFF)

/**
 * קבוצת הגדרות בסגנון סמסונג: כותרת קטנה מעל כרטיס מעוגל אחד,
 * והשורות בתוכו מופרדות בקו דק (SettingsDivider), לא כרטיס לכל שורה.
 * בלי מסגרת עדינה סביב הפאנל, ופאנל קטן ב-15% (תיקון שRearmostP שמר
 * ב-2026-12-24 לעדכון הבא).
 */
@Composable
internal fun SettingsGroup(
    title: String,
    topPadding: androidx.compose.ui.unit.Dp = 26.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(top = topPadding)
    ) {
        Text(
            title, fontSize = 12.5.sp, color = Dim,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 5.dp, bottom = 7.dp)
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(17.dp))
                .background(SettingsCardColor),
            content = content
        )
    }
}

/** קו הפרדה דק בין שורות באותה קבוצה, עם שוליים כמו בסמסונג. */
@Composable
internal fun SettingsDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp)
            .height(0.7.dp)
            .background(SettingsDividerColor)
    )
}

/** בלוק תוכן חופשי בתוך כרטיס קבוצה (שדה כתובת, סטטוס וכדומה). */
@Composable
internal fun SettingsBlock(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 14.dp),
        content = content
    )
}

@Composable
internal fun SettingsRow(title: String, sub: String, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Txt)
            if (sub.isNotBlank()) {
                Text(
                    sub, fontSize = 13.sp, color = Dim,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
        }
        trailing()
    }
}

@Composable
internal fun Segmented(options: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFF26262B))
            .padding(3.dp)
    ) {
        options.forEach { opt ->
            val bg by animateColorAsState(
                if (opt == selected) Color.White else Color.Transparent, tween(200),
                label = "segBg"
            )
            val fg by animateColorAsState(
                if (opt == selected) Color.Black else Dim, tween(200), label = "segFg"
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(bg)
                    .clickable { onSelect(opt) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    opt.toString(), fontSize = 13.5.sp, color = fg,
                    fontWeight = if (opt == selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf("") }
    CossAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = Txt, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label, color = Dim) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFF3A3A40),
                    focusedTextColor = Txt, unfocusedTextColor = Txt, cursorColor = Accent
                )
            )
        },
        confirmButton = {
            TextButton(
                onClick = { if (text.isNotBlank()) onConfirm(text.trim()) },
                enabled = text.isNotBlank()
            ) { Text(confirmLabel, color = Accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("ביטול", color = Dim) }
        }
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    CossAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = Txt, fontWeight = FontWeight.Bold) },
        text = { Text(text, color = Dim) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(confirmLabel, color = Danger) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("ביטול", color = Dim) }
        }
    )
}

private sealed interface SubScreen {
    val key: String
    data class Album(val name: String) : SubScreen { override val key get() = "album:$name" }
    data object Favorites : SubScreen { override val key = "favorites" }
    data object Hidden : SubScreen { override val key = "hidden" }
    data object Trash : SubScreen { override val key = "trash" }
    data object Recent : SubScreen { override val key = "recent" }
    data object Settings : SubScreen { override val key = "settings" }
    data object Encrypted : SubScreen { override val key = "encrypted" }
}

private enum class SheetKind { Menu, Move }
private enum class ConfirmKind { EmptyTrash, PermanentSelected, PermanentViewer }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryApp(onCreateAccount: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val prefs = remember { context.getSharedPreferences("gallery", android.content.Context.MODE_PRIVATE) }

    var tab by remember { mutableStateOf(Tab.Photos) }
    var sub by remember { mutableStateOf<SubScreen?>(null) }
    var files by remember { mutableStateOf<List<GFile>>(emptyList()) }
    var albumsData by remember { mutableStateOf<AlbumsData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var cols by remember { mutableIntStateOf(prefs.getInt("cols", 4).coerceIn(2, 7)) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }

    var viewerFiles by remember { mutableStateOf<List<GFile>>(emptyList()) }
    var viewerIndex by remember { mutableIntStateOf(0) }
    var viewerSession by remember { mutableIntStateOf(0) }
    var viewerVisible by remember { mutableStateOf(false) }

    var sheet by remember { mutableStateOf<SheetKind?>(null) }
    var sheetContent by remember { mutableStateOf(SheetKind.Menu) }
    var pendingMove by remember { mutableStateOf<List<GFile>>(emptyList()) }
    var moveFromViewer by remember { mutableStateOf(false) }
    var newAlbumOpen by remember { mutableStateOf(false) }
    var newAlbumFromMove by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<ConfirmKind?>(null) }
    var confirmFile by remember { mutableStateOf<GFile?>(null) }

    var toastMsg by remember { mutableStateOf<String?>(null) }
    var toastSeq by remember { mutableIntStateOf(0) }
    var uploadingMsg by remember { mutableStateOf<String?>(null) }
    var uploadTarget by remember { mutableStateOf(MAIN_ALBUM) }

    fun toast(msg: String) {
        toastMsg = msg
        toastSeq++
    }
    LaunchedEffect(toastSeq) {
        if (toastMsg != null) {
            delay(2400)
            toastMsg = null
        }
    }

    val currentKey = sub?.key ?: "tab:${tab.name}"
    val isPhotoScreen = sub is SubScreen.Album || sub == SubScreen.Favorites ||
        sub == SubScreen.Hidden || sub == SubScreen.Trash || sub == SubScreen.Recent ||
        (sub == null && tab == Tab.Photos)
    val grouped = (sub == null && tab == Tab.Photos) || sub == SubScreen.Recent
    val filtered = remember(files, query) {
        if (query.isBlank()) files
        else files.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }
    val selectedFiles = remember(files, selected) { files.filter { it.key in selected } }

    fun setCols(c: Int) {
        cols = c.coerceIn(2, 7)
        prefs.edit().putInt("cols", cols).apply()
    }

    suspend fun load() {
        loading = true
        try {
            // אם צומת ה-tsnet דלוק אבל עוד מתחבר (הפעלת אפליקציה),
            // מחכים לו במקום ליפול לחיבור המכשיר ולהיכשל בשקט.
            if (GalleryTsnet.isEnabled(context) &&
                !GalleryTsnet.status(force = true).isConnected
            ) {
                GalleryTsnet.ensureConnected(context, waitMs = 20_000)
            }
            when (val s = sub) {
                is SubScreen.Album -> files = Api.albumFiles(s.name)
                SubScreen.Favorites -> files = Api.special("favorites")
                SubScreen.Hidden -> files = Api.special("hidden")
                SubScreen.Trash -> files = Api.special("trash")
                SubScreen.Recent -> files = Api.timeline().take(60)
                SubScreen.Settings -> albumsData = Api.albums()
                SubScreen.Encrypted -> Unit // מסך מוצפן טוען בעצמו מ-8769
                null -> when (tab) {
                    Tab.Photos -> files = Api.timeline()
                    Tab.Albums, Tab.Collections -> albumsData = Api.albums()
                }
            }
            error = null
            try {
                albumsData = Api.albums()
            } catch (_: Exception) {
            }
        } catch (e: Exception) {
            error = e.message
            if (files.isNotEmpty() || albumsData != null) toast("אין חיבור לשרת הגלריה")
        }
        loading = false
    }

    LaunchedEffect(currentKey) {
        query = ""
        searchOpen = false
        selected = emptySet()
        if (isPhotoScreen) files = emptyList()
    }
    LaunchedEffect(currentKey, refreshTick) { load() }

    // שרת לא מגיב (למשל מרכז המחשוב כבוי): מנסים שוב לבד כל 15 שניות,
    // כדי שהתמונות יחזרו מיד כשהוא עולה, בלי שהמשתמש ילחץ "נסה שוב".
    LaunchedEffect(error) {
        if (error != null) {
            delay(15_000)
            refreshTick++
        }
    }

    fun openSheet(kind: SheetKind) {
        sheetContent = kind
        sheet = kind
        if (kind == SheetKind.Move && albumsData == null) {
            scope.launch { try { albumsData = Api.albums() } catch (_: Exception) {} }
        }
    }

    fun doFilesAction(list: List<GFile>, msg: String, block: suspend (GFile) -> Unit) {
        scope.launch {
            try {
                list.forEach { block(it) }
                toast(msg)
                selected = emptySet()
                refreshTick++
            } catch (e: Exception) {
                toast("הפעולה נכשלה. בדוק חיבור לשרת")
            }
        }
    }

    fun doMove(list: List<GFile>, target: String) {
        val fromViewer = moveFromViewer
        scope.launch {
            try {
                val moved = list.map { Api.move(it, target) }
                if (fromViewer && moved.isNotEmpty()) {
                    val oldKey = list.first().key
                    viewerFiles = viewerFiles.map { if (it.key == oldKey) moved.first() else it }
                }
                toast("הועבר")
                selected = emptySet()
                refreshTick++
            } catch (e: Exception) {
                toast("ההעברה נכשלה. בדוק חיבור לשרת")
            }
        }
    }

    fun toggleSelect(f: GFile) {
        selected = if (f.key in selected) selected - f.key else selected + f.key
    }

    fun openViewer(list: List<GFile>, index: Int) {
        viewerFiles = list
        viewerIndex = index
        viewerSession++
        viewerVisible = true
    }

    // העלאה
    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val target = uploadTarget
        scope.launch {
            // שלוש במקביל, כמו בגיבוי; כשל של אחת לא עוצר את השאר.
            val done = AtomicInteger(0)
            val failed = AtomicInteger(0)
            uploadingMsg = "מעלה 0 מתוך ${uris.size}…"
            try {
            coroutineScope {
                val semaphore = Semaphore(3)
                uris.map { uri ->
                    async {
                        semaphore.withPermit {
                            try {
                                val name = withContext(Dispatchers.IO) {
                                    var n: String? = null
                                    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                        if (idx >= 0 && c.moveToFirst()) n = c.getString(idx)
                                    }
                                    n ?: "IMG_${System.currentTimeMillis()}.jpg"
                                }
                                val bytes = withContext(Dispatchers.IO) {
                                    // תקרה כמו בגיבוי: קובץ ענק לא יפיל
                                    // את האפליקציה ב-OOM בשלוש העלאות במקביל.
                                    var size = -1L
                                    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                                        val idx = c.getColumnIndex(OpenableColumns.SIZE)
                                        if (idx >= 0 && c.moveToFirst() && !c.isNull(idx)) {
                                            size = c.getLong(idx)
                                        }
                                    }
                                    if (size > 95L * 1024 * 1024) {
                                        throw RuntimeException("file too large")
                                    }
                                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                } ?: throw RuntimeException("read failed")
                                if (bytes.size > 95 * 1024 * 1024) {
                                    throw RuntimeException("file too large")
                                }
                                Api.upload(target, name, bytes)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                // כולל OutOfMemoryError מקריאה/gzip:
                                // תמונה אחת נכשלת, האפליקציה לא קורסת.
                                failed.incrementAndGet()
                            } finally {
                                val d = done.incrementAndGet()
                                withContext(Dispatchers.Main) {
                                    uploadingMsg = "מעלה $d מתוך ${uris.size}…"
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
            val ok = uris.size - failed.get()
            when {
                failed.get() == 0 ->
                    toast(if (ok == 1) "התמונה הועלתה" else "$ok תמונות הועלו")
                ok > 0 -> toast("$ok הועלו, ${failed.get()} נכשלו. בדוק חיבור לשרת")
                else -> toast("ההעלאה נכשלה. בדוק חיבור לשרת")
            }
            if (ok > 0) refreshTick++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                toast("ההעלאה נכשלה. בדוק חיבור לשרת")
            } finally {
                uploadingMsg = null
            }
        }
    }

    fun startUpload() {
        uploadTarget = (sub as? SubScreen.Album)?.name ?: MAIN_ALBUM
        uploadLauncher.launch("image/*")
    }

    fun download(f: GFile) {
        scope.launch {
            try {
                val bytes = Api.downloadBytes(f)
                withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT < 29) throw RuntimeException("old android")
                    val mime = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(f.name.substringAfterLast('.', "").lowercase())
                        ?: "image/jpeg"
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, f.name)
                        put(MediaStore.Images.Media.MIME_TYPE, mime)
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/גלריה")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val uri = context.contentResolver.insert(
                        MediaStore.Images.Media.getContentUri(
                            MediaStore.VOLUME_EXTERNAL_PRIMARY
                        ), values
                    ) ?: throw RuntimeException("insert failed")
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    context.contentResolver.update(uri, values, null, null)
                }
                toast("נשמר לגלריית הטלפון")
            } catch (e: Exception) {
                toast("ההורדה נכשלה")
            }
        }
    }

    BackHandler(
        enabled = viewerVisible || sheet != null || selected.isNotEmpty() || sub != null
    ) {
        when {
            viewerVisible -> viewerVisible = false
            sheet != null -> sheet = null
            selected.isNotEmpty() -> selected = emptySet()
            sub != null -> sub = null
        }
    }

    Box(Modifier.fillMaxSize().background(Bg)) {
        ScreenEnter(currentKey) {
            Column(Modifier.fillMaxSize()) {
                val albumSub = sub as? SubScreen.Album
                when {
                    sub == SubScreen.Encrypted -> {
                        // אלבומים מוצפנים: כספת + אלבום פרטי במפתח
                        // מיוחד בכל פתיחה. יציאה מהמסך נועלת הכול.
                        EncryptedAlbumsScreen(onToast = { toast(it) })
                    }

                    albumSub != null -> {
                        PullToRefreshBox(
                            isRefreshing = refreshing,
                            onRefresh = {
                                scope.launch { refreshing = true; load(); refreshing = false }
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            PhotoGrid(
                                files = filtered, cols = cols, grouped = false,
                                selected = selected,
                                header = {
                                    Column {
                                        Box(Modifier.fillMaxWidth().height(300.dp)) {
                                            files.firstOrNull()?.let { cover ->
                                                RemoteImage(
                                                    Api.thumbUrl(cover, 800),
                                                    Modifier.fillMaxSize()
                                                )
                                            }
                                            Box(
                                                Modifier.fillMaxSize().background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            Color(0x73000000), Color.Transparent,
                                                            Color.Transparent, Color(0xCC000000)
                                                        )
                                                    )
                                                )
                                            )
                                            Row(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .windowInsetsPadding(WindowInsets.statusBars)
                                                    .padding(14.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                GlassIconButton(
                                                    Icons.Outlined.ChevronRight, "חזרה"
                                                ) { sub = null }
                                                Spacer(Modifier.weight(1f))
                                                GlassIconButton(Icons.Outlined.Search, "חיפוש") {
                                                    searchOpen = !searchOpen
                                                }
                                                Spacer(Modifier.width(6.dp))
                                                GlassIconButton(
                                                    Icons.Outlined.FileUpload, "העלאה"
                                                ) { startUpload() }
                                            }
                                            Column(
                                                Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .padding(bottom = 18.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Text(
                                                    albumSub.name, fontSize = 28.sp,
                                                    fontWeight = FontWeight.Bold, color = Txt
                                                )
                                                Text(
                                                    "${files.size} תמונות", fontSize = 14.sp,
                                                    color = Color(0xFFD8D8DC)
                                                )
                                            }
                                        }
                                        SearchBar(searchOpen, query) { query = it }
                                    }
                                },
                                onColsChange = { setCols(it) },
                                onTap = { f, i ->
                                    if (selected.isNotEmpty()) toggleSelect(f)
                                    else openViewer(filtered, i)
                                },
                                onLongPress = { f ->
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    toggleSelect(f)
                                }
                            )
                        }
                    }

                    sub == SubScreen.Settings -> {
                        TopBar("הגדרות")
                        SettingsContent(
                            albumsData = albumsData,
                            cols = cols,
                            onCols = { setCols(it) },
                            onSaveServer = { addr ->
                                Api.base = addr
                                prefs.edit().putString("server", addr).apply()
                                toast("כתובת השרת נשמרה")
                                refreshTick++
                            },
                            onToast = { toast(it) },
                            onCreateAccount = onCreateAccount
                        )
                    }

                    sub == null && (tab == Tab.Albums || tab == Tab.Collections) -> {
                        TopBar(if (tab == Tab.Albums) "אלבומים" else "אוספים") {
                            if (tab == Tab.Albums) {
                                GlassIconButton(Icons.Outlined.Add, "אלבום חדש") {
                                    newAlbumFromMove = false
                                    newAlbumOpen = true
                                }
                            }
                            GlassIconButton(Icons.Outlined.Search, "חיפוש") {
                                searchOpen = !searchOpen
                            }
                            GlassIconButton(Icons.Outlined.FileUpload, "העלאה") { startUpload() }
                        }
                        SearchBar(searchOpen, query) { query = it }
                        PullToRefreshBox(
                            isRefreshing = refreshing,
                            onRefresh = {
                                scope.launch { refreshing = true; load(); refreshing = false }
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            AlbumsContent(
                                tab = tab,
                                data = albumsData,
                                query = query,
                                loading = loading,
                                error = error,
                                onRetry = { refreshTick++ },
                                onOpen = { sub = it },
                                onDeleteAlbum = { name ->
                                    scope.launch {
                                        try {
                                            Api.deleteAlbum(name)
                                            toast("האלבום נמחק")
                                            load()
                                        } catch (e: Exception) {
                                            toast("מחיקת האלבום נכשלה")
                                        }
                                    }
                                }
                            )
                        }
                    }

                    else -> {
                        val title = when (sub) {
                            SubScreen.Favorites -> "מועדפים"
                            SubScreen.Hidden -> "מוסתרות מהראשית"
                            SubScreen.Trash -> "סל מיחזור"
                            SubScreen.Recent -> "אחרונים"
                            else -> "תמונות"
                        }
                        TopBar(title) {
                            if (sub == SubScreen.Trash && files.isNotEmpty()) {
                                GlassIconButton(Icons.Outlined.DeleteOutline, "רוקן סל") {
                                    confirm = ConfirmKind.EmptyTrash
                                }
                            }
                            GlassIconButton(Icons.Outlined.Search, "חיפוש") {
                                searchOpen = !searchOpen
                            }
                            GlassIconButton(Icons.Outlined.FileUpload, "העלאה") { startUpload() }
                        }
                        SearchBar(searchOpen, query) { query = it }
                        PullToRefreshBox(
                            isRefreshing = refreshing,
                            onRefresh = {
                                scope.launch { refreshing = true; load(); refreshing = false }
                            },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            when {
                                loading && files.isEmpty() -> Box(
                                    Modifier.fillMaxSize(), contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = Accent)
                                }
                                error != null && files.isEmpty() -> ErrorState(error) {
                                    refreshTick++
                                }
                                filtered.isEmpty() -> EmptyState(
                                    when (sub) {
                                        SubScreen.Favorites -> "אין מועדפים עדיין.\nסמן תמונה בלב כדי להוסיף."
                                        SubScreen.Hidden ->
                                            "אין תמונות מוסתרות.\nהסתר תמונה והיא תופיע כאן, לא בראשית."
                                        SubScreen.Trash -> "סל המיחזור ריק."
                                        else -> "אין תמונות כאן עדיין.\nהעלה תמונות עם כפתור ההעלאה."
                                    }
                                )
                                else -> PhotoGrid(
                                    files = filtered, cols = cols, grouped = grouped,
                                    selected = selected, header = null,
                                    onColsChange = { setCols(it) },
                                    onTap = { f, i ->
                                        if (selected.isNotEmpty()) toggleSelect(f)
                                        else openViewer(filtered, i)
                                    },
                                    onLongPress = { f ->
                                        haptic.performHapticFeedback(
                                            HapticFeedbackType.LongPress
                                        )
                                        toggleSelect(f)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // סרגל בחירה מרובה
        AnimatedVisibility(
            visible = selected.isNotEmpty() && !viewerVisible,
            enter = fadeIn(tween(200)) +
                slideInVertically(tween(280, easing = FastOutSlowInEasing)) { -it },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(GlassSheet)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                GlassIconButton(Icons.Outlined.Close, "סגור בחירה") { selected = emptySet() }
                Text(
                    "${selected.size} נבחרו", fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                    color = Txt, modifier = Modifier.weight(1f)
                )
                GlassIconButton(Icons.Filled.Check, "בחר הכול") {
                    selected = filtered.map { it.key }.toSet()
                }
            }
        }

        // ניווט תחתון / פעולות בחירה. בהגדרות הפאנל מוסתר לגמרי,
        // כמו בהגדרות סמסונג; חוזרים עם כפתור החזרה של המכשיר.
        Box(Modifier.align(Alignment.BottomCenter)) {
            AnimatedVisibility(
                visible = selected.isEmpty() && !viewerVisible &&
                    sub != SubScreen.Settings,
                enter = fadeIn(tween(220)) +
                    slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 2 }
            ) {
                BottomNav(
                    selectedIndex = when {
                        sub == null -> tab.ordinal
                        sub is SubScreen.Album -> Tab.Albums.ordinal
                        else -> -1
                    },
                    onTab = { tab = it; sub = null },
                    onMenu = { openSheet(SheetKind.Menu) }
                )
            }
            AnimatedVisibility(
                visible = selected.isNotEmpty() && !viewerVisible &&
                    sub != SubScreen.Settings,
                enter = fadeIn(tween(220)) +
                    slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 2 }
            ) {
                Box(
                    Modifier
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 14.dp)
                ) {
                    ActionPill {
                        if (sub == SubScreen.Trash) {
                            PillAction(Icons.Outlined.RestoreFromTrash, "שחזור") {
                                doFilesAction(selectedFiles, "שוחזר") { Api.restore(it) }
                            }
                            PillAction(Icons.Outlined.Delete, "מחק לתמיד", Danger) {
                                confirm = ConfirmKind.PermanentSelected
                            }
                        } else {
                            PillAction(Icons.Outlined.FavoriteBorder, "מועדף") {
                                doFilesAction(selectedFiles, "נוסף למועדפים") {
                                    Api.favorite(it, true)
                                }
                            }
                            val inHidden = sub == SubScreen.Hidden
                            PillAction(
                                if (inHidden) Icons.Outlined.Visibility
                                else Icons.Outlined.VisibilityOff,
                                if (inHidden) "הצג" else "הסתר"
                            ) {
                                doFilesAction(
                                    selectedFiles,
                                    if (inHidden) "חזר לראשית" else "הוסתר מהראשית"
                                ) { Api.hide(it, !inHidden) }
                            }
                            PillAction(Icons.AutoMirrored.Outlined.DriveFileMove, "העבר") {
                                pendingMove = selectedFiles
                                moveFromViewer = false
                                openSheet(SheetKind.Move)
                            }
                            PillAction(Icons.Outlined.Delete, "מחיקה") {
                                doFilesAction(selectedFiles, "הועבר לסל המיחזור") {
                                    Api.trash(it)
                                }
                            }
                        }
                    }
                }
            }
        }

        // צופה
        AnimatedVisibility(
            visible = viewerVisible,
            enter = fadeIn(tween(260)) + scaleIn(
                tween(340, easing = FastOutSlowInEasing), initialScale = 0.94f
            ),
            exit = fadeOut(tween(200)) + scaleOut(
                tween(240, easing = FastOutSlowInEasing), targetScale = 0.96f
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            Viewer(
                files = viewerFiles,
                initialIndex = viewerIndex,
                session = viewerSession,
                inTrash = sub == SubScreen.Trash,
                onPageChanged = { viewerIndex = it },
                onClose = { viewerVisible = false },
                onDownload = { download(it) },
                onFavorite = { f ->
                    val newFav = !f.favorite
                    viewerFiles = viewerFiles.map {
                        if (it.key == f.key) it.copy(favorite = newFav) else it
                    }
                    files = files.map {
                        if (it.key == f.key) it.copy(favorite = newFav) else it
                    }
                    scope.launch {
                        try {
                            Api.favorite(f, newFav)
                        } catch (e: Exception) {
                            toast("הפעולה נכשלה. בדוק חיבור לשרת")
                            refreshTick++
                        }
                    }
                },
                onHideToggle = { f ->
                    viewerVisible = false
                    doFilesAction(
                        listOf(f),
                        if (f.hidden) "חזר לראשית" else "הוסתר מהראשית"
                    ) { Api.hide(it, !f.hidden) }
                },
                onMove = { f ->
                    pendingMove = listOf(f)
                    moveFromViewer = true
                    openSheet(SheetKind.Move)
                },
                onDelete = { f ->
                    viewerVisible = false
                    doFilesAction(listOf(f), "הועבר לסל המיחזור") { Api.trash(it) }
                },
                onRestore = { f ->
                    viewerVisible = false
                    doFilesAction(listOf(f), "שוחזר") { Api.restore(it) }
                },
                onDeletePermanent = { f ->
                    confirmFile = f
                    confirm = ConfirmKind.PermanentViewer
                }
            )
        }

        // גיליון תחתון: תפריט קטן / בחירת אלבום להעברה
        BottomSheetOverlay(visible = sheet != null, onDismiss = { sheet = null }) {
            when (sheetContent) {
                SheetKind.Menu -> {
                    val items: List<Triple<ImageVector, String, () -> Unit>> = listOf(
                        Triple(Icons.Outlined.PhotoCamera, "סוגי צילום") {
                            toast("אין עדיין סוגי צילום")
                        },
                        Triple(Icons.Outlined.History, "אחרונים") { sub = SubScreen.Recent },
                        Triple(Icons.Outlined.FavoriteBorder, "מועדפים") {
                            sub = SubScreen.Favorites
                        },
                        Triple(Icons.Outlined.Videocam, "סרטונים") {
                            toast("אין סרטונים עדיין")
                        },
                        Triple(Icons.Outlined.AutoAwesome, "סטודיו") {
                            toast("סטודיו יגיע בהמשך")
                        },
                        Triple(Icons.Outlined.Settings, "הגדרות") { sub = SubScreen.Settings },
                        Triple(Icons.Outlined.DeleteOutline, "סל מיחזור") {
                            sub = SubScreen.Trash
                        },
                        Triple(Icons.Outlined.VisibilityOff, "מוסתרות") { sub = SubScreen.Hidden },
                        Triple(Icons.Outlined.Lock, "גלריה מוצפנת") {
                            sub = SubScreen.Encrypted
                        }
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        items.chunked(4).forEach { rowItems ->
                            Row(Modifier.fillMaxWidth()) {
                                rowItems.forEach { (icon, label, action) ->
                                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                        MenuItem(icon, label) {
                                            sheet = null
                                            action()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                SheetKind.Move -> {
                    Text(
                        "העבר לאלבום", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        color = Txt, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                    )
                    SheetRow(
                        Icons.Outlined.PhotoLibrary, "הגלריה הראשית",
                        albumsData?.mainCount?.toString()
                    ) {
                        sheet = null
                        doMove(pendingMove, MAIN_ALBUM)
                    }
                    albumsData?.albums?.forEach { a ->
                        SheetRow(Icons.Outlined.Folder, a.name, a.count.toString()) {
                            sheet = null
                            doMove(pendingMove, a.name)
                        }
                    }
                    SheetRow(Icons.Outlined.Add, "אלבום חדש") {
                        sheet = null
                        newAlbumFromMove = true
                        newAlbumOpen = true
                    }
                }
            }
        }

        // הודעת העלאה
        AnimatedVisibility(
            visible = uploadingMsg != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(240)) { -it / 2 },
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                Modifier
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xE82C2C31))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(uploadingMsg ?: "", fontSize = 14.sp, color = Txt)
            }
        }

        // טוסט
        AnimatedVisibility(
            visible = toastMsg != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 },
            exit = fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 104.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xE82C2C31))
                    .padding(horizontal = 20.dp, vertical = 11.dp)
            ) {
                Text(toastMsg ?: "", fontSize = 14.sp, color = Txt)
            }
        }
    }

    if (newAlbumOpen) {
        TextInputDialog(
            title = "אלבום חדש",
            label = "שם האלבום",
            confirmLabel = "צור",
            onDismiss = { newAlbumOpen = false },
            onConfirm = { name ->
                newAlbumOpen = false
                scope.launch {
                    try {
                        Api.createAlbum(name)
                        toast("האלבום נוצר")
                        if (newAlbumFromMove) {
                            doMove(pendingMove, name)
                        } else {
                            sub = SubScreen.Album(name)
                        }
                        refreshTick++
                    } catch (e: Exception) {
                        toast("יצירת האלבום נכשלה")
                    }
                }
            }
        )
    }

    when (confirm) {
        ConfirmKind.EmptyTrash -> ConfirmDialog(
            title = "לרוקן את סל המיחזור?",
            text = "כל התמונות בסל יימחקו לתמיד. אי אפשר לשחזר.",
            confirmLabel = "רוקן",
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                scope.launch {
                    try {
                        Api.emptyTrash()
                        toast("הסל רוקן")
                        refreshTick++
                    } catch (e: Exception) {
                        toast("הפעולה נכשלה. בדוק חיבור לשרת")
                    }
                }
            }
        )
        ConfirmKind.PermanentSelected -> ConfirmDialog(
            title = "למחוק לתמיד?",
            text = "${selected.size} תמונות יימחקו לתמיד. אי אפשר לשחזר.",
            confirmLabel = "מחק לתמיד",
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                doFilesAction(selectedFiles, "נמחק") { Api.deletePermanent(it) }
            }
        )
        ConfirmKind.PermanentViewer -> ConfirmDialog(
            title = "למחוק לתמיד?",
            text = "התמונה תימחק לתמיד. אי אפשר לשחזר.",
            confirmLabel = "מחק לתמיד",
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                viewerVisible = false
                confirmFile?.let { f ->
                    doFilesAction(listOf(f), "נמחק") { Api.deletePermanent(it) }
                }
            }
        )
        null -> {}
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize().padding(30.dp), contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 16.sp, color = Dim, textAlign = TextAlign.Center,
            lineHeight = 24.sp
        )
    }
}

@Composable
private fun ErrorState(detail: String? = null, onRetry: () -> Unit) {
    val context = LocalContext.current
    // מבדילים בין "Tailscale לא מחובר" לבין "Tailscale מחובר אבל
    // מרכז המחשוב לא מגיב" — ההודעה הישנה האשימה את Tailscale תמיד.
    var tsnetConnected by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        tsnetConnected = GalleryTsnet.isEnabled(context) &&
            GalleryTsnet.status(force = true).isConnected
    }
    Column(
        Modifier.fillMaxSize().padding(30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Outlined.CloudOff, null, tint = Dim, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            when (tsnetConnected) {
                true -> "החיבור ל-Tailscale תקין, אבל שרת הגלריה " +
                    "במרכז המחשוב לא מגיב.\n" +
                    "בדוק שה-Orange Pi דלוק ומחובר. מנסה שוב לבד…"
                else -> "אין חיבור לשרת הגלריה.\n" +
                    "בדוק ש-Tailscale מחובר ונסה שוב."
            },
            fontSize = 16.sp, color = Dim, textAlign = TextAlign.Center, lineHeight = 24.sp
        )
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                detail, fontSize = 12.sp, color = Dim,
                textAlign = TextAlign.Center, lineHeight = 17.sp
            )
        }
        Spacer(Modifier.height(20.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Glass)
                .clickable(onClick = onRetry)
                .padding(horizontal = 24.dp, vertical = 11.dp)
        ) {
            Text("נסה שוב", fontSize = 15.sp, color = Txt)
        }
    }
}

@Composable
private fun AlbumsContent(
    tab: Tab,
    data: AlbumsData?,
    query: String,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onOpen: (SubScreen) -> Unit,
    onDeleteAlbum: (String) -> Unit = {}
) {
    var albumToDelete by remember { mutableStateOf<String?>(null) }
    albumToDelete?.let { name ->
        CossAlertDialog(
            onDismissRequest = { albumToDelete = null },
            title = { Text("למחוק את האלבום?", color = Txt, fontWeight = FontWeight.Bold) },
            text = { Text("האלבום \"$name\" יימחק והתמונות שבו יעברו לסל המיחזור.", color = Dim) },
            confirmButton = {
                TextButton(onClick = { albumToDelete = null; onDeleteAlbum(name) }) {
                    Text("מחק", color = Color(0xFFFF6B6B))
                }
            },
            dismissButton = {
                TextButton(onClick = { albumToDelete = null }) { Text("ביטול") }
            }
        )
    }
    when {
        loading && data == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
            CircularProgressIndicator(color = Accent)
        }
        error != null && data == null -> ErrorState(error, onRetry)
        data == null -> EmptyState("אין נתונים")
        else -> {
            val albums = if (query.isBlank()) data.albums
            else data.albums.filter { it.name.contains(query.trim(), ignoreCase = true) }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = 108.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (tab == Tab.Albums) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "section") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("אלבומים חיוניים", fontSize = 13.sp, color = Dim)
                            Text("${data.mainCount} בראשית", fontSize = 13.sp, color = Dim)
                        }
                    }
                    item(key = "fav") {
                        AlbumCard("מועדפים", data.favoritesCount, null, Icons.Outlined.LocalFlorist) {
                            onOpen(SubScreen.Favorites)
                        }
                    }
                    item(key = "recent") {
                        AlbumCard(
                            "אחרונים", minOf(60, data.mainCount), null, Icons.Outlined.History
                        ) { onOpen(SubScreen.Recent) }
                    }
                    item(key = "private") {
                        AlbumCard("מוסתרות מהראשית", data.hiddenCount, null, Icons.Outlined.VisibilityOff) {
                            onOpen(SubScreen.Hidden)
                        }
                    }
                    items(albums, key = { "album:${it.name}" }) { a ->
                        AlbumCard(
                            name = a.name,
                            count = a.count,
                            coverUrl = a.cover?.let { Api.thumbUrl(a.name, it, 800) },
                            icon = Icons.Outlined.Image,
                            onLongClick = { albumToDelete = a.name }
                        ) { onOpen(SubScreen.Album(a.name)) }
                    }
                    if (data.albums.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                            Text(
                                "אין אלבומים עדיין. צור אלבום עם +",
                                fontSize = 15.sp, color = Dim, textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(top = 30.dp)
                            )
                        }
                    }
                } else {
                    item(key = "c-fav") {
                        AlbumCard(
                            "מועדפים", data.favoritesCount, null,
                            Icons.Outlined.FavoriteBorder
                        ) { onOpen(SubScreen.Favorites) }
                    }
                    item(key = "c-recent") {
                        AlbumCard(
                            "אחרונים", minOf(60, data.mainCount), null, Icons.Outlined.History
                        ) { onOpen(SubScreen.Recent) }
                    }
                    item(key = "c-private") {
                        AlbumCard("מוסתרות מהראשית", data.hiddenCount, null, Icons.Outlined.VisibilityOff) {
                            onOpen(SubScreen.Hidden)
                        }
                    }
                    item(key = "c-trash") {
                        AlbumCard(
                            "סל מיחזור", data.trashCount, null, Icons.Outlined.DeleteOutline
                        ) { onOpen(SubScreen.Trash) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsContent(
    albumsData: AlbumsData?,
    cols: Int,
    onCols: (Int) -> Unit,
    onSaveServer: (String) -> Unit,
    onToast: (String) -> Unit,
    onCreateAccount: () -> Unit = {}
) {
    var serverText by remember { mutableStateOf(Api.base) }
    var cacheTick by remember { mutableIntStateOf(0) }
    val cacheSize by produceState(0L, cacheTick) {
        value = withContext(Dispatchers.IO) { ImageLoader.cacheSizeBytes() }
    }
    // בלי פאנל ניווט תחתון בהגדרות, לכן רק שוליים תחתונים רגילים.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 44.dp, top = 2.dp)
    ) {
        item {
            SettingsGroup("חשבון", topPadding = 8.dp) {
                SettingsRow("משתמש", albumsData?.user?.ifBlank { "—" } ?: "—")
                SettingsDivider()
                AccountSettingsSection(onCreateAccount)
            }
        }
        item {
            SettingsGroup("תצוגה") {
                SettingsRow("צפיפות גריד", "אפשר גם בצביטה על הגריד") {
                    Segmented(listOf(3, 4, 5), cols, onCols)
                }
            }
        }
        item {
            SettingsGroup("שרת וחיבור") {
                SettingsBlock {
                    Text(
                        "כתובת שרת", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        color = Txt
                    )
                    Text(
                        "מרכז המחשוב, דרך ה-Tailscale שבאפליקציה או של המכשיר",
                        fontSize = 13.sp, color = Dim,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            OutlinedTextField(
                                value = serverText,
                                onValueChange = { serverText = it },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri
                                ),
                                modifier = Modifier.weight(1f),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Accent,
                                    unfocusedBorderColor = Color(0xFF3A3A40),
                                    focusedTextColor = Txt, unfocusedTextColor = Txt,
                                    cursorColor = Accent
                                )
                            )
                        }
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Accent)
                                .clickable {
                                    var addr = serverText.trim().trimEnd('/')
                                    if (addr.isNotEmpty() && !addr.startsWith("http")) {
                                        addr = "http://$addr"
                                    }
                                    if (addr.isNotEmpty()) {
                                        serverText = addr
                                        onSaveServer(addr)
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 11.dp)
                        ) {
                            Text("שמור", fontSize = 15.sp, color = Color.White)
                        }
                    }
                }
                SettingsDivider()
                TsnetSettingsSection(onToast)
            }
        }
        item {
            SettingsGroup("גלריה") {
                SettingsRow(
                    "תמונות בגלריה הראשית",
                    albumsData?.mainCount?.toString() ?: "—"
                )
                SettingsDivider()
                SettingsRow(
                    "מוסתרות מהראשית", "${albumsData?.hiddenCount ?: 0} תמונות"
                )
                SettingsDivider()
                SettingsRow("סל מיחזור", "${albumsData?.trashCount ?: 0} תמונות")
            }
        }
        item {
            SettingsGroup("מטמון וגיבוי") {
                SettingsRow("מטמון ממוזערות בטלפון", formatBytes(cacheSize)) {
                    TextButton(onClick = {
                        ImageLoader.clearCache()
                        cacheTick++
                        onToast("המטמון נוקה")
                    }) {
                        Text("נקה", color = Accent)
                    }
                }
                SettingsDivider()
                BackupSettingsSection(onToast)
            }
        }
        item {
            SettingsGroup("אודות") {
                SettingsRow("גרסה", appVersionName(LocalContext.current))
            }
        }
    }
}

@Composable
internal fun BackupSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = Accent,
            checkedThumbColor = Color.White,
            uncheckedTrackColor = Color(0xFF3A3A40),
            uncheckedThumbColor = Dim,
            uncheckedBorderColor = Color.Transparent
        )
    )
}

@Composable
private fun BackupStatusLine(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.5.sp, color = Dim)
        Text(value, fontSize = 13.5.sp, color = Txt)
    }
}

/** גיבוי אוטומטי: כל תיקייה לאלבום בשרת עם אותו שם; לוגיקה ב-Backup.kt. */
@Composable
private fun BackupSettingsSection(onToast: (String) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3000)
            tick++
        }
    }
    val status = remember(tick) { Backup.status(context) }
    var enabled by remember { mutableStateOf(Backup.isEnabled(context)) }
    var wifiOnly by remember { mutableStateOf(Backup.isWifiOnly(context)) }
    var selected by remember { mutableStateOf(Backup.selectedBuckets(context)) }
    var hasPerm by remember { mutableStateOf(Backup.hasPermission(context)) }
    var pendingEnable by remember { mutableStateOf(false) }

    fun enableBackup() {
        Backup.setEnabled(context, true)
        enabled = true
        BackupScheduler.sync(context, runNow = true)
        onToast("הגיבוי האוטומטי הופעל")
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        // בגישה חלקית (Android 14) התוצאה false אבל hasPermission כן true.
        hasPerm = Backup.hasPermission(context)
        if (hasPerm) {
            if (pendingEnable) {
                pendingEnable = false
                enableBackup()
            }
        } else {
            pendingEnable = false
            onToast("בלי הרשאת תמונות אי אפשר לגבות")
        }
    }

    val buckets by produceState<List<BucketInfo>?>(null, hasPerm) {
        value = if (hasPerm) {
            withContext(Dispatchers.IO) { Backup.listBuckets(context) }
        } else null
    }
    LaunchedEffect(buckets) {
        val b = buckets ?: return@LaunchedEffect
        if (Backup.maybeAutoSelectCamera(context, b)) {
            selected = Backup.selectedBuckets(context)
            if (enabled) BackupScheduler.sync(context, runNow = true)
        }
    }
    val pending by produceState<Int?>(null, tick, selected, hasPerm) {
        value = withContext(Dispatchers.IO) { Backup.pendingCount(context) }
    }

    Column {
        SettingsRow(
            "גיבוי אוטומטי מהטלפון",
            "תמונות מהתיקיות שתבחר יעלו לאלבום בשרת הבית עם אותו שם כמו התיקייה בטלפון"
        ) {
            BackupSwitch(enabled) { v ->
                if (v) {
                    if (hasPerm) enableBackup()
                    else {
                        pendingEnable = true
                        permLauncher.launch(Backup.requiredPermission())
                    }
                } else {
                    Backup.setEnabled(context, false)
                    enabled = false
                    BackupScheduler.sync(context, runNow = false)
                    onToast("הגיבוי האוטומטי כובה")
                }
            }
        }
        if (!hasPerm) {
            SettingsDivider()
            SettingsRow("הרשאת תמונות", "צריך גישה לתמונות בטלפון כדי לגבות אותן") {
                TextButton(onClick = { permLauncher.launch(Backup.requiredPermission()) }) {
                    Text("אפשר גישה", color = Accent)
                }
            }
        } else if (Backup.hasPartialPermission(context)) {
            SettingsDivider()
            SettingsRow(
                "גישה חלקית לתמונות",
                "רק תמונות שבחרת לאפליקציה יגובו. לגיבוי מלא אפשר גישה לכל התמונות בהגדרות המכשיר"
            )
        }
        SettingsDivider()
        SettingsRow("רק WiFi", "לא לגבות על גלישה סלולרית") {
            BackupSwitch(wifiOnly) { v ->
                wifiOnly = v
                Backup.setWifiOnly(context, v)
                if (enabled) BackupScheduler.sync(context, runNow = true)
            }
        }
        if (hasPerm) {
            when {
                buckets == null -> {
                    SettingsDivider()
                    SettingsRow("תיקיות לגיבוי", "טוען תיקיות מהטלפון…")
                }
                buckets!!.isEmpty() -> {
                    SettingsDivider()
                    SettingsRow("תיקיות לגיבוי", "לא נמצאו תיקיות תמונות בטלפון")
                }
                else -> buckets!!.forEach { bucket ->
                    SettingsDivider()
                    SettingsRow(
                        bucket.name,
                        // בדרך כלל האלבום באותו שם; מציינים רק כששונה (שם שמור).
                        if (backupAlbumName(bucket.name) == bucket.name) {
                            "${bucket.path} · ${bucket.count} תמונות"
                        } else {
                            "${bucket.path} · ${bucket.count} תמונות" +
                                " · אלבום \"${backupAlbumName(bucket.name)}\""
                        }
                    ) {
                        BackupSwitch(bucket.id in selected) { v ->
                            selected = if (v) selected + bucket.id else selected - bucket.id
                            Backup.setSelectedBuckets(context, selected)
                            if (enabled && v) BackupScheduler.sync(context, runNow = true)
                        }
                    }
                }
            }
        }
        SettingsDivider()
        SettingsBlock {
            Text(
                "סטטוס גיבוי", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = Txt
            )
            Spacer(Modifier.height(8.dp))
            BackupStatusLine(
                "מצב",
                when {
                    status.running -> "מגבה עכשיו…"
                    enabled -> "מופעל"
                    else -> "כבוי"
                }
            )
            BackupStatusLine("יעד בשרת", "אלבום לכל תיקייה, לפי שמה")
            BackupStatusLine(
                "גיבוי אחרון",
                if (status.lastBackupMs > 0) {
                    SimpleDateFormat("d/M/yyyy HH:mm", Locale("he"))
                        .format(Date(status.lastBackupMs))
                } else "עוד לא"
            )
            BackupStatusLine("הועלו מהטלפון", status.uploadedCount.toString())
            BackupStatusLine("ממתינות לגיבוי", pending?.toString() ?: "—")
            if (status.lastError.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "שגיאה אחרונה: ${status.lastError}",
                    fontSize = 13.sp, color = Danger
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Accent)
                    .clickable {
                        when {
                            !hasPerm ->
                                permLauncher.launch(Backup.requiredPermission())
                            selected.isEmpty() ->
                                onToast("בחר קודם תיקייה לגיבוי")
                            else -> {
                                BackupScheduler.runNowManual(context)
                                tick++
                                onToast(
                                    if (wifiOnly) "הגיבוי יתחיל כשיהיה WiFi"
                                    else "הגיבוי התחיל"
                                )
                            }
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 11.dp)
            ) {
                Text("גבה עכשיו", fontSize = 15.sp, color = Color.White)
            }
        }
    }
}

/**
 * חיבור Tailscale בתוך האפליקציה (tsnet מוטמע, לוגיקה ב-Tsnet.kt).
 * כשמחובר כל הבקשות עוברות דרך הצומת; כשכבוי/לא מחובר — דרך המכשיר.
 */
@Composable
internal fun TsnetSettingsSection(onToast: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(GalleryTsnet.isEnabled(context)) }
    var notify by remember { mutableStateOf(GalleryTsnet.isNotify(context)) }
    var authKey by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<dev.tsnetandroid.TsnetStatus?>(null) }
    var pendingBrowserLogin by remember { mutableStateOf(false) }
    var openedAuthUrl by remember { mutableStateOf("") }
    // מצב החיבור הוא מקור האמת לתצוגה: צומת ממפתח לא מתויג נושא
    // ב-loginName את מייל בעל המפתח, אז אסור להסיק ממנו "חשבון".
    var mode by remember { mutableStateOf(GalleryTsnet.mode(context)) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* בלי הרשאה ההתראה פשוט לא תיראה; החיבור עובד בכל זאת. */ }

    fun maybeRequestNotifications() {
        if (notify && Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // חיבור אחד בלבד: מעבר בין חשבון למפתח מנתק ומנקה את הקודם
    // בתוך GalleryTsnet, ומפתח תמיד יוצר צומת חדש.
    fun connect(withAuthKey: Boolean) {
        maybeRequestNotifications()
        GalleryTsnet.setEnabled(context, true)
        enabled = true
        pendingBrowserLogin = !withAuthKey
        openedAuthUrl = ""
        scope.launch {
            try {
                if (withAuthKey) {
                    GalleryTsnet.connectAuthKey(context, authKey)
                    onToast("מנתק חיבור קודם ומתחבר עם ה-Auth Key…")
                    val st = GalleryTsnet.awaitConnected()
                    status = st
                    if (st.isConnected) {
                        authKey = "" // המפתח לא נשמר; רק אחרי הצלחה
                        onToast("מחובר לרשת עם המפתח")
                    } else {
                        onToast(GalleryTsnet.describeFailure(st))
                    }
                } else {
                    GalleryTsnet.connectAccount(context)
                    onToast("מתחבר… אם צריך התחברות, ייפתח הדפדפן")
                }
            } catch (e: Exception) {
                onToast("החיבור נכשל: ${e.message}")
            }
        }
    }

    // הדלקת המתג מחדשת את החיבור השמור באותו מצב; אחרי עצירה
    // במצב מפתח אין מצב שמור, אז מבקשים מפתח במקום לפתוח חשבון.
    fun toggleOn() {
        if (GalleryTsnet.mode(context) == GalleryTsnet.MODE_AUTHKEY &&
            !GalleryTsnet.hasSavedState(context)
        ) {
            onToast("הדבק Auth Key כדי להתחבר מחדש")
            return
        }
        maybeRequestNotifications()
        GalleryTsnet.setEnabled(context, true)
        enabled = true
        pendingBrowserLogin =
            GalleryTsnet.mode(context) != GalleryTsnet.MODE_AUTHKEY
        openedAuthUrl = ""
        scope.launch {
            runCatching { GalleryTsnet.resume(context) }
                .onFailure { onToast("החיבור נכשל: ${it.message}") }
        }
    }

    fun disconnect() {
        pendingBrowserLogin = false
        scope.launch {
            GalleryTsnet.stop(context)
            enabled = false
            status = null
            onToast("החיבור נותק והמצב נוקה")
        }
    }

    // סטטוס חי; כשהמשתמש ביקש חיבור בדפדפן והופיע authUrl — פותחים אותו פעם אחת.
    LaunchedEffect(Unit) {
        while (true) {
            val s = GalleryTsnet.status(force = true)
            status = s
            mode = GalleryTsnet.mode(context)
            if (pendingBrowserLogin && s.needsLogin && s.authUrl != openedAuthUrl) {
                openedAuthUrl = s.authUrl
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(s.authUrl))
                    )
                }.onFailure { onToast("לא הצלחתי לפתוח את הדפדפן להתחברות") }
            }
            if (s.isConnected) pendingBrowserLogin = false
            delay(1000)
        }
    }

    val s = status
    // חיבור פעיל אחד בלבד: כשצומת רץ במצב אחד, כפתור המצב השני
    // כבוי. מעבר דורש "עצור חיבור" קודם, כמו שהמשתמש ביקש.
    val activeMode = if (s?.running == true) mode else ""
    val accountLocked = activeMode == GalleryTsnet.MODE_AUTHKEY
    val authKeyLocked = activeMode == GalleryTsnet.MODE_ACCOUNT
    Column {
        SettingsRow(
            "חיבור Tailscale בתוך האפליקציה",
            "כשמחובר, כל הבקשות עוברות דרך הצומת המוטמע; " +
                "כשכבוי או לא מחובר — דרך ה-Tailscale של המכשיר"
        ) {
            BackupSwitch(enabled) { v ->
                if (v) toggleOn() else disconnect()
            }
        }
        SettingsDivider()
        SettingsBlock {
            Text(
                "סטטוס חיבור", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = Txt
            )
            Spacer(Modifier.height(8.dp))
            BackupStatusLine(
                "מצב",
                when {
                    s == null || !s.running -> "כבוי"
                    s.isConnected -> "מחובר"
                    s.needsLogin -> "ממתין להתחברות בדפדפן"
                    s.state == "NeedsMachineAuth" -> "ממתין לאישור מכשיר"
                    s.error.isNotBlank() -> "שגיאה"
                    else -> "מתחבר…"
                }
            )
            BackupStatusLine("כתובת", s?.ips?.firstOrNull() ?: "—")
            BackupStatusLine(
                "שם",
                s?.dnsName?.ifBlank { null } ?: s?.hostname?.ifBlank { null }
                    ?: if (mode == GalleryTsnet.MODE_AUTHKEY)
                        GalleryTsnet.AUTHKEY_HOSTNAME else GalleryTsnet.HOSTNAME
            )
            BackupStatusLine(
                "זהות רשת",
                when {
                    s == null || !s.running -> "—"
                    // מצב החיבור קודם ל-loginName: מפתח לא מתויג
                    // יוצר מכשיר של בעל המפתח, והמייל שלו מופיע
                    // שם למרות שהחיבור הוא במפתח, לא בחשבון.
                    mode == GalleryTsnet.MODE_AUTHKEY ->
                        if (s.tags.isNotEmpty())
                            "מפתח (${s.tags.joinToString(", ")})"
                        else "מפתח"
                    s.loginName.isNotBlank() -> "חשבון ${s.loginName}"
                    else -> "חשבון"
                }
            )
            BackupStatusLine(
                "סוג חיבור",
                when {
                    s == null || !s.running -> "לא מחובר"
                    mode == GalleryTsnet.MODE_AUTHKEY -> "מפתח Auth Key"
                    else -> "חשבון Tailscale"
                }
            )
            BackupStatusLine(
                "נתיב נוכחי",
                if (enabled && s?.isConnected == true) "דרך האפליקציה"
                else "דרך המכשיר"
            )
            if (s != null && s.error.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text("שגיאה: ${s.error}", fontSize = 13.sp, color = Danger)
            }
            if (s != null && !s.isConnected && s.lastLog.isNotBlank() &&
                s.error.isBlank()
            ) {
                Spacer(Modifier.height(4.dp))
                Text("לוג אחרון: ${s.lastLog}", fontSize = 12.sp, color = Dim)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "חיבור אחד בלבד: או חשבון Tailscale או מפתח Auth Key. " +
                    "כשמחובר באחד, כפתור השני כבוי; מעבר דורש " +
                    "עצור חיבור קודם. מפתח " +
                    "יוצר צומת חדש. החיבור הוא רק לרשת; מי אתה " +
                    "בגלריה נקבע לפי השם והסיסמה שלך בגלריה עצמה.",
                fontSize = 13.sp, color = Dim
            )
            Spacer(Modifier.height(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            if (accountLocked) Color(0xFF26262B) else Accent
                        )
                        .clickable(enabled = !accountLocked) {
                            connect(withAuthKey = false)
                        }
                        .padding(horizontal = 20.dp, vertical = 11.dp)
                ) {
                    Text(
                        "חבר חשבון Tailscale", fontSize = 15.sp,
                        color = if (accountLocked) Dim else Color.White
                    )
                }
                if (s?.running == true) {
                    TextButton(onClick = { disconnect() }) {
                        Text("עצור חיבור", color = Danger)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = authKey,
                    onValueChange = { authKey = it },
                    singleLine = true,
                    enabled = !authKeyLocked,
                    label = { Text("Auth Key (לא נשמר)") },
                    visualTransformation =
                        androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Color(0xFF3A3A40),
                        focusedTextColor = Txt, unfocusedTextColor = Txt,
                        cursorColor = Accent
                    )
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF26262B))
                    .clickable(enabled = !authKeyLocked) {
                        if (authKey.isBlank()) onToast("הדבק קודם Auth Key")
                        else connect(withAuthKey = true)
                    }
                    .padding(horizontal = 20.dp, vertical = 11.dp)
            ) {
                Text(
                    "חבר עם Auth Key", fontSize = 15.sp,
                    color = if (authKeyLocked) Dim else Txt
                )
            }
        }
        SettingsDivider()
        SettingsRow(
            "התראה קבועה",
            "שומרת את החיבור חי כשהאפליקציה ברקע"
        ) {
            BackupSwitch(notify) { v ->
                notify = v
                if (v) maybeRequestNotifications()
                scope.launch {
                    runCatching { GalleryTsnet.setNotify(context, v) }
                        .onFailure { onToast("שינוי ההתראה נכשל: ${it.message}") }
                }
            }
        }
    }
}
