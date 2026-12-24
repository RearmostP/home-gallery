package com.rearmostp.homegallery.compose

import android.content.Context
import dev.tsnetandroid.HttpResult
import dev.tsnetandroid.TsnetClient
import dev.tsnetandroid.TsnetStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * צומת Tailscale מוטמע בתוך האפליקציה (tsnet, מודול :tsnet-android).
 *
 * ניתוב: כש[isEnabled] דלוק והצומת מחובר (state=Running), כל בקשות
 * Api/ImageLoader/הורדה/העלאה/גיבוי עוברות דרך הצומת לשרת הגלריה.
 * כשכבוי או לא מחובר — fallback לחיבור ה-Tailscale של המכשיר, כמו קודם.
 * בקשה שכבר יצאה דרך הצומת ונכשלה לא נופלת בשקט למכשיר, כדי
 * שלא תצא בטעות בנתיב אחר מזה שהמשתמש בחר.
 *
 * חיבור אחד בלבד (1.18.0): או חשבון Tailscale בדפדפן או מפתח auth,
 * לא שניהם. מעבר בין השניים מנתק את הקודם באמת — logout מה-tailnet,
 * עצירת הצומת ומחיקת המצב השמור ב-filesDir/tsnet — ורק אז יוצר צומת
 * חדש. זה מתקן את הבאג שבו הכנסת מפתח בזמן חיבור חשבון קיים פשוט
 * התעלמה מהמפתח (צומת רץ חוזר מיד, ומצב שמור עם התחברות גורם
 * ל-tsnet להתעלם ממפתח גם אחרי עצירה).
 *
 * חיבור מפתח תמיד יוצר צומת חדש בשם gallery-app. האפליקציה לא
 * מפרסמת תג (1.18.1): פרסום tag:gallery דחה רישום כשהמפתח לא
 * נוצר עם התג הזה או כשהתג לא הוגדר ב-tagOwners במדיניות, והצומת
 * נתקע בלי להתחבר. מפתח שנוצר עם תג עדיין נותן לצומת את התג
 * מהמפתח עצמו; מפתח רגיל יוצר מכשיר של בעל המפתח. חיבור חשבון שומר על השם
 * הישן rearmostp-gallery-app. "עצור חיבור" מנתק ומנקה מצב ומכבה את
 * המתג; חיבור מחדש אחריו דורש מפתח או התחברות בדפדפן. המתג נשאר
 * כוונת חיבור אוטומטי רק כל עוד לא עצרו: בהפעלה הצומת עולה מהמצב
 * השמור באותו מצב חיבור (חשבון/מפתח) בלי התחברות מחדש.
 *
 * זהות: הצומת הוא רק תחבורה לרשת. המשפחה נכנסת עם מפתח auth
 * ידני משותף, ומי אתה בגלריה נקבע לפי שם וסיסמה של חשבון
 * הגלריה (סשן בשרת, ראו Account). המפתח לא נשמר באפליקציה —
 * רק מועבר לחיבור ונשכח.
 */
object GalleryTsnet {
    private const val PREFS = "gallery"
    private const val KEY_ENABLED = "tsnet_enabled"
    private const val KEY_NOTIFY = "tsnet_notify"
    private const val KEY_MODE = "tsnet_mode"

    const val MODE_ACCOUNT = "account"
    const val MODE_AUTHKEY = "authkey"

    /** שם הצומת בחיבור חשבון (כמו לפני 1.18.0). */
    const val HOSTNAME = "rearmostp-gallery-app"

    /** שם הצומת בחיבור מפתח; לכל בן משפחה אותו שם, Tailscale ממספר. */
    const val AUTHKEY_HOSTNAME = "gallery-app"


    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var client: TsnetClient? = null

    /** ההגדרות שהלקוח הנוכחי נבנה איתן; שינוי דורש לקוח חדש. */
    @Volatile
    private var clientNotify: Boolean? = null

    @Volatile
    private var clientMode: String? = null

    @Volatile
    private var cachedStatus: TsnetStatus = TsnetStatus.STOPPED

    @Volatile
    private var cachedAtMs: Long = 0

    /** מסדר חיבור/ניתוק/מעבר שלא יתחרו זה בזה. */
    private val lifecycleMutex = Mutex()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, v: Boolean) =
        prefs(ctx).edit().putBoolean(KEY_ENABLED, v).apply()

    /** התראה קבועה (foreground service) ששומרת את הצומת חי ברקע. */
    fun isNotify(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_NOTIFY, true)

    /**
     * מצב החיבור האחרון: [MODE_ACCOUNT], [MODE_AUTHKEY] או "" אם מעולם
     * לא חובר. נשמר גם אחרי עצירה כדי שהממשק ידע לבקש מפתח מחדש
     * במקום לפתוח התחברות חשבון; המצב השמור של הצומת עצמו נמחק.
     */
    fun mode(ctx: Context): String =
        prefs(ctx).getString(KEY_MODE, "") ?: ""

    private fun setMode(ctx: Context, mode: String) =
        prefs(ctx).edit().putString(KEY_MODE, mode).apply()

    val isRunning: Boolean get() = client?.isRunning == true

    /**
     * מצב החיבור בפועל: לפני 1.18.0 לא נשמר מצב, ומצב שמור קיים הוא
     * בהכרח חשבון דפדפן, אז לא מנקים אותו במעבר הראשון לחשבון.
     */
    private fun effectiveMode(ctx: Context): String =
        mode(ctx).ifBlank { if (hasSavedState(ctx)) MODE_ACCOUNT else "" }

    private fun stateDir(ctx: Context) = File(ctx.filesDir, "tsnet")

    /** האם יש מצב צומת שמור שאפשר לעלות ממנו בלי התחברות מחדש. */
    fun hasSavedState(ctx: Context): Boolean =
        stateDir(ctx).listFiles()?.isNotEmpty() == true

    private fun obtainClient(ctx: Context, mode: String): TsnetClient {
        val notify = isNotify(ctx)
        val existing = client
        if (existing != null && clientNotify == notify && clientMode == mode) {
            return existing
        }
        val created = TsnetClient(
            context = ctx,
            config = TsnetClient.Config(
                hostname = if (mode == MODE_AUTHKEY) AUTHKEY_HOSTNAME else HOSTNAME,
                stateDir = stateDir(ctx),
                foregroundService = notify,
                notificationTitle = "גלריה — Tailscale",
                notificationText = "חיבור Tailscale בתוך האפליקציה פעיל",
                // בלי AdvertiseTags: ראו הערת הראש. תג מגיע מהמפתח
                // עצמו אם נוצר עם תג; דרישת תג מהאפליקציה שוברת
                // רישום עם מפתח רגיל.
                advertiseTags = emptyList()
            )
        )
        client = created
        clientNotify = notify
        clientMode = mode
        return created
    }

    /**
     * מנתק את הצומת הנוכחי. עם [wipe] גם logout מה-tailnet ומחיקת
     * המצב השמור, כדי שהזהות הקודמת לא תחזור בחיבור הבא. בלי wipe
     * (הפעלה מחדש לשינוי התראה) המצב נשמר והחיבור חוזר כמו שהיה.
     * חייב להיקרא תחת [lifecycleMutex].
     */
    private suspend fun disconnectLocked(ctx: Context, wipe: Boolean) {
        val c = client
        if (c != null) {
            if (wipe) runCatching { c.logout() }
            runCatching { c.stop() }
        }
        client = null
        clientNotify = null
        clientMode = null
        if (wipe) {
            withContext(Dispatchers.IO) {
                runCatching { stateDir(ctx).deleteRecursively() }
            }
        }
        cachedStatus = TsnetStatus.STOPPED
        cachedAtMs = 0
    }

    /** מפעיל צומת במצב נתון; חייב להיקרא תחת [lifecycleMutex]. */
    private suspend fun startLocked(ctx: Context, mode: String, authKey: String?) {
        val c = obtainClient(ctx, mode)
        if (c.isRunning) return
        try {
            c.start(authKey?.trim()?.ifBlank { null })
        } catch (e: Exception) {
            // מהרקע (גיבוי) Android יכול לאסור פתיחת foreground service;
            // הצומת עצמו כבר עלה לפני ניסיון השירות, אז זה לא כשל חיבור.
            if (!c.isRunning) throw e
        }
        cachedAtMs = 0
    }

    /**
     * חיבור עם מפתח auth: תמיד צומת חדש. חיבור קודם — חשבון
     * או מפתח — מנותק ומנוקה קודם, כדי שלא יישארו שני חיבורים
     * וכדי שהמפתח באמת ייכנס לתוקף במקום זהות שמורה.
     */
    suspend fun connectAuthKey(context: Context, authKey: String) {
        init(context)
        val ctx = appContext!!
        val key = authKey.trim()
        require(key.isNotBlank()) { "Auth Key ריק" }
        require(key.startsWith("tskey-auth-")) {
            "זה לא Auth Key (צריך להתחיל ב-tskey-auth-). " +
                "צור Auth Key בהגדרות Tailscale, לא API token."
        }
        lifecycleMutex.withLock {
            disconnectLocked(ctx, wipe = true)
            setMode(ctx, MODE_AUTHKEY)
            startLocked(ctx, MODE_AUTHKEY, key)
        }
    }

    /**
     * חיבור חשבון Tailscale בדפדפן. אם החיבור הנוכחי הוא מפתח,
     * הוא מנותק ומנוקה קודם וצומת החשבון נוצר מחדש; אם כבר מחובר
     * בחשבון, ממשיך כמו שהוא; מצב חשבון שמור עולה בלי התחברות.
     */
    suspend fun connectAccount(context: Context) {
        init(context)
        val ctx = appContext!!
        lifecycleMutex.withLock {
            if (effectiveMode(ctx) != MODE_ACCOUNT) {
                disconnectLocked(ctx, wipe = true)
            }
            setMode(ctx, MODE_ACCOUNT)
            startLocked(ctx, MODE_ACCOUNT, null)
        }
    }

    /**
     * חידוש החיבור השמור באותו מצב (הפעלת אפליקציה, גיבוי ברקע,
     * מתג חוזר לדלוק). לא מחליף מצב ולא מנקה; בלי מצב שמור ובלי
     * מצב חיבור קודם זה חיבור חשבון רגיל.
     */
    suspend fun resume(context: Context) {
        init(context)
        val ctx = appContext!!
        lifecycleMutex.withLock {
            val mode = effectiveMode(ctx).ifBlank { MODE_ACCOUNT }
            // מצב מפתח בלי מצב שמור (אחרי עצירה) לא עולה לבד:
            // בלי מפתח אין חיבור, ולא פותחים התחברות דפדפן במקומו.
            if (mode == MODE_AUTHKEY && !hasSavedState(ctx) && !isRunning) return
            setMode(ctx, mode)
            startLocked(ctx, mode, null)
        }
    }

    /**
     * תאימות לאחור: עם מפתח זה [connectAuthKey] (צומת חדש), בלי
     * מפתח זה [resume] (חידוש שמור, לא מעבר לחשבון).
     */
    suspend fun start(context: Context, authKey: String? = null) {
        val key = authKey?.trim()?.ifBlank { null }
        if (key != null) connectAuthKey(context, key) else resume(context)
    }

    /**
     * עוצר חיבור באמת: logout, עצירת צומת, מחיקת מצב שמור וכיבוי
     * המתג/החיבור האוטומטי. חיבור מחדש ידרוש מפתח או דפדפן.
     */
    suspend fun stop(context: Context) {
        init(context)
        val ctx = appContext!!
        setEnabled(ctx, false)
        lifecycleMutex.withLock { disconnectLocked(ctx, wipe = true) }
    }

    /** שינוי מתג ההתראה; אם הצומת רץ, מפעיל אותו מחדש עם ההגדרה החדשה. */
    suspend fun setNotify(context: Context, v: Boolean) {
        init(context)
        val ctx = appContext!!
        prefs(ctx).edit().putBoolean(KEY_NOTIFY, v).apply()
        lifecycleMutex.withLock {
            if (client?.isRunning == true && clientNotify != v) {
                val mode = effectiveMode(ctx).ifBlank { MODE_ACCOUNT }
                disconnectLocked(ctx, wipe = false)
                startLocked(ctx, mode, null)
            }
        }
    }

    /** חיבור אוטומטי בהפעלה אם המתג נשאר דלוק מהפעם הקודמת. */
    suspend fun autoStart(context: Context) {
        init(context)
        if (isEnabled(appContext!!)) runCatching { resume(context) }
    }

    /**
     * לגיבוי ברקע: מוודא שהצומת עלה ומחכה שיתחבר, עד [waitMs].
     * מחזיר true רק אם מחובר; אחרת הקורא ממשיך ב-fallback של המכשיר.
     */
    suspend fun ensureConnected(context: Context, waitMs: Long = 30_000): Boolean {
        init(context)
        val ctx = appContext!!
        if (!isEnabled(ctx)) return false
        runCatching { resume(ctx) }
        val deadline = System.currentTimeMillis() + waitMs
        while (true) {
            val s = status(force = true)
            if (s.isConnected) return true
            if (s.needsLogin || System.currentTimeMillis() >= deadline) return false
            delay(500)
        }
    }

    /**
     * מחכה שהצומת יתחבר, עד [timeoutMs]. מחזיר את הסטטוס האחרון.
     * כשל ברור עוצר מוקדם במקום ספינר של 30 שניות (1.18.1):
     * NeedsLogin שנשאר כמה שניות אחרי חיבור מפתח = המפתח נדחה,
     * Error = שגיאה, NeedsMachineAuth = ממתין לאישור. שורת לוג
     * אבחונית מהגשר נשמרת ב-error של הסטטוס המוחזר, כי lastLog
     * נדרס כל הזמן ושורת הכשל הייתה הולכת לאיבוד.
     */
    suspend fun awaitConnected(timeoutMs: Long = 30_000): TsnetStatus {
        val deadline = System.currentTimeMillis() + timeoutMs
        var needsLoginSince = 0L
        var diagnostic = ""
        while (true) {
            val s = status(force = true)
            val log = s.lastLog.trim()
            if (log.isNotBlank() && diagnostic.isBlank() &&
                listOf("error", "failed", "invalid", "not permitted",
                    "denied", "connect:").any { log.contains(it, true) }
            ) diagnostic = log
            val now = System.currentTimeMillis()
            if (s.state == "NeedsLogin") {
                if (needsLoginSince == 0L) needsLoginSince = now
            } else needsLoginSince = 0L
            val rejected = needsLoginSince != 0L &&
                now - needsLoginSince >= 6_000
            if (s.isConnected || s.state == "NeedsMachineAuth" ||
                s.state == "Error" || rejected || now >= deadline
            ) {
                return if (s.error.isBlank() && diagnostic.isNotBlank())
                    s.copy(error = diagnostic) else s
            }
            delay(500)
        }
    }

    /** הודעת כשל חיבור ברורה בעברית, עם פרט אבחוני אם יש. */
    fun describeFailure(s: TsnetStatus): String {
        val detail = listOf(s.error, s.lastLog)
            .firstOrNull { it.isNotBlank() }?.trim()
        val base = when {
            s.state == "NeedsMachineAuth" ->
                "המכשיר ממתין לאישור ב-Tailscale. אשר אותו בקונסולה ונסה שוב."
            s.state == "NeedsLogin" ->
                "המפתח נדחה ולא נוצר חיבור. בדוק שהמפתח נוצר כ-Auth Key " +
                    "עם Reusable, שלא פג תוקפו, ושהודבק במלואו."
            s.state == "Error" -> "החיבור לרשת נכשל."
            else ->
                "החיבור לרשת לא הושלם בזמן (מצב: ${s.state}). " +
                    "בדוק אינטרנט בטלפון ונסה שוב."
        }
        return if (detail.isNullOrBlank() ||
            detail.contains("NeedsLogin") && s.state == "NeedsLogin"
        ) base else "$base\nפרט: $detail"
    }

    suspend fun status(force: Boolean = false): TsnetStatus {
        val c = client ?: return TsnetStatus.STOPPED
        val now = System.currentTimeMillis()
        if (!force && now - cachedAtMs < 2_000) return cachedStatus
        val s = runCatching { c.status() }.getOrDefault(TsnetStatus.STOPPED)
        cachedStatus = s
        cachedAtMs = now
        return s
    }

    /**
     * הלקוח לניתוב, רק אם המתג דלוק והצומת מחובר כרגע.
     * null = fallback לחיבור המכשיר.
     */
    private suspend fun connectedClient(): TsnetClient? {
        val ctx = appContext ?: return null
        if (!isEnabled(ctx)) return null
        val c = client ?: return null
        return if (status().isConnected) c else null
    }

    /**
     * בקשת HTTP דרך הצומת, או null אם לא מנותב דרכו (fallback למכשיר).
     * שגיאת תחבורה דרך הצומת חוזרת ב-[HttpResult.error], בלי fallback.
     */
    suspend fun httpRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String,
        timeoutSec: Int
    ): HttpResult? {
        val c = connectedClient() ?: return null
        return c.request(method, url, headers, body, timeoutSec)
    }

    /**
     * בקשת HTTP עם גוף בינארי גולמי דרך הצומת (העלאת תמונה בלי
     * base64), או null אם לא מנותב דרכו (fallback למכשיר).
     */
    suspend fun httpRequestBytes(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: ByteArray,
        timeoutSec: Int
    ): dev.tsnetandroid.HttpResult? {
        val c = connectedClient() ?: return null
        return c.requestBytes(method, url, headers, body, timeoutSec)
    }

    /**
     * בייטים דרך הצומת (ממוזערות/הורדה), או null אם לא מנותב דרכו.
     * זורק אם הצומת מחובר אבל הבקשה נכשלה — בלי fallback שקט.
     * שים לב: הגשר חותך תשובות בינאריות ב-64MiB.
     */
    suspend fun httpBytes(url: String, headers: Map<String, String>): ByteArray? {
        val c = connectedClient() ?: return null
        return c.fetchBytes(method = "GET", url = url, headers = headers, timeoutSec = 300)
    }
}
