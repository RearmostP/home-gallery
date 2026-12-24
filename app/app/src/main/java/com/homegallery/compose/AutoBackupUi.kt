package com.rearmostp.homegallery.compose

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * הגדרות גיבוי אוטומטי (1.20.0) בחלון "גיבוי ושחזור":
 * מתג ראשי, רק WiFi, רק בטעינה, בחירת תיקיות טלפון עם יעד לכל
 * תיקייה (מצלמה לגלריה הכללית, אחרות לאלבום בשמן), סטטוס
 * ו"גבה עכשיו". החיבור לאלבומים (provision) קורה כשהגלריה פתוחה.
 */
@Composable
internal fun AutoBackupSection(
    provision: suspend () -> Boolean,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var enabled by remember { mutableStateOf(Backup.isEnabled(context)) }
    var wifiOnly by remember { mutableStateOf(Backup.isWifiOnly(context)) }
    var chargingOnly by remember {
        mutableStateOf(Backup.isChargingOnly(context))
    }
    var selected by remember {
        mutableStateOf(Backup.selectedBuckets(context))
    }
    var hasPerm by remember { mutableStateOf(Backup.hasPermission(context)) }
    var busy by remember { mutableStateOf(false) }

    // סטטוס מתרענן כל כמה שניות כשהחלון פתוח.
    LaunchedEffect(Unit) {
        while (true) {
            delay(4000)
            tick++
        }
    }
    val status = remember(tick) { Backup.status(context) }
    val buckets by produceState(emptyList<BucketInfo>(), hasPerm, tick) {
        value = if (hasPerm) withContext(Dispatchers.IO) {
            Backup.listBuckets(context)
        } else emptyList()
    }
    LaunchedEffect(buckets) {
        if (buckets.isNotEmpty() &&
            Backup.maybeAutoSelectCamera(context, buckets)) {
            selected = Backup.selectedBuckets(context)
        }
    }
    val pending by produceState<Int?>(null, selected, tick, hasPerm) {
        value = withContext(Dispatchers.IO) { Backup.pendingCount(context) }
    }

    fun enableAndProvision(runNow: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val ok = runCatching { provision() }.getOrDefault(false)
            busy = false
            tick++
            if (ok) {
                BackupScheduler.sync(context, runNow = runNow)
                if (runNow) onToast("מגבה ברקע")
            } else {
                onToast("חיבור התיקיות לאלבומים נכשל. בדוק חיבור לשרת")
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPerm = Backup.hasPermission(context)
        if (granted || hasPerm) {
            Backup.setEnabled(context, true)
            enabled = true
            enableAndProvision(runNow = true)
        } else {
            onToast("בלי הרשאת תמונות אין גיבוי אוטומטי")
        }
        tick++
    }

    SettingsGroup("גיבוי אוטומטי", topPadding = 8.dp) {
        SettingsRow(
            "גיבוי אוטומטי מהטלפון",
            "תמונות חדשות מהתיקיות שנבחרו עולות מוצפנות ברקע, " +
                "גם כשהגלריה נעולה"
        ) {
            Switch(
                checked = enabled,
                onCheckedChange = { v ->
                    if (v) {
                        if (hasPerm) {
                            Backup.setEnabled(context, true)
                            enabled = true
                            enableAndProvision(runNow = true)
                        } else {
                            permLauncher.launch(Backup.requiredPermission())
                        }
                    } else {
                        Backup.setEnabled(context, false)
                        enabled = false
                        BackupScheduler.sync(context, runNow = false)
                        // כיבוי מוחק את מפתחות הגיבוי השמורים בטלפון.
                        Backup.clearKeysAndTargets(context)
                        onToast("הגיבוי האוטומטי כובה")
                    }
                    tick++
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Color(0xFF3E8BFF))
            )
        }
        if (!hasPerm) {
            SettingsDivider()
            SettingsRow(
                "הרשאת תמונות",
                "צריך אישור לקרוא תמונות מהטלפון כדי לגבות אותן"
            ) {
                TextButton(onClick = {
                    permLauncher.launch(Backup.requiredPermission())
                }) { Text("אשר", color = Color(0xFF3E8BFF)) }
            }
        } else if (Backup.hasPartialPermission(context)) {
            SettingsDivider()
            SettingsRow(
                "גישה חלקית לתמונות",
                "רק תמונות שבחרת נגישות; לגיבוי מלא אשר גישה לכל התמונות"
            ) {
                TextButton(onClick = {
                    permLauncher.launch(Backup.requiredPermission())
                }) { Text("אשר", color = Color(0xFF3E8BFF)) }
            }
        }
        SettingsDivider()
        SettingsRow("רק ב־WiFi", "לא לגבות על חבילת הגלישה") {
            Switch(
                checked = wifiOnly,
                onCheckedChange = { v ->
                    wifiOnly = v
                    Backup.setWifiOnly(context, v)
                    if (enabled) BackupScheduler.sync(context, runNow = true)
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Color(0xFF3E8BFF))
            )
        }
        SettingsDivider()
        SettingsRow("רק בטעינה", "לגבות רק כשהטלפון מחובר למטען") {
            Switch(
                checked = chargingOnly,
                onCheckedChange = { v ->
                    chargingOnly = v
                    Backup.setChargingOnly(context, v)
                    if (enabled) BackupScheduler.sync(context, runNow = true)
                },
                colors = SwitchDefaults.colors(
                    checkedTrackColor = Color(0xFF3E8BFF))
            )
        }
        SettingsDivider()
        SettingsBlock {
            val last = if (status.lastBackupMs > 0) {
                SimpleDateFormat("dd/MM HH:mm", Locale("he"))
                    .format(Date(status.lastBackupMs))
            } else "עוד לא"
            val pendingText = when {
                !hasPerm -> "—"
                pending == null -> "ממתין לחיבור תיקיות"
                pending == 0 -> "הכול מגובה"
                else -> "$pending ממתינות"
            }
            Text(
                when {
                    busy -> "מחבר תיקיות לאלבומים…"
                    status.running -> "מגבה עכשיו…"
                    else -> "גיבוי אחרון: $last · $pendingText"
                },
                color = Color(0xFFF5F5F7), fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "עלו בגיבוי: ${status.uploadedCount}" +
                    if (status.lastError.isNotBlank())
                        " · ${status.lastError}" else "",
                color = Color(0xFFA7A7AD), fontSize = 13.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
            Spacer(Modifier.height(6.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = {
                        if (!hasPerm) {
                            permLauncher.launch(Backup.requiredPermission())
                        } else if (selected.isEmpty()) {
                            onToast("בחר קודם תיקייה לגיבוי")
                        } else {
                            // חיבור מחדש (אלבומים חדשים/מפתחות) ואז ריצה.
                            if (!enabled) {
                                Backup.setEnabled(context, true)
                                enabled = true
                            }
                            scope.launch {
                                val ok = runCatching { provision() }
                                    .getOrDefault(false)
                                tick++
                                if (ok) {
                                    BackupScheduler.runNowManual(context)
                                    onToast("מגבה ברקע")
                                } else {
                                    onToast("חיבור התיקיות לאלבומים נכשל. " +
                                        "בדוק חיבור לשרת")
                                }
                            }
                        }
                        tick++
                    },
                    enabled = !busy
                ) { Text("גבה עכשיו", color = Color(0xFF3E8BFF)) }
            }
        }
    }

    if (hasPerm) {
        SettingsGroup("תיקיות לגיבוי") {
            if (buckets.isEmpty()) {
                SettingsRow("אין תיקיות תמונות", "לא נמצאו תמונות בטלפון")
            }
            buckets.forEachIndexed { index, bucket ->
                if (index > 0) SettingsDivider()
                SettingsRow(
                    bucket.name,
                    "${bucket.path} · ${bucket.count} תמונות ← " +
                        bucket.targetLabel
                ) {
                    Switch(
                        checked = bucket.id in selected,
                        onCheckedChange = { v ->
                            selected = if (v) selected + bucket.id
                            else selected - bucket.id
                            Backup.setSelectedBuckets(context, selected)
                            if (enabled) {
                                // תיקייה חדשה צריכה חיבור לאלבום
                                // כשהגלריה פתוחה, ואז סריקה.
                                enableAndProvision(runNow = v)
                            }
                            tick++
                        },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = Color(0xFF3E8BFF))
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 17.dp, vertical = 10.dp)) {
            Text(
                "מצלמה מגובה לגלריה הכללית. כל תיקייה אחרת מגובה " +
                    "לאלבום בשמה. תמונה שכבר גובתה לא עולה שוב. " +
                    "מחיקה מהגלריה לא מוחקת מהטלפון, ולהפך.",
                color = Color(0xFFA7A7AD), fontSize = 13.sp
            )
        }
    }
}
