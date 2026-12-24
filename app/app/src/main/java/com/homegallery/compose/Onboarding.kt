package com.rearmostp.homegallery.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// אותה פלטה כמו MainActivity: שחור, כרטיסים מעוגלים, כחול בולט.
private val OBg = Color.Black
private val OCard = Color(0xFF17171A)
private val OField = Color(0xFF1E1E22)
private val OTxt = Color(0xFFF5F5F7)
private val ODim = Color(0xFFA7A7AD)
private val OAccent = Color(0xFF3E8BFF)
private val ODanger = Color(0xFFFF6B6B)
private val OBorder = Color(0xFF2E2E34)

/**
 * שער הכניסה: בלי משתמש רשום ובלי דילוג קודם מוצג מסך יצירת
 * משתמש; אחרת הגלריה. מההגדרות אפשר לפתוח את המסך שוב.
 */
@Composable
fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("gallery", android.content.Context.MODE_PRIVATE)
    }
    var onboardingOpen by remember {
        mutableStateOf(Account.info(context) == null)
    }
    if (onboardingOpen) {
        OnboardingScreen(
            onDone = { onboardingOpen = false },
            onSkip = { onboardingOpen = false }
        )
    } else {
        // שלב ראשון: ממשק האבטיפוס על השרת החדש הוא הראשי.
        // הגלריה הישנה נשארת בקוד למעבר תמונות בהמשך.
        NewGalleryApp(onSignOut = { onboardingOpen = true })
    }
}

/**
 * מסך יצירת משתמש חדש: כותרת גדולה, כרטיס מעוגל אחד, שדות
 * מעוגלים עם אייקון, כפתור ראשי בולט, מרווח נדיב ובלי עומס —
 * בהשראת onboarding כהה ובסגנון שאר האפליקציה.
 *
 * סדר לפי RearmostP: שם פרטי ומשפחה, סיסמה שנשארת בטלפון, כתובת שרת.
 * אין מייל ואין טלפון — גלריה פרטית, כולם מכירים את כולם.
 * בכניסה בוחרים משתמש מהרשימה לפי שם.
 *
 * חיבור ראשוני (1.18.0): כתובת שרת + מפתח auth באותו מסך, ביצירת
 * חשבון ובהתחברות לקיים. המפתח מחבר רק את האפליקציה לרשת דרך
 * הצומת המוטמע (צומת חדש, ראו GalleryTsnet), בלי Tailscale
 * על כל הטלפון. אפשר לחבר קודם בכפתור, או פשוט למלא הכול וללחוץ
 * צור/התחבר — החיבור קורה לפני הפנייה לשרת. המפתח לא נשמר.
 */
@Composable
private fun OnboardingScreen(onDone: () -> Unit, onSkip: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pending = remember { Account.pending(context) }

    var firstName by remember { mutableStateOf(pending?.firstName ?: "") }
    var lastName by remember { mutableStateOf(pending?.lastName ?: "") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var serverText by remember { mutableStateOf(Account.server(context)) }
    var showPassword by remember { mutableStateOf(false) }
    var showConfirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errors by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var failure by remember { mutableStateOf<String?>(null) }
    var createdInfo by remember { mutableStateOf<Account.Info?>(null) }
    var recoveryKeyShown by remember { mutableStateOf<String?>(null) }
    var hasPending by remember { mutableStateOf(pending != null) }
    // כניסה לחשבון קיים: בחירת משתמש מהרשימה + סיסמה מקומית,
    // או מפתח שחזור + סיסמה חדשה.
    var loginMode by remember { mutableStateOf(false) }
    var directory by remember { mutableStateOf<List<Account.DirectoryUser>>(emptyList()) }
    var directoryLoading by remember { mutableStateOf(false) }
    var directoryError by remember { mutableStateOf<String?>(null) }
    var selectedUserId by remember { mutableStateOf("") }
    var wasLogin by remember { mutableStateOf(false) }
    var authKey by remember { mutableStateOf("") }
    var showAuthKey by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var connectionError by remember { mutableStateOf<String?>(null) }
    var tsnetStatus by remember {
        mutableStateOf<dev.tsnetandroid.TsnetStatus?>(null)
    }
    var directoryTick by remember { mutableStateOf(0) }
    var useRecovery by remember { mutableStateOf(false) }
    var recoveryText by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var showNewPassword by remember { mutableStateOf(false) }

    // סטטוס חיבור חי, כדי להראות מחובר/תג ולטעון משתמשים אחרי חיבור.
    LaunchedEffect(Unit) {
        while (true) {
            tsnetStatus = GalleryTsnet.status(force = true)
            kotlinx.coroutines.delay(1000)
        }
    }
    val tsnetConnected = tsnetStatus?.isConnected == true

    LaunchedEffect(loginMode, serverText, tsnetConnected, directoryTick) {
        if (!loginMode) return@LaunchedEffect
        directoryLoading = true
        directoryError = null
        try {
            directory = Account.directory(serverText)
            if (selectedUserId.isBlank() && directory.size == 1) {
                selectedUserId = directory[0].userId
            }
        } catch (e: Exception) {
            directory = emptyList()
            directoryError = e.message ?: Account.connectionFailureMessage(serverText)
        }
        directoryLoading = false
    }

    /**
     * חיבור ראשוני עם המפתח שהודבק, אם הודבק. מחזיר הודעת שגיאה
     * או null אם מחובר/אין מפתח (אז מנסים בנתיב הקיים כמו קודם).
     */
    suspend fun ensureConnection(): String? {
        val key = authKey.trim()
        if (key.isBlank()) return null
        connecting = true
        connectionError = null
        return try {
            GalleryTsnet.setEnabled(context, true)
            GalleryTsnet.connectAuthKey(context, key)
            val st = GalleryTsnet.awaitConnected()
            tsnetStatus = st
            if (st.isConnected) {
                authKey = "" // המפתח לא נשמר; נמחק רק אחרי הצלחה
                directoryTick++
                null
            } else {
                // המפתח נשאר בשדה לניסיון חוזר בלי הדבקה מחדש.
                GalleryTsnet.describeFailure(st)
            }
        } catch (e: Exception) {
            "החיבור לרשת נכשל: ${e.message}"
        } finally {
            connecting = false
        }
    }

    fun connectToServer() {
        if (connecting || busy) return
        scope.launch {
            connectionError = ensureConnection()
        }
    }

    fun submit() {
        if (busy) return
        if (loginMode) {
            busy = true
            failure = null
            errors = emptyMap()
            scope.launch {
                val connError = ensureConnection()
                if (connError != null) {
                    busy = false
                    failure = connError
                    return@launch
                }
                val result = Account.login(
                    ctx = context,
                    userId = selectedUserId,
                    password = password,
                    recoveryKeyText = if (useRecovery) recoveryText else null,
                    newPassword = if (useRecovery) newPassword else null,
                    serverAddr = serverText
                )
                busy = false
                when (result) {
                    is Account.Result.Success -> {
                        wasLogin = true
                        createdInfo = result.info
                    }
                    is Account.Result.FieldErrors -> errors = result.fields
                    is Account.Result.Failure -> failure = result.message
                }
            }
            return
        }
        val local = mutableMapOf<String, String>()
        if (confirm != password) {
            local["confirm"] = "הסיסמאות לא תואמות"
        }
        if (local.isNotEmpty()) {
            errors = local
            return
        }
        busy = true
        failure = null
        errors = emptyMap()
        scope.launch {
            val connError = ensureConnection()
            if (connError != null) {
                busy = false
                failure = connError
                return@launch
            }
            val result = Account.createUser(
                ctx = context,
                firstName = firstName,
                lastName = lastName,
                password = password,
                serverAddr = serverText
            )
            busy = false
            when (result) {
                is Account.Result.Success -> {
                    createdInfo = result.info
                    recoveryKeyShown = result.recoveryKey
                }
                is Account.Result.FieldErrors -> errors = result.fields
                is Account.Result.Failure -> failure = result.message
            }
            hasPending = Account.pending(context) != null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(OBg)
    ) {
        // הילה כחולה עדינה למעלה, כמו רקע מעורבב ולא צבע אחיד.
        Box(
            Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF1B3A66).copy(alpha = 0.55f),
                            Color.Transparent
                        ),
                        radius = 900f
                    )
                )
        )
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(44.dp))
            Box(
                Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF2B6CB0), Color(0xFF3E8BFF))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Outlined.PhotoLibrary, contentDescription = null,
                    tint = Color.White, modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(20.dp))

            val done = createdInfo
            if (done != null) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E3A2A)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.Check, contentDescription = null,
                        tint = Color(0xFF4ADE80), modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "ברוך הבא, ${done.firstName}",
                    fontSize = 27.sp, fontWeight = FontWeight.Bold, color = OTxt
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (wasLogin)
                        "התחברת בהצלחה."
                    else
                        "החשבון נוצר. הסיסמה שלך פותחת את כל הגלריה.",
                    fontSize = 14.5.sp, color = ODim
                )
                val rk = recoveryKeyShown
                if (rk != null) {
                    Spacer(Modifier.height(20.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(OCard)
                            .border(1.dp, OBorder, RoundedCornerShape(22.dp))
                            .padding(18.dp)
                    ) {
                        Text(
                            "מפתח שחזור — כתוב על נייר ושמור במקום בטוח",
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            color = OTxt
                        )
                        Spacer(Modifier.height(8.dp))
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr
                        ) {
                            Text(rk, fontSize = 16.sp, color = OAccent)
                        }
                        Spacer(Modifier.height(12.dp))
                        RecoveryKeyCopyButton(rk)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "זה המפתח היחיד שמחזיר את הגלריה אם תשכח סיסמה " +
                                "או תחליף טלפון. בלי המפתח הזה ובלי הסיסמה, " +
                                "התמונות אבודות — גם לשרת אין דרך לפתוח.",
                            fontSize = 13.sp, color = ODim
                        )
                    }
                }
                Spacer(Modifier.height(28.dp))
                PrimaryButton(text = "כניסה לגלריה", busy = false) { onDone() }
                Spacer(Modifier.height(40.dp))
                return@Column
            }

            Text(
                if (loginMode) "התחברות" else "יצירת משתמש",
                fontSize = 30.sp, fontWeight = FontWeight.Bold, color = OTxt
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (loginMode)
                    "יש לך כבר חשבון בשרת? הסיסמה פותחת את הגלריה כאן בטלפון."
                else
                    "התמונות שלך, בשרת שלך. הסיסמה נשארת בטלפון בלבד.",
                fontSize = 15.sp, color = ODim
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(OCard)
                    .border(1.dp, OBorder, RoundedCornerShape(999.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(false to "משתמש חדש", true to "יש לי חשבון").forEach { (mode, label) ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (loginMode == mode) OAccent else Color.Transparent)
                            .clickable { loginMode = mode; errors = emptyMap(); failure = null }
                            .padding(horizontal = 20.dp, vertical = 9.dp)
                    ) {
                        Text(label, fontSize = 14.5.sp, color = Color.White)
                    }
                }
            }
            Spacer(Modifier.height(28.dp))

            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(OCard)
                    .border(1.dp, OBorder, RoundedCornerShape(28.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (loginMode) {
                    Text(
                        "בחר את המשתמש שלך",
                        fontSize = 14.5.sp, color = ODim
                    )
                    if (directoryLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = OAccent, strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Text("טוען משתמשים מהשרת…",
                                fontSize = 14.sp, color = ODim)
                        }
                    } else if (directory.isEmpty()) {
                        Text(
                            when {
                                tsnetConnected -> directoryError
                                    ?: "אין עדיין משתמשים בשרת הזה. צור משתמש חדש."
                                authKey.isNotBlank() ->
                                    "לחץ חבר לשרת כדי לראות את המשתמשים."
                                else ->
                                    "הדבק מפתח חיבור למטה וחבר לשרת " +
                                        "כדי לראות את המשתמשים."
                            },
                            fontSize = 14.sp,
                            color = if (tsnetConnected) ODanger else ODim
                        )
                    } else {
                        directory.forEach { user ->
                            val selected = selectedUserId == user.userId
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        if (selected) OAccent.copy(alpha = 0.18f)
                                        else OField
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) OAccent else OBorder,
                                        RoundedCornerShape(18.dp)
                                    )
                                    .clickable { selectedUserId = user.userId }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Person,
                                    contentDescription = null,
                                    tint = if (selected) OAccent else ODim,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(user.displayName,
                                        fontSize = 15.5.sp, color = OTxt)
                                    Text("טביעת מפתח: ${user.fingerprint}",
                                        fontSize = 12.5.sp, color = ODim)
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = OAccent,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (errors["user_id"] != null) {
                        Text(errors["user_id"]!!,
                            fontSize = 12.5.sp, color = ODanger)
                    }
                    if (!useRecovery) {
                        OnboardingField(
                            value = password,
                            onValueChange = { password = it },
                            label = "סיסמה",
                            icon = Icons.Outlined.Lock,
                            error = errors["password"],
                            keyboardType = KeyboardType.NumberPassword,
                            isPassword = true,
                            showPassword = showPassword,
                            onTogglePassword = { showPassword = !showPassword }
                        )
                        TextButton(onClick = { useRecovery = true }) {
                            Text("שכחתי סיסמה — יש לי מפתח שחזור",
                                color = OAccent, fontSize = 14.sp)
                        }
                    } else {
                        OnboardingField(
                            value = recoveryText,
                            onValueChange = { recoveryText = it },
                            label = "מפתח שחזור מהנייר",
                            icon = Icons.Outlined.Lock,
                            error = errors["recovery_key"],
                            ltr = true
                        )
                        OnboardingField(
                            value = newPassword,
                            onValueChange = { newPassword = it },
                            label = "סיסמה חדשה",
                            icon = Icons.Outlined.Lock,
                            error = errors["new_password"],
                            keyboardType = KeyboardType.NumberPassword,
                            isPassword = true,
                            showPassword = showNewPassword,
                            onTogglePassword = { showNewPassword = !showNewPassword }
                        )
                        TextButton(onClick = { useRecovery = false }) {
                            Text("חזרה לכניסה עם סיסמה",
                                color = OAccent, fontSize = 14.sp)
                        }
                    }
                    InitialConnectionFields(
                        serverText = serverText,
                        onServerChange = { serverText = it },
                        serverError = errors["server"],
                        authKey = authKey,
                        onAuthKeyChange = { authKey = it },
                        showAuthKey = showAuthKey,
                        onToggleAuthKey = { showAuthKey = !showAuthKey },
                        connecting = connecting,
                        connectionError = connectionError,
                        tsnetStatus = tsnetStatus,
                        onConnect = { connectToServer() }
                    )
                } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OnboardingField(
                        value = firstName,
                        onValueChange = { firstName = it },
                        label = "שם פרטי",
                        icon = Icons.Outlined.Person,
                        error = errors["first_name"],
                        modifier = Modifier.weight(1f)
                    )
                    OnboardingField(
                        value = lastName,
                        onValueChange = { lastName = it },
                        label = "שם משפחה",
                        icon = Icons.Outlined.Person,
                        error = errors["last_name"],
                        modifier = Modifier.weight(1f)
                    )
                }
                OnboardingField(
                    value = password,
                    onValueChange = { password = it },
                    label = "סיסמה",
                    icon = Icons.Outlined.Lock,
                    error = errors["password"],
                    keyboardType = KeyboardType.NumberPassword,
                    isPassword = true,
                    showPassword = showPassword,
                    onTogglePassword = { showPassword = !showPassword }
                )
                OnboardingField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = "אימות סיסמה",
                    icon = Icons.Outlined.Lock,
                    error = errors["confirm"],
                    keyboardType = KeyboardType.NumberPassword,
                    isPassword = true,
                    showPassword = showConfirm,
                    onTogglePassword = { showConfirm = !showConfirm }
                )
                InitialConnectionFields(
                    serverText = serverText,
                    onServerChange = { serverText = it },
                    serverError = errors["server"],
                    authKey = authKey,
                    onAuthKeyChange = { authKey = it },
                    showAuthKey = showAuthKey,
                    onToggleAuthKey = { showAuthKey = !showAuthKey },
                    connecting = connecting,
                    connectionError = connectionError,
                    tsnetStatus = tsnetStatus,
                    onConnect = { connectToServer() }
                )
                }
            }

            AnimatedVisibility(
                visible = failure != null,
                enter = fadeIn(), exit = fadeOut()
            ) {
                Text(
                    failure ?: "",
                    fontSize = 14.sp, color = ODanger,
                    modifier = Modifier.padding(top = 16.dp)
                )
            }

            Spacer(Modifier.height(22.dp))
            PrimaryButton(
                text = when {
                    busy && loginMode -> "מתחבר…"
                    busy -> "יוצר משתמש…"
                    loginMode && useRecovery -> "שחזר והתחבר"
                    loginMode -> "התחבר"
                    else -> "צור משתמש"
                },
                busy = busy
            ) { submit() }

            if (hasPending && !loginMode) {
                TextButton(onClick = {
                    Account.resetPending(context)
                    hasPending = false
                    errors = emptyMap()
                    failure = null
                }) {
                    Text("התחל מחדש", color = ODim, fontSize = 14.sp)
                }
            }

            Spacer(Modifier.height(36.dp))
        }
    }
}

/**
 * חיבור ראשוני: כתובת שרת + מפתח auth. המפתח מחבר רק את
 * האפליקציה לרשת (צומת מוטמע), בלי Tailscale על כל הטלפון,
 * ולא נשמר. בלי מפתח אפשר עדיין לנסות בנתיב קיים (רשת ביתית וכו').
 */
@Composable
private fun InitialConnectionFields(
    serverText: String,
    onServerChange: (String) -> Unit,
    serverError: String?,
    authKey: String,
    onAuthKeyChange: (String) -> Unit,
    showAuthKey: Boolean,
    onToggleAuthKey: () -> Unit,
    connecting: Boolean,
    connectionError: String?,
    tsnetStatus: dev.tsnetandroid.TsnetStatus?,
    onConnect: () -> Unit
) {
    OnboardingField(
        value = serverText,
        onValueChange = onServerChange,
        label = "כתובת שרת",
        placeholder = "http://100.x.x.x:8769",
        icon = Icons.Outlined.Dns,
        error = serverError,
        keyboardType = KeyboardType.Uri,
        ltr = true
    )
    OnboardingField(
        value = authKey,
        onValueChange = onAuthKeyChange,
        label = "מפתח חיבור (Auth Key, לא נשמר)",
        icon = Icons.Outlined.VpnKey,
        error = null,
        keyboardType = KeyboardType.Password,
        ltr = true,
        isPassword = true,
        showPassword = showAuthKey,
        onTogglePassword = onToggleAuthKey
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                    if (authKey.isNotBlank() && !connecting) OAccent
                    else OField
                )
                .clickable(enabled = authKey.isNotBlank() && !connecting) {
                    onConnect()
                }
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                if (connecting) "מתחבר…" else "חבר לשרת",
                fontSize = 14.5.sp,
                color = if (authKey.isNotBlank() && !connecting)
                    Color.White else ODim
            )
        }
        if (connecting) {
            CircularProgressIndicator(
                color = OAccent, strokeWidth = 2.5.dp,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    Text(
        when {
            connecting ->
                "מתחבר לרשת…" +
                    (tsnetStatus?.state?.takeIf { it.isNotBlank() }
                        ?.let { " (מצב: $it)" } ?: "")
            connectionError != null -> connectionError
            tsnetStatus?.isConnected == true ->
                "מחובר לרשת" +
                    (tsnetStatus.tags.firstOrNull()
                        ?.let { " · $it" } ?: "") +
                    (tsnetStatus.ips.firstOrNull()
                        ?.let { " · $it" } ?: "")
            else ->
                "המפתח מחבר רק את האפליקציה לרשת, בלי Tailscale " +
                    "על כל הטלפון. בגלריה נכנסים עם שם וסיסמה משלך."
        },
        fontSize = 12.5.sp,
        color = if (connectionError != null) ODanger else ODim
    )
}

/** כפתור העתקת מפתח השחזור, עם חיווי קצר אחרי ההעתקה. */
@Composable
private fun RecoveryKeyCopyButton(recoveryKey: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(recoveryKey) { mutableStateOf(false) }
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (copied) Color(0xFF1E3A2A) else OField)
            .border(
                1.dp,
                if (copied) Color(0xFF4ADE80) else OBorder,
                RoundedCornerShape(999.dp)
            )
            .clickable {
                clipboard.setText(AnnotatedString(recoveryKey))
                copied = true
            }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                if (copied) Icons.Filled.Check else Icons.Outlined.ContentCopy,
                contentDescription = null,
                tint = if (copied) Color(0xFF4ADE80) else OAccent,
                modifier = Modifier.size(19.dp)
            )
            Text(
                if (copied) "הועתק" else "העתק מפתח",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = OTxt
            )
        }
    }
}

@Composable
private fun PrimaryButton(text: String, busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (busy) OAccent.copy(alpha = 0.55f) else OAccent)
            .clickable(enabled = !busy) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (busy) {
            CircularProgressIndicator(
                color = Color.White, strokeWidth = 2.5.dp,
                modifier = Modifier.size(24.dp)
            )
        } else {
            Text(
                text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}

@Composable
private fun OnboardingField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    placeholder: String? = null,
    error: String?,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    ltr: Boolean = false,
    isPassword: Boolean = false,
    showPassword: Boolean = false,
    onTogglePassword: (() -> Unit)? = null
) {
    Column(modifier) {
        val field: @Composable () -> Unit = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label, color = ODim, fontSize = 14.sp) },
                placeholder = placeholder?.let {
                    { Text(it, color = ODim, fontSize = 14.sp) }
                },
                leadingIcon = {
                    Icon(icon, contentDescription = null, tint = ODim,
                        modifier = Modifier.size(21.dp))
                },
                trailingIcon = if (isPassword && onTogglePassword != null) {
                    {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable { onTogglePassword() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (showPassword) Icons.Outlined.VisibilityOff
                                else Icons.Outlined.Visibility,
                                contentDescription = if (showPassword)
                                    "הסתר סיסמה" else "הצג סיסמה",
                                tint = ODim, modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                } else null,
                singleLine = true,
                isError = error != null,
                visualTransformation = if (isPassword && !showPassword)
                    PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isPassword &&
                        keyboardType == KeyboardType.Text
                    ) KeyboardType.NumberPassword else keyboardType),
                shape = RoundedCornerShape(Coss.RadiusSmall),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OAccent,
                    unfocusedBorderColor = OBorder,
                    errorBorderColor = ODanger,
                    focusedContainerColor = OField,
                    unfocusedContainerColor = OField,
                    errorContainerColor = OField,
                    focusedTextColor = OTxt, unfocusedTextColor = OTxt,
                    errorTextColor = OTxt, cursorColor = OAccent
                )
            )
        }
        if (ltr) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                field()
            }
        } else {
            field()
        }
        if (error != null) {
            Text(
                error, fontSize = 12.5.sp, color = ODanger,
                modifier = Modifier.padding(start = 6.dp, top = 5.dp)
            )
        }
    }
}

/**
 * מקטע חשבון בתוך קבוצת "חשבון" בהגדרות: מי מחובר, או כפתור
 * ליצירת משתמש. בלי כרטיס משלו — הכרטיס הוא של הקבוצה.
 */
@Composable
fun AccountSettingsSection(onCreateAccount: () -> Unit) {
    val context = LocalContext.current
    val info = remember { Account.info(context) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 17.dp)
    ) {
        Text(
            "חשבון גלריה", fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold, color = OTxt
        )
        Spacer(Modifier.height(4.dp))
        if (info != null) {
            Text(info.displayName, fontSize = 14.5.sp, color = OTxt)
            Text(
                "סיסמה אחת פותחת את כל הגלריה. האלבום הפרטי " +
                    "נפתח רק " +
                    "בסיסמה הנפרדת שלו.",
                fontSize = 13.sp, color = ODim
            )
            // סיסמה ומפתח שחזור. עדכון העטיפות
            // בשרת קורה בשקט אחרי פתיחה בסיסמה, בלי כפתור ידני.
            Spacer(Modifier.height(12.dp))
            var password by remember { mutableStateOf("") }
            var showPassword by remember { mutableStateOf(false) }
            var newPassword by remember { mutableStateOf("") }
            var showNewPassword by remember { mutableStateOf(false) }
            var msg by remember { mutableStateOf<String?>(null) }
            var busy by remember { mutableStateOf(false) }
            var shownRecovery by remember { mutableStateOf<String?>(null) }
            val scope = rememberCoroutineScope()
            val hasAccount = Account.hasVault(context)
            OnboardingField(
                value = password,
                onValueChange = { password = it },
                label = "סיסמה נוכחית",
                icon = Icons.Outlined.Lock,
                error = null,
                keyboardType = KeyboardType.NumberPassword,
                isPassword = true,
                showPassword = showPassword,
                onTogglePassword = { showPassword = !showPassword }
            )
            if (hasAccount) {
                Spacer(Modifier.height(10.dp))
                OnboardingField(
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = "סיסמה חדשה (רק אם רוצים לשנות)",
                    icon = Icons.Outlined.Lock,
                    error = null,
                    keyboardType = KeyboardType.NumberPassword,
                    isPassword = true,
                    showPassword = showNewPassword,
                    onTogglePassword = { showNewPassword = !showNewPassword }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!hasAccount) {
                    // חשבון ישן בלי סיסמה ומפתח שחזור: פעולה אחת ברורה.
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(OAccent)
                            .clickable(enabled = !busy && password.isNotEmpty()) {
                                busy = true
                                msg = null
                                scope.launch {
                                    val result = Account.completeVault(
                                        context, password
                                    )
                                    busy = false
                                    if (result.recoveryKey != null) {
                                        shownRecovery = result.recoveryKey
                                        msg = "מפתח השחזור מוכן. " +
                                            "כתוב אותו על נייר ושמור " +
                                            "במקום בטוח."
                                    } else {
                                        msg = result.error
                                            ?: "ההגדרה נכשלה. נסה שוב."
                                    }
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            "הגדר מפתח שחזור",
                            fontSize = 14.5.sp, color = Color.White
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (newPassword.length >= 4) OAccent
                                else OField
                            )
                            .clickable(
                                enabled = !busy && newPassword.length >= 4
                            ) {
                                busy = true
                                msg = null
                                scope.launch {
                                    val result = Account.changePassword(
                                        context, password, newPassword
                                    )
                                    busy = false
                                    if (result.error == null) {
                                        password = ""
                                        newPassword = ""
                                        msg = "הסיסמה שונתה."
                                    } else {
                                        msg = result.error
                                    }
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            "שנה סיסמה",
                            fontSize = 14.5.sp,
                            color = if (newPassword.length >= 4)
                                Color.White else ODim
                        )
                    }
                }
            }
            if (hasAccount) {
                TextButton(onClick = {
                    if (password.isEmpty()) {
                        msg = "הקלד סיסמה נוכחית כדי לראות את מפתח השחזור."
                    } else {
                        scope.launch {
                            Account.completeVault(context, password)
                        }
                        val rk = Account.recoveryKeyWithPassword(
                            context, password
                        )
                        if (rk != null) {
                            shownRecovery = rk
                            msg = null
                        } else if (Account.masterKeyWithPassword(
                                context, password
                            ) == null
                        ) {
                            msg = "הסיסמה לא נכונה."
                        } else {
                            msg = "מפתח השחזור הוצג ביצירת החשבון " +
                                "ואינו נשמר בטלפון הזה. " +
                                "שמור את הנייר שכתבת עליו."
                        }
                    }
                }) {
                    Text("מפתח שחזור", color = OAccent, fontSize = 14.sp)
                }
            }
            if (msg != null) {
                Spacer(Modifier.height(8.dp))
                Text(msg!!, fontSize = 13.sp, color = ODim)
            }
            val rk = shownRecovery
            if (rk != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "מפתח שחזור — כתוב על נייר ושמור במקום בטוח:",
                    fontSize = 13.5.sp, color = OTxt
                )
                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Ltr
                ) {
                    Text(rk, fontSize = 15.sp, color = OAccent)
                }
                Spacer(Modifier.height(10.dp))
                RecoveryKeyCopyButton(rk)
            }
        } else {
            Text(
                "עוד לא נוצר משתמש. תבחר שם וסיסמה אחת " +
                    "שפותחת את כל הגלריה.",
                fontSize = 13.sp, color = ODim
            )
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(OAccent)
                    .clickable { onCreateAccount() }
                    .padding(horizontal = 22.dp, vertical = 11.dp)
            ) {
                Text("צור משתמש או התחבר", fontSize = 15.sp, color = Color.White)
            }
        }
    }
}
