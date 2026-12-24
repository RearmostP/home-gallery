package com.rearmostp.homegallery.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * רכיבי ממשק בסגנון coss ui (coss.com/ui), ממומשים בנייטיב.
 *
 * חלוקה היברידית (2026-12-24): גריד וצופה נשארים נייטיב מלא
 * (החלקה, זום צביטה, צביטה בגריד, מטמון), ותפריטים, הגדרות
 * ודיאלוגים מקבלים את שפת הרכיבים המוכנים: כרטיס כהה עם גבול
 * דק, פינות מעוגלות מתונות, צל רך, כותרות קטנות, שורות עם
 * ריווח אחיד וכפתורים מלאים. בלי WebView כאן בכוונה: סיסמאות
 * ומפתחות לא עוברים גשר JS, והתנועה נשארת נייטיב.
 * צבעי סמסונג כהה נשמרים (שחור, אפור, כחול).
 */
internal object Coss {
    val Bg = Color.Black
    val Card = Color(0xFF17171A)          // zinc-900-ish, סמסונג כהה
    val CardRaised = Color(0xFF1F1F23)
    val Muted = Color(0xFF26262B)
    val Border = Color(0x1FFFFFFF)        // גבול דק כמו ברכיבי coss
    val BorderStrong = Color(0x33FFFFFF)
    val Txt = Color(0xFFF5F5F7)
    val Dim = Color(0xFFA7A7AD)
    val Accent = Color(0xFF3E8BFF)
    val Danger = Color(0xFFFF6B6B)
    val Radius = 20.dp
    val RadiusSmall = 14.dp
}

/** כרטיס בסגנון coss: רקע כהה, גבול דק, צל רך, פינות מתונות. */
@Composable
internal fun CossCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    Column(
        modifier
            .shadow(18.dp, RoundedCornerShape(Coss.Radius),
                ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(Coss.Radius))
            .background(Coss.Card)
            .border(1.dp, Coss.Border, RoundedCornerShape(Coss.Radius)),
        content = content
    )
}

/**
 * דיאלוג בסגנון coss AlertDialog: כרטיס עם גבול וצל, כותרת,
 * תוכן, ופס פעולות תחתון מופרד בקו דק על רקע מעט שונה.
 * אותם slots כמו AlertDialog של Material, כדי שהחלפה תהיה מכנית.
 */
@Composable
internal fun CossAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CossCard(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
        ) {
            Column(Modifier.padding(horizontal = 22.dp, vertical = 20.dp)) {
                title()
                Spacer(Modifier.height(10.dp))
                text()
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Coss.Border)
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Coss.CardRaised)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

/** כפתור ראשי מלא בסגנון coss Button (גובה קבוע, פינות מתונות). */
@Composable
internal fun CossPrimaryButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        !enabled -> Coss.Muted
        pressed -> Color(0xFF2F78E6)
        else -> Coss.Accent
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(Coss.RadiusSmall))
            .background(bg)
            .border(1.dp, Coss.Border, RoundedCornerShape(Coss.RadiusSmall))
            .clickable(
                interactionSource = interaction, indication = null,
                enabled = enabled, onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            color = if (enabled) Color.White else Coss.Dim
        )
    }
}
