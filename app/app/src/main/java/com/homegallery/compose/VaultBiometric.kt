package com.rearmostp.homegallery.compose

import android.app.Activity
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * פתיחת כספת ביום-יום בביומטרי, דרך Android Keystore.
 *
 * מסלול סופי: סיסמה פותחת בהקמה ובמכשיר חדש, מפתח שחזור על נייר
 * משחזר, וביומטרי פותח ביום-יום. ה-masterKey נשמר כאן מוצפן
 * במפתח Keystore שדורש אימות ביומטרי לכל שימוש; בלי טביעת אצבע
 * או פנים אי אפשר לפענח אותו, והוא לא עוזב את הטלפון.
 */
object VaultBiometric {
    private const val KEY_ALIAS = "gallery-vault-master"
    private const val PREFS = "gallery"

    fun available(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val manager = ctx.getSystemService(BiometricManager::class.java)
            ?: return false
        return manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun enrolled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("vault_biometric_enc", null) != null

    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }
        if (!create) return null
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun prompt(
        activity: Activity, title: String, cipher: Cipher,
        onSuccess: (Cipher) -> Unit, onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("ביומטרי לא נתמך בגרסת האנדרואיד הזאת")
            return
        }
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle("פתיחת הגלריה")
            .setNegativeButton("בטל", activity.mainExecutor) { _, _ ->
                onError("בוטל")
            }
            .build()
        prompt.authenticate(
            BiometricPrompt.CryptoObject(cipher),
            CancellationSignal(),
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(
                    result: BiometricPrompt.AuthenticationResult
                ) {
                    val authed = result.cryptoObject?.cipher
                    if (authed != null) onSuccess(authed)
                    else onError("האימות הצליח בלי מפתח")
                }

                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    onError(msg.toString())
                }
            }
        )
    }

    /** רישום: מצפין את ה-masterKey במפתח Keystore ביומטרי. */
    fun enroll(
        activity: Activity, masterKey: ByteArray,
        onDone: (Boolean, String?) -> Unit
    ) {
        if (!available(activity)) {
            onDone(false, "אין ביומטרי מוגדר במכשיר")
            return
        }
        val cipher = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key(create = true))
            }
        } catch (e: Exception) {
            onDone(false, e.message)
            return
        }
        prompt(activity, "הפעל פתיחה ביומטרית", cipher,
            onSuccess = { authed ->
                val blob = authed.iv + authed.doFinal(masterKey)
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(
                        "vault_biometric_enc",
                        Base64.encodeToString(blob, Base64.NO_WRAP)
                    )
                    .apply()
                onDone(true, null)
            },
            onError = { onDone(false, it) })
    }

    /** פתיחה יומית: מחזיר masterKey אחרי אימות ביומטרי. */
    fun unlock(
        activity: Activity,
        onDone: (ByteArray?, String?) -> Unit
    ) {
        val stored = activity
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("vault_biometric_enc", null)
        if (stored == null) {
            onDone(null, "פתיחה ביומטרית עוד לא הופעלה")
            return
        }
        val blob = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    Cipher.DECRYPT_MODE, key(create = false),
                    GCMParameterSpec(128, blob.copyOfRange(0, 12))
                )
            }
        } catch (e: Exception) {
            onDone(null, "המפתח הביומטרי לא זמין, פתח בסיסמה")
            return
        }
        prompt(activity, "פתח את הגלריה", cipher,
            onSuccess = { authed ->
                runCatching {
                    authed.doFinal(blob.copyOfRange(12, blob.size))
                }.fold(
                    onSuccess = { onDone(it, null) },
                    onFailure = { onDone(null, "הפתיחה נכשלה, פתח בסיסמה") }
                )
            },
            onError = { onDone(null, it) })
    }
}
