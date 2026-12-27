package com.rearmostp.homegallery.compose

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * חשבון גלריה וזהות קריפטוגרפית בטלפון.
 *
 * מסלול יצירת משתמש (לפי RearmostP): שם פרטי ומשפחה וסיסמה שהמשתמש
 * בוחר. אין מייל ואין טלפון — גלריה פרטית, כולם מכירים את כולם.
 * הסיסמה נשארת רק בטלפון ולא נשלחת לשרת לעולם; היא מצפינה כאן
 * את המפתח הפרטי X25519. לשרת (POST /users)
 * נשלחים רק השם, המפתח הציבורי ועטיפות הכספת האטומות.
 *
 * מסלול הצפנה סופי (הוחלט 2026-12-22): סיסמה פותחת כספת בהקמה
 * ובמכשיר חדש, ביומטרי דרך Android Keystore פותח ביום-יום
 * (VaultBiometric), ומפתח שחזור על נייר הוא דרך השחזור.
 * masterKey עטוף בסיסמה ובמפתח השחזור, המפתח הפרטי עטוף
 * ב-masterKey, albumKey עטוף ב-masterKey ובשיתוף במפתח הציבורי
 * של החבר, fileKey עטוף ב-albumKey, ותמונה/ממוזערות/מטא מוצפנים
 * בטלפון. בכניסה מקלידים את השם המלא, האפליקציה מזהה משתמש
 * בשרת לפי שם, והסיסמה המקומית פותחת את הכספת.
 *
 * המפתח נוצר ונשמר (מוצפן בסיסמה) לפני השליחה, כך שניסיון חוזר
 * אחרי כשל רשת משתמש באותו מפתח ואותם פרטים — השרת מחזיר את אותו
 * משתמש בלי כפילות (idempotent).
 *
 * זהות בשרת (2026-12-24): חשבון הגלריה, לא חשבון ה-Tailscale.
 * המשפחה נכנסת לרשת עם מפתח auth ידני אחד משותף — הוא רק פותח
 * את הרשת, וכולם נראים דרכו אותו חשבון Tailscale. מי אתה בגלריה
 * נקבע כאן: שם וסיסמה משלך פותחים את הכספת בטלפון, והוכחת כספת
 * אחת (HMAC, בלי סיסמה ובלי masterKey) מחליפה בשרת טוקן סשן
 * (POST /session) שנשמר באחסון הפרטי של האפליקציה ונשלח כ-
 * Authorization: Bearer בכל בקשה. ככה גם תור ההעלאה ברקע עובד
 * כשהאפליקציה סגורה, ויציאה מהחשבון מבטלת את הטוקן בשרת.
 */
object Account {
    private const val PREFS = "gallery"
    // No built-in server address: each user enters their own server
    // (for example http://100.x.x.x:8769) on first connection.
    const val DEFAULT_ACCOUNT_SERVER = ""

    data class Info(
        val userId: String,
        val firstName: String,
        val lastName: String,
        val fingerprint: String,
        val server: String
    ) {
        val displayName: String get() = "$firstName $lastName".trim()
    }

    /** פרטים שנשמרו לפני שליחה, כדי שניסיון חוזר יהיה זהה. */
    data class Pending(
        val firstName: String,
        val lastName: String,
        val server: String
    )

    /** משתמש בשרת לשליפה פנימית בכניסה לפי שם: שם וטביעת מפתח בלבד. */
    data class DirectoryUser(
        val userId: String,
        val firstName: String,
        val lastName: String,
        val fingerprint: String
    ) {
        val displayName: String get() = "$firstName $lastName".trim()
    }

    sealed interface Result {
        data class Success(
            val info: Info, val created: Boolean,
            val recoveryKey: String? = null
        ) : Result
        data class FieldErrors(val fields: Map<String, String>) : Result
        data class Failure(val message: String) : Result
    }

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun server(ctx: Context): String =
        prefs(ctx).getString("account_server", DEFAULT_ACCOUNT_SERVER)
            ?: DEFAULT_ACCOUNT_SERVER

    fun setServer(ctx: Context, addr: String) {
        prefs(ctx).edit().putString("account_server", addr).apply()
    }

    fun info(ctx: Context): Info? {
        val p = prefs(ctx)
        // ניקוי פרטי קשר מגרסאות קודמות: לא נשמרים יותר בכלל.
        if (p.contains("account_email") || p.contains("account_phone")) {
            p.edit().remove("account_email").remove("account_phone").apply()
        }
        val id = p.getString("account_id", null) ?: return null
        return Info(
            userId = id,
            firstName = p.getString("account_first", "") ?: "",
            lastName = p.getString("account_last", "") ?: "",
            fingerprint = p.getString("account_fingerprint", "") ?: "",
            server = server(ctx)
        )
    }

    /** יציאה מלאה מהחשבון בטלפון. בחזרה בוחרים משתמש וסיסמה. */
    fun signOut(ctx: Context) {
        // גיבוי אוטומטי שייך לחשבון: מכבים ומוחקים מפתחות שמורים.
        Backup.clearForSignOut(ctx)
        val e = prefs(ctx).edit()
        listOf(
            "account_id", "account_first", "account_last",
            "account_fingerprint", "account_public_key",
            "account_private_enc", "account_salt", "account_iv",
            "vault_master_enc", "vault_recovery_enc",
            "gallery_session_token", "gallery_session_user",
            "gallery_session_server"
        ).forEach { e.remove(it) }
        e.apply()
    }

    // -- סשן חשבון בשרת ------------------------------------------------
    // הטוקן שייך למשתמש ולשרת מסוימים; אם אחד מהם השתנה הוא לא
    // נשלח בכלל. נעילה רגילה לא מבטלת אותו (העלאה ברקע ממשיכה),
    // יציאה מהחשבון כן.

    fun sessionToken(ctx: Context): String? {
        val p = prefs(ctx)
        val token = p.getString("gallery_session_token", null)
        if (token.isNullOrBlank()) return null
        val info = info(ctx) ?: return null
        if (p.getString("gallery_session_user", null) != info.userId) {
            return null
        }
        if (p.getString("gallery_session_server", null) != info.server) {
            return null
        }
        return token
    }

    private fun storeSession(
        ctx: Context, userId: String, server: String, token: String
    ) {
        prefs(ctx).edit()
            .putString("gallery_session_token", token)
            .putString("gallery_session_user", userId)
            .putString("gallery_session_server", server)
            .apply()
    }

    /**
     * מחליף הוכחת כספת בטוקן סשן של חשבון הגלריה. נקרא אחרי כל
     * פתיחה (סיסמה/ביומטרי/שחזור) ולפני טעינה מהשרת, כך שטוקן
     * שפג או בוטל מתחדש מעצמו. כשל (אין רשת) לא נועל את הגלריה:
     * המטמון המקומי עדיין נפתח, והניסיון הבא יחדש.
     */
    suspend fun establishSession(
        ctx: Context, masterKey: ByteArray
    ): Boolean {
        val info = info(ctx) ?: return false
        val body = JSONObject()
            .put("user_id", info.userId)
            .put("proof", vaultProof(masterKey))
        val (status, text) = try {
            postJson(info.server, "/session", body)
        } catch (_: Exception) {
            return false
        }
        if (status != 200) return false
        val token = runCatching {
            JSONObject(text).optString("session_token")
        }.getOrDefault("")
        if (token.isBlank()) return false
        storeSession(ctx, info.userId, info.server, token)
        return true
    }

    /** ביטול הטוקן בשרת ביציאה מהחשבון. best-effort. */
    suspend fun revokeSession(ctx: Context) {
        val info = info(ctx) ?: return
        val token = sessionToken(ctx) ?: return
        runCatching {
            requestJson(
                info.server, "DELETE", "/session", null,
                authToken = token
            )
        }
    }

    fun pending(ctx: Context): Pending? {
        val p = prefs(ctx)
        if (p.getString("account_public_key", null) == null) return null
        if (p.getString("account_id", null) != null) return null
        return Pending(
            firstName = p.getString("account_first", "") ?: "",
            lastName = p.getString("account_last", "") ?: "",
            server = server(ctx)
        )
    }

    /** מוחק זהות שטרם נרשמה בשרת, כדי להתחיל עם מפתח חדש. */
    fun resetPending(ctx: Context) {
        if (info(ctx) != null) return
        prefs(ctx).edit()
            .remove("account_public_key")
            .remove("account_private_enc")
            .remove("account_salt")
            .remove("account_iv")
            .remove("account_first")
            .remove("account_last")
            .remove("account_email")
            .remove("account_phone")
            .remove("vault_master_enc")
            .remove("vault_recovery_enc")
            .apply()
    }

    /**
     * יוצר משתמש בשרת. [password] נשארת בטלפון: היא מצפינה את
     * המפתח הפרטי מקומית ולא נכנסת לגוף הבקשה.
     */
    suspend fun createUser(
        ctx: Context,
        firstName: String,
        lastName: String,
        password: String,
        serverAddr: String
    ): Result {
        val first = firstName.trim().replace(Regex("\\s+"), " ")
        val last = lastName.trim().replace(Regex("\\s+"), " ")
        val server = normalizeServer(serverAddr)
            ?: return Result.FieldErrors(
                mapOf("server" to "כתובת שרת לא תקינה")
            )

        val local = validateLocal(first, last, password)
        if (local.isNotEmpty()) return Result.FieldErrors(local)

        // זהות: קיימת מהניסיון הקודם או חדשה. נשמרת לפני שליחה.
        val publicKeyB64 = try {
            withContext(Dispatchers.Default) {
                ensureIdentity(ctx, password)
            }
        } catch (e: WrongPasswordException) {
            return Result.FieldErrors(
                mapOf(
                    "password" to
                        "הסיסמה לא תואמת לניסיון הקודם. " +
                        "אפשר להתחיל מחדש למטה."
                )
            )
        }

        prefs(ctx).edit()
            .putString("account_first", first)
            .putString("account_last", last)
            .remove("account_email")
            .remove("account_phone")
            .putString("account_server", server)
            .apply()

        // כספת: masterKey + מפתח שחזור נוצרים בטלפון, נשמרים כאן
        // מוצפנים בסיסמה (כדי שניסיון חוזר יציג אותו מפתח שחזור),
        // ולשרת נשלחות רק העטיפות האטומות.
        val vault = try {
            withContext(Dispatchers.Default) {
                buildVault(ctx, password)
            }
        } catch (e: VaultAlreadyExistsException) {
            return Result.Failure(
                "בטלפון כבר יש חשבון קיים. התחבר אליו במקום " +
                    "ליצור משתמש חדש."
            )
        } catch (e: Exception) {
            return Result.Failure("יצירת החשבון בטלפון נכשלה. נסה שוב.")
        }

        val body = JSONObject()
            .put("first_name", first)
            .put("last_name", last)
            .put("public_key", publicKeyB64)
            .put("vault", vault.json)
        // בכוונה בלי password/private_key: השרת דוחה אותם, והם
        // לא עוזבים את הטלפון.

        val (status, text) = try {
            postJson(server, "/users", body)
        } catch (_: Exception) {
            return Result.Failure(connectionFailureMessage(server))
        }

        val json = runCatching { JSONObject(text) }.getOrNull()
        return when (status) {
            200, 201 -> {
                val user = json?.optJSONObject("user")
                val id = user?.optString("id").orEmpty()
                if (id.isBlank()) {
                    Result.Failure("השרת ענה בלי מזהה משתמש. נסה שוב.")
                } else {
                    val fingerprint = user?.optString("fingerprint")
                        ?.ifBlank { null }
                        ?: fingerprintOf(publicKeyB64)
                    prefs(ctx).edit()
                        .putString("account_id", id)
                        .putString("account_fingerprint", fingerprint)
                        .apply()
                    json?.optString("session_token")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { storeSession(ctx, id, server, it) }
                    Result.Success(
                        Info(id, first, last, fingerprint, server),
                        created = json?.optBoolean("created", status == 201) ?: (status == 201),
                        recoveryKey = vault.recoveryKeyText
                    )
                }
            }
            400 -> {
                val fieldsObj = json?.optJSONObject("fields")
                if (fieldsObj != null && fieldsObj.length() > 0) {
                    val map = mutableMapOf<String, String>()
                    val keys = fieldsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        map[k] = hebrewFieldError(k, fieldsObj.optString(k))
                    }
                    Result.FieldErrors(map)
                } else {
                    Result.Failure("השרת דחה את הפרטים. בדוק אותם ונסה שוב.")
                }
            }
            409 -> Result.Failure(
                "כבר קיים משתמש עם המפתח הזה. " +
                    "אם זה אתה, התחבר לחשבון הקיים במקום ליצור חדש."
            )
            else -> Result.Failure(
                "השרת החזיר שגיאה (HTTP $status). נסה שוב בעוד רגע."
            )
        }
    }

    private fun validateLocal(
        first: String, last: String, password: String
    ): Map<String, String> {
        val errors = mutableMapOf<String, String>()
        if (first.isBlank()) errors["first_name"] = "צריך שם פרטי"
        if (last.isBlank()) errors["last_name"] = "צריך שם משפחה"
        if (password.length < 4) {
            errors["password"] = "סיסמה של לפחות 4 תווים"
        }
        return errors
    }

    private fun hebrewFieldError(field: String, serverMsg: String): String =
        when {
            serverMsg.contains("required") && field == "first_name" ->
                "צריך שם פרטי"
            serverMsg.contains("required") && field == "last_name" ->
                "צריך שם משפחה"
            serverMsg.contains("too long") -> "ארוך מדי"
            field == "public_key" ->
                "בעיה ביצירת החשבון בטלפון. התחל מחדש למטה."
            else -> "ערך לא תקין"
        }

    fun normalizeServer(raw: String): String? {
        var addr = raw.trim().trimEnd('/')
        if (addr.isEmpty()) return null
        if (!addr.startsWith("http://") && !addr.startsWith("https://")) {
            addr = "http://$addr"
        }
        return runCatching {
            val url = URL(addr)
            if (url.host.isNullOrBlank()) null else addr
        }.getOrNull()
    }

    private suspend fun postJson(
        server: String, path: String, body: JSONObject
    ): Pair<Int, String> = requestJson(server, "POST", path, body)

    /**
     * הודעת כשל חיבור לפי סוג כתובת השרת. כתובת Tailscale
     * (100.64.0.0/10, IPv6 של Tailscale או ‎*.ts.net) כנראה אומרת
     * שהמכשיר לא מחובר לרשת; כתובת אחרת כנראה לא קיימת או
     * שהשרת לא מגיב.
     */
    fun connectionFailureMessage(serverAddr: String): String {
        val server = normalizeServer(serverAddr)
            ?: return "כתובת שרת לא תקינה. בדוק את הכתובת ונסה שוב."
        val host = runCatching { URL(server).host }.getOrNull()
            ?.trim('[', ']')?.lowercase().orEmpty()
        val ipv4 = host.split('.').mapNotNull { it.toIntOrNull() }
        val isTailscaleIpv4 = ipv4.size == 4 && ipv4[0] == 100 &&
            ipv4[1] in 64..127
        val isTailscale = isTailscaleIpv4 ||
            host == "ts.net" || host.endsWith(".ts.net") ||
            host.startsWith("fd7a:115c:a1e0:")
        return if (isTailscale) {
            "אינך מחובר לרשת Tailscale, או שכתובת השרת לא קיימת. " +
                "בדוק שה-Tailscale מחובר ושהכתובת נכונה, ונסה שוב."
        } else {
            "כתובת השרת לא קיימת או שהשרת לא מגיב. " +
                "בדוק את הכתובת ושהשרת דלוק, ונסה שוב."
        }
    }

    /** רשימת המשתמשים בשרת, לשליפה פנימית בזיהוי לפי שם מוקלד. */
    suspend fun directory(serverAddr: String): List<DirectoryUser> {
        val server = normalizeServer(serverAddr)
            ?: throw IllegalArgumentException("כתובת שרת לא תקינה. בדוק את הכתובת ונסה שוב.")
        val (status, text) = try {
            requestJson(server, "GET", "/users", null)
        } catch (_: Exception) {
            throw RuntimeException(connectionFailureMessage(server))
        }
        if (status != 200) {
            throw RuntimeException("השרת החזיר שגיאה (HTTP $status)")
        }
        val arr = JSONObject(text).optJSONArray("users")
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val u = arr.optJSONObject(i) ?: return@mapNotNull null
            DirectoryUser(
                userId = u.optString("id"),
                firstName = u.optString("first_name"),
                lastName = u.optString("last_name"),
                fingerprint = u.optString("fingerprint")
            )
        }.filter { it.userId.isNotBlank() }
    }

    private suspend fun requestJson(
        server: String, method: String, path: String, body: JSONObject?,
        authToken: String? = null
    ): Pair<Int, String> {
        // דרך צומת ה-tsnet המוטמע כשהוא מחובר, אחרת דרך המכשיר.
        // בלי fallback שקט אחרי כשל בצומת.
        val viaTsnet = GalleryTsnet.httpRequest(
            method = method,
            url = server + path,
            headers = buildMap {
                put("Accept", "application/json")
                put("Content-Type", "application/json; charset=utf-8")
                put("X-Client", "gallery")
                if (authToken != null) {
                    put("Authorization", "Bearer $authToken")
                }
            },
            body = body?.toString() ?: "",
            timeoutSec = 30
        )
        if (viaTsnet != null) {
            if (viaTsnet.error.isNotEmpty()) {
                throw RuntimeException(
                    "חיבור Tailscale באפליקציה נכשל: ${viaTsnet.error}"
                )
            }
            return viaTsnet.status to viaTsnet.body
        }
        return withContext(Dispatchers.IO) {
            val c = URL(server + path).openConnection() as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 30000
            c.doOutput = body != null
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("X-Client", "gallery")
            if (authToken != null) {
                c.setRequestProperty("Authorization", "Bearer $authToken")
            }
            if (body != null) {
                c.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            c.disconnect()
            code to text
        }
    }

    // -- כספת, כניסה ושחזור -------------------------------------------

    class VaultMaterial(
        val json: JSONObject,
        val masterKey: ByteArray,
        val recoveryKeyText: String
    )

    private fun aesGcmEncrypt(key: ByteArray, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun aesGcmDecrypt(key: ByteArray, blob: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, blob.copyOfRange(0, 12))
        )
        return cipher.doFinal(blob.copyOfRange(12, blob.size))
    }

    private fun b64(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun wrapJson(wrapped: ByteArray, salt: ByteArray, kdf: String) =
        JSONObject()
            .put("wrapped", b64(wrapped))
            .put("salt", b64(salt))
            .put("kdf_params", kdf)

    private fun passwordWrap(password: String, masterKey: ByteArray): JSONObject {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt).encoded
        return wrapJson(
            aesGcmEncrypt(key, masterKey), salt,
            """{"kdf":"PBKDF2WithHmacSHA256","iterations":210000,"key_bits":256}"""
        )
    }

    private fun vaultProof(masterKey: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(masterKey, "HmacSHA256"))
        return mac.doFinal("gallery-vault-proof-v1".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    private fun verifierHash(masterKey: ByteArray): String {
        val proof = vaultProof(masterKey)
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(proof)
            .joinToString("") { "%02x".format(it) }
    }

    /**
     * בונה כספת מהזהות השמורה בטלפון: masterKey ומפתח שחזור
     * אקראיים (או הקיימים מהניסיון הקודם, מוצפנים בסיסמה מקומית),
     * ועטיפות לשרת. הסיסמה ומפתח השחזור עצמם לא נשלחים.
     */
    fun buildVault(ctx: Context, password: String): VaultMaterial {
        val p = prefs(ctx)
        val salt = b64d(p.getString("account_salt", null))
            ?: throw WrongPasswordException()
        val iv = b64d(p.getString("account_iv", null))
            ?: throw WrongPasswordException()
        val enc = b64d(p.getString("account_private_enc", null))
            ?: throw WrongPasswordException()
        val privateKey = decryptPrivate(password, salt, iv, enc)

        val storedMaster = b64d(p.getString("vault_master_enc", null))
        val storedRecovery = b64d(p.getString("vault_recovery_enc", null))
        // אחרי כניסה לחשבון קיים נשמר רק ה-masterKey, בלי מפתח
        // השחזור. אסור להמציא כאן masterKey חדש: הוא ידרוס את
        // המקומי, לא יתאים לעטיפות ולאלבומים בשרת, וינעל הכול.
        if ((storedMaster == null) != (storedRecovery == null)) {
            throw VaultAlreadyExistsException()
        }
        val masterKey: ByteArray
        val recoveryKey: ByteArray
        if (storedMaster != null && storedRecovery != null) {
            val key = deriveKey(password, salt).encoded
            masterKey = aesGcmDecrypt(key, storedMaster)
            recoveryKey = aesGcmDecrypt(key, storedRecovery)
        } else {
            val random = SecureRandom()
            masterKey = ByteArray(32).also { random.nextBytes(it) }
            recoveryKey = ByteArray(32).also { random.nextBytes(it) }
            val key = deriveKey(password, salt).encoded
            p.edit()
                .putString("vault_master_enc", b64(aesGcmEncrypt(key, masterKey)))
                .putString("vault_recovery_enc", b64(aesGcmEncrypt(key, recoveryKey)))
                .apply()
        }

        val recoverySalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val json = JSONObject()
            .put("password_wrap", passwordWrap(password, masterKey))
            .put(
                "recovery_wrap", wrapJson(
                    aesGcmEncrypt(recoveryKey, masterKey), recoverySalt,
                    """{"kdf":"recovery-key-aes256gcm"}"""
                )
            )
            .put("identity_wrapped", b64(aesGcmEncrypt(masterKey, privateKey)))
            .put("verifier_hash", verifierHash(masterKey))
        privateKey.fill(0)
        return VaultMaterial(json, masterKey, encodeRecoveryKey(recoveryKey))
    }

    /** masterKey מהאחסון המקומי, אחרי פתיחה בסיסמה. לביומטרי. */
    fun masterKeyWithPassword(ctx: Context, password: String): ByteArray? {
        val p = prefs(ctx)
        val salt = b64d(p.getString("account_salt", null)) ?: return null
        val stored = b64d(p.getString("vault_master_enc", null)) ?: return null
        return runCatching {
            aesGcmDecrypt(deriveKey(password, salt).encoded, stored)
        }.getOrNull()
    }

    fun hasVault(ctx: Context): Boolean =
        prefs(ctx).getString("vault_master_enc", null) != null

    /**
     * מפתח השחזור להצגה בהגדרות, אחרי אימות סיסמה. קיים רק
     * בטלפון שבו החשבון נוצר; אחרי כניסה במכשיר חדש הוא לא
     * נשמר כאן, והנייר הוא העותק היחיד.
     */
    fun recoveryKeyWithPassword(ctx: Context, password: String): String? {
        val p = prefs(ctx)
        val salt = b64d(p.getString("account_salt", null)) ?: return null
        val stored = b64d(p.getString("vault_recovery_enc", null))
            ?: return null
        return runCatching {
            encodeRecoveryKey(
                aesGcmDecrypt(deriveKey(password, salt).encoded, stored)
            )
        }.getOrNull()
    }

    /**
     * שינוי סיסמת החשבון: אותה סיסמה אחת שפותחת את כל הגלריה.
     * השרת מקבל רק עטיפה חדשה עם הוכחה; האחסון המקומי מתעדכן
     * רק אחרי שהשרת אישר, כדי שלא ייווצר מצב ביניים.
     */
    suspend fun changePassword(
        ctx: Context, currentPassword: String, newPassword: String
    ): VaultResult {
        val info = info(ctx)
            ?: return VaultResult(error = "עוד אין חשבון גלריה בטלפון.")
        if (newPassword.length < 4) {
            return VaultResult(error = "סיסמה חדשה של לפחות 4 תווים.")
        }
        val master = withContext(Dispatchers.Default) {
            masterKeyWithPassword(ctx, currentPassword)
        } ?: return VaultResult(error = "הסיסמה לא נכונה.")
        val p = prefs(ctx)
        val salt = b64d(p.getString("account_salt", null))
        val iv = b64d(p.getString("account_iv", null))
        val enc = b64d(p.getString("account_private_enc", null))
        if (salt == null || iv == null || enc == null) {
            return VaultResult(error = "הסיסמה לא נכונה.")
        }
        val privateKey = try {
            withContext(Dispatchers.Default) {
                decryptPrivate(currentPassword, salt, iv, enc)
            }
        } catch (_: Exception) {
            return VaultResult(error = "הסיסמה לא נכונה.")
        }
        val recoveryKey = b64d(p.getString("vault_recovery_enc", null))
            ?.let { stored ->
                runCatching {
                    aesGcmDecrypt(
                        deriveKey(currentPassword, salt).encoded, stored
                    )
                }.getOrNull()
            }
        val body = JSONObject()
            .put("user_id", info.userId)
            .put("proof", vaultProof(master))
            .put("password_wrap", passwordWrap(newPassword, master))
        val (status, _) = try {
            postJson(info.server, "/vault/password", body)
        } catch (_: Exception) {
            privateKey.fill(0); master.fill(0)
            return VaultResult(error = connectionFailureMessage(info.server))
        }
        if (status != 200) {
            privateKey.fill(0); master.fill(0)
            return VaultResult(
                error = "שמירת הסיסמה החדשה בשרת נכשלה (HTTP $status). " +
                    "הסיסמה הישנה עדיין בתוקף."
            )
        }
        withContext(Dispatchers.Default) {
            val random = SecureRandom()
            val newSalt = ByteArray(16).also { random.nextBytes(it) }
            val (newIv, newEnc) =
                encryptPrivate(newPassword, newSalt, privateKey)
            val key = deriveKey(newPassword, newSalt).encoded
            val edit = p.edit()
                .putString("account_salt", b64(newSalt))
                .putString("account_iv", b64(newIv))
                .putString("account_private_enc", b64(newEnc))
                .putString(
                    "vault_master_enc", b64(aesGcmEncrypt(key, master))
                )
            if (recoveryKey != null) {
                edit.putString(
                    "vault_recovery_enc",
                    b64(aesGcmEncrypt(key, recoveryKey))
                )
            }
            edit.apply()
        }
        // שינוי סיסמה ביטל בשרת את כל הסשנים הישנים: פותחים חדש
        // עם אותה הוכחת כספת, כדי שהגלריה והעלאת הרקע ימשיכו.
        establishSession(ctx, master)
        privateKey.fill(0); master.fill(0); recoveryKey?.fill(0)
        return VaultResult()
    }

    /** תוצאת השלמת/עדכון כספת: מפתח שחזור להצגה, או שגיאה בעברית. */
    data class VaultResult(
        val recoveryKey: String? = null,
        val error: String? = null
    )

    /**
     * מעדכן עטיפות של כספת קיימת מהטלפון המחובר לחשבון.
     * הזהות בשרת היא סשן חשבון הגלריה (הוכחת כספת -> טוקן),
     * והחלפת כספת קיימת דורשת גם הוכחת כספת בבקשה עצמה
     * (HMAC של ה-masterKey, בלי לשלוח אותו או את הסיסמה).
     */
    suspend fun completeVault(ctx: Context, password: String): VaultResult {
        val info = info(ctx)
            ?: return VaultResult(error = "עוד אין חשבון גלריה בטלפון.")
        if (password.isEmpty()) {
            return VaultResult(error = "צריך סיסמה.")
        }
        val vault = try {
            withContext(Dispatchers.Default) { buildVault(ctx, password) }
        } catch (_: VaultAlreadyExistsException) {
            // אחרי כניסה לחשבון קיים העטיפות כבר בשרת ומפתח
            // השחזור לא נשמר בטלפון הזה: הסנכרון האוטומטי הוא
            // no-op, כל עוד הסיסמה נכונה.
            return if (masterKeyWithPassword(ctx, password) != null) {
                VaultResult()
            } else {
                VaultResult(error = "הסיסמה לא נכונה.")
            }
        } catch (_: Exception) {
            return VaultResult(error = "הסיסמה לא נכונה.")
        }
        establishSession(ctx, vault.masterKey)
        val body = JSONObject()
            .put("vault", vault.json)
            .put("proof", vaultProof(vault.masterKey))
        val (status, _) = try {
            requestJson(
                info.server, "POST", "/vault/complete", body,
                authToken = sessionToken(ctx)
            )
        } catch (_: Exception) {
            return VaultResult(error = connectionFailureMessage(info.server))
        }
        return when (status) {
            200 -> VaultResult(recoveryKey = vault.recoveryKeyText)
            403 -> VaultResult(
                error = "השרת דחה את העדכון: החשבון בטלפון לא " +
                    "תואם לשרת. נסה לצאת ולהיכנס עם שם וסיסמה."
            )
            else -> VaultResult(
                error = "השרת החזיר שגיאה (HTTP $status). נסה שוב בעוד רגע."
            )
        }
    }

    /**
     * כניסה לחשבון קיים במכשיר חדש. המשתמש מזוהה לפי שם מוקלד
     * (השליפה וההתאמה נעשות מול ה-directory ב-Onboarding),
     * השרת מחזיר עטיפות; הסיסמה או מפתח השחזור פותחים את ה-masterKey
     * כאן בטלפון ולא נשלחים. בשחזור חובה סיסמה חדשה, והעטיפה
     * בשרת מוחלפת עם הוכחת כספת (HMAC, בלי לשלוח masterKey).
     */
    suspend fun login(
        ctx: Context,
        userId: String,
        password: String,
        recoveryKeyText: String?,
        newPassword: String?,
        serverAddr: String
    ): Result {
        val ident = userId.trim()
        if (ident.isEmpty()) {
            return Result.FieldErrors(mapOf("user_id" to "צריך לזהות משתמש"))
        }
        val server = normalizeServer(serverAddr)
            ?: return Result.FieldErrors(mapOf("server" to "כתובת שרת לא תקינה"))
        val useRecovery = !recoveryKeyText.isNullOrBlank()
        if (useRecovery && (newPassword == null || newPassword.length < 4)) {
            return Result.FieldErrors(
                mapOf("new_password" to "סיסמה חדשה של לפחות 4 תווים")
            )
        }
        if (!useRecovery && password.isEmpty()) {
            return Result.FieldErrors(mapOf("password" to "צריך סיסמה"))
        }

        val (status, text) = try {
            postJson(server, "/login", JSONObject().put("user_id", ident))
        } catch (_: Exception) {
            return Result.Failure(connectionFailureMessage(server))
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
        when (status) {
            404 -> return Result.Failure(
                "לא נמצא משתמש בשם הזה בשרת."
            )
            409 -> return Result.Failure(
                "החשבון הזה עדיין לא הוגדר עם סיסמה ומפתח שחזור. " +
                    "פתח אותו מהטלפון המקורי (הגדרות ← חשבון גלריה) " +
                    "ואז התחבר כאן."
            )
            200 -> Unit
            else -> return Result.Failure("השרת החזיר שגיאה (HTTP $status).")
        }
        val user = json?.optJSONObject("user")
        val vault = json?.optJSONObject("vault")
        if (user == null || vault == null) {
            return Result.Failure("השרת ענה בלי פרטי חשבון. נסה שוב.")
        }

        // פתיחת הכספת מקומית.
        val opened = try {
            withContext(Dispatchers.Default) {
                val masterKey = if (useRecovery) {
                    val recoveryKey = decodeRecoveryKey(recoveryKeyText!!)
                        ?: throw IllegalArgumentException("recovery format")
                    val wrap = vault.getJSONObject("recovery_wrap")
                    aesGcmDecrypt(recoveryKey, b64d(wrap.getString("wrapped"))!!)
                } else {
                    val wrap = vault.getJSONObject("password_wrap")
                    val salt = b64d(wrap.getString("salt"))!!
                    val iterations = runCatching {
                        JSONObject(wrap.optString("kdf_params"))
                            .optInt("iterations", 210_000)
                    }.getOrDefault(210_000)
                    val spec = PBEKeySpec(
                        password.toCharArray(), salt, iterations, 256
                    )
                    val key = SecretKeyFactory
                        .getInstance("PBKDF2WithHmacSHA256")
                        .generateSecret(spec).encoded
                    aesGcmDecrypt(key, b64d(wrap.getString("wrapped"))!!)
                }
                val privateKey = aesGcmDecrypt(
                    masterKey, b64d(vault.getString("identity_wrapped"))!!
                )
                masterKey to privateKey
            }
        } catch (_: Exception) {
            return Result.FieldErrors(
                if (useRecovery) mapOf(
                    "recovery_key" to "מפתח השחזור לא נכון. בדוק שהעתקת נכון."
                ) else mapOf("password" to "הסיסמה לא נכונה.")
            )
        }
        val (masterKey, privateKey) = opened
        val effectivePassword = if (useRecovery) newPassword!! else password

        if (useRecovery) {
            // החלפת עטיפת הסיסמה בשרת עם הוכחת כספת בלבד.
            val body = JSONObject()
                .put("user_id", ident)
                .put("proof", vaultProof(masterKey))
                .put("password_wrap", passwordWrap(effectivePassword, masterKey))
            val (code, _) = try {
                postJson(server, "/vault/password", body)
            } catch (_: Exception) {
                0 to ""
            }
            if (code != 200) {
                return Result.Failure(
                    if (code == 0) {
                        "השחזור הצליח, אבל שמירת הסיסמה החדשה בשרת נכשלה. " +
                            connectionFailureMessage(server)
                    } else {
                        "השחזור הצליח, אבל שמירת הסיסמה החדשה בשרת נכשלה. נסה שוב."
                    }
                )
            }
        }

        // שמירת זהות מקומית כמו בהרשמה: פרטי ו-masterKey מוצפנים
        // בסיסמה, ציבורי ופרטי חשבון מהשרת.
        val random = SecureRandom()
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val (iv, enc) = encryptPrivate(effectivePassword, salt, privateKey)
        val key = deriveKey(effectivePassword, salt).encoded
        val first = user.optString("first_name")
        val last = user.optString("last_name")
        val fingerprint = user.optString("fingerprint")
        prefs(ctx).edit()
            .putString("account_id", user.optString("id"))
            .putString("account_first", first)
            .putString("account_last", last)
            .remove("account_email")
            .remove("account_phone")
            .putString("account_fingerprint", fingerprint)
            .putString("account_server", server)
            .putString("account_public_key", user.optString("public_key"))
            .putString("account_private_enc", b64(enc))
            .putString("account_salt", b64(salt))
            .putString("account_iv", b64(iv))
            .putString("vault_master_enc", b64(aesGcmEncrypt(key, masterKey)))
            .remove("vault_recovery_enc")
            .apply()
        // סשן חשבון מיד, כדי שהטעינה הראשונה והעלאת הרקע יעבדו
        // בלי תלות בחשבון ה-Tailscale של החיבור.
        establishSession(ctx, masterKey)
        privateKey.fill(0)
        return Result.Success(
            Info(user.optString("id"), first, last, fingerprint, server),
            created = false,
            recoveryKey = null
        )
    }

    // מפתח שחזור על נייר: 32 בייט ב-Crockford base32, קבוצות של 4.
    private const val RECOVERY_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    fun encodeRecoveryKey(key: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (byte in key) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                sb.append(RECOVERY_ALPHABET[(buffer shr bits) and 31])
            }
        }
        if (bits > 0) {
            sb.append(RECOVERY_ALPHABET[(buffer shl (5 - bits)) and 31])
        }
        return sb.toString().chunked(4).joinToString("-")
    }

    fun decodeRecoveryKey(text: String): ByteArray? {
        val clean = text.uppercase()
            .replace("-", "").replace(" ", "")
            .replace('O', '0').replace('I', '1').replace('L', '1')
        if (clean.length != 52) return null
        val out = ByteArray(32)
        var buffer = 0
        var bits = 0
        var pos = 0
        for (ch in clean) {
            val value = RECOVERY_ALPHABET.indexOf(ch)
            if (value < 0) return null
            buffer = (buffer shl 5) or value
            bits += 5
            if (bits >= 8) {
                bits -= 8
                if (pos >= 32) return null
                out[pos++] = ((buffer shr bits) and 0xff).toByte()
            }
        }
        return if (pos == 32) out else null
    }

    private class WrongPasswordException : Exception()

    /** כספת קיימת בלי מפתח שחזור מקומי (אחרי כניסה): לא בונים חדשה. */
    class VaultAlreadyExistsException : Exception()

    /**
     * מחזיר מפתח ציבורי base64. אם כבר יש זהות שמורה, מוודא
     * שהסיסמה פותחת אותה; אחרת יוצר זוג X25519 חדש ומצפין את
     * הפרטי בסיסמה (PBKDF2 + AES-GCM) לפני כל שליחה לשרת.
     */
    private fun ensureIdentity(ctx: Context, password: String): String {
        val p = prefs(ctx)
        val existingPub = p.getString("account_public_key", null)
        if (existingPub != null) {
            val salt = b64d(p.getString("account_salt", null))
            val iv = b64d(p.getString("account_iv", null))
            val enc = b64d(p.getString("account_private_enc", null))
            if (salt == null || iv == null || enc == null) {
                throw WrongPasswordException()
            }
            try {
                decryptPrivate(password, salt, iv, enc)
            } catch (_: Exception) {
                throw WrongPasswordException()
            }
            return existingPub
        }

        val random = SecureRandom()
        val privateKey = ByteArray(32).also { random.nextBytes(it) }
        val publicKey = X25519.publicKey(privateKey)
        val salt = ByteArray(16).also { random.nextBytes(it) }
        val (iv, enc) = encryptPrivate(password, salt, privateKey)
        privateKey.fill(0)
        val pubB64 = Base64.encodeToString(publicKey, Base64.NO_WRAP)
        p.edit()
            .putString("account_public_key", pubB64)
            .putString("account_private_enc", Base64.encodeToString(enc, Base64.NO_WRAP))
            .putString("account_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("account_iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()
        return pubB64
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, 210_000, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES")
    }

    private fun encryptPrivate(
        password: String, salt: ByteArray, privateKey: ByteArray
    ): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt))
        return cipher.iv to cipher.doFinal(privateKey)
    }

    private fun decryptPrivate(
        password: String, salt: ByteArray, iv: ByteArray, enc: ByteArray
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE, deriveKey(password, salt),
            GCMParameterSpec(128, iv)
        )
        return cipher.doFinal(enc)
    }

    private fun b64d(s: String?): ByteArray? =
        // "null" is org.json's optString rendering of a JSON null,
        // not base64 data.
        if (s.isNullOrBlank() || s == "null") null
        else runCatching { Base64.decode(s, Base64.NO_WRAP) }.getOrNull()

    private fun fingerprintOf(publicKeyB64: String): String {
        val raw = b64d(publicKeyB64) ?: return ""
        return MessageDigest.getInstance("SHA-256").digest(raw)
            .joinToString("") { "%02x".format(it) }.take(16)
    }
}

/**
 * X25519 (RFC 7748) במימוש נקי, כי KeyPairGenerator של אנדרואיד
 * לא זמין בכל הגרסאות שהאפליקציה תומכת בהן (minSdk 26).
 * כאן צריך רק גזירת מפתח ציבורי ממפתח פרטי אקראי.
 */
internal object X25519 {
    private val P: BigInteger =
        BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)

    fun publicKey(privateKey: ByteArray): ByteArray {
        val k = privateKey.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
        val scalar = decodeLittleEndian(k)
        val result = ladder(scalar, BigInteger.valueOf(9))
        return encodeLittleEndian(result)
    }

    /**
     * X25519 shared secret with a peer public key (album sharing).
     * Same ladder as publicKey, with the peer's u coordinate.
     * An all-zero result (small-order peer key) is rejected.
     */
    fun sharedSecret(privateKey: ByteArray, peerPublic: ByteArray): ByteArray {
        require(peerPublic.size == 32) { "bad public key" }
        val k = privateKey.copyOf()
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
        val u = peerPublic.copyOf()
        u[31] = (u[31].toInt() and 127).toByte()
        val result = ladder(decodeLittleEndian(k), decodeLittleEndian(u))
        val out = encodeLittleEndian(result)
        require(out.any { it != 0.toByte() }) { "bad peer key" }
        return out
    }

    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        var n = BigInteger.ZERO
        for (i in bytes.indices.reversed()) {
            n = n.shiftLeft(8).or(BigInteger.valueOf(bytes[i].toLong() and 0xff))
        }
        return n
    }

    private fun encodeLittleEndian(n: BigInteger): ByteArray {
        val out = ByteArray(32)
        var v = n
        for (i in 0 until 32) {
            out[i] = v.and(BigInteger.valueOf(0xff)).toByte()
            v = v.shiftRight(8)
        }
        return out
    }

    private fun ladder(scalar: BigInteger, u: BigInteger): BigInteger {
        var x1 = u
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swap = 0
        for (t in 254 downTo 0) {
            val bit = if (scalar.testBit(t)) 1 else 0
            swap = swap xor bit
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = bit

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            x3 = da.add(cb).mod(P).let { it.multiply(it).mod(P) }
            z3 = x1.multiply(
                da.subtract(cb).mod(P).let { it.multiply(it).mod(P) }
            ).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }
        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }
        return x2.multiply(z2.modPow(P.subtract(BigInteger.TWO), P)).mod(P)
    }
}
