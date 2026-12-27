package com.rearmostp.homegallery.compose

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * קטגוריות אלבומים (1.21.0): שיוך אלבום לקטגוריה נשמר מקומית
 * בטלפון בלבד ב-SharedPreferences נפרד ("gallery_categories"),
 * ממופה לפי album id. השרת לא יודע דבר על קטגוריות: אין שינוי
 * באחסון, בהצפנה או ב-API. אלבומי ברירת מחדל (main/favorites/
 * private) לא מקבלים שיוך בכלל.
 */
data class AlbumCategory(val id: String, val name: String)

object AlbumCategoryStore {
    private const val PREFS = "gallery_categories"
    private const val KEY_CATEGORIES = "categories"
    private const val KEY_ASSIGNMENTS = "album_category"

    private fun prefs(ctx: Context) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadCategories(ctx: Context): List<AlbumCategory> = runCatching {
        val arr = JSONArray(prefs(ctx).getString(KEY_CATEGORIES, "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) null
            else AlbumCategory(id, name)
        }
    }.getOrDefault(emptyList())

    fun saveCategories(ctx: Context, list: List<AlbumCategory>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name))
        }
        prefs(ctx).edit().putString(KEY_CATEGORIES, arr.toString())
            .apply()
    }

    fun loadAssignments(ctx: Context): Map<String, String> = runCatching {
        val o = JSONObject(prefs(ctx).getString(KEY_ASSIGNMENTS, "{}"))
        val out = mutableMapOf<String, String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.optString(k)
            if (k.isNotBlank() && v.isNotBlank()) out[k] = v
        }
        out
    }.getOrDefault(emptyMap())

    fun saveAssignments(ctx: Context, map: Map<String, String>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        prefs(ctx).edit().putString(KEY_ASSIGNMENTS, o.toString())
            .apply()
    }

    fun newCategory(name: String): AlbumCategory =
        AlbumCategory(UUID.randomUUID().toString(), name.trim())
}

// אותה פלטת כהה כמו שאר הגלריה (NewGallery.kt).
private val CatTxt = Color(0xFFF5F5F7)
private val CatDim = Color(0xFFA7A7AD)
private val CatAccent = Color(0xFF3E8BFF)
private val CatDanger = Color(0xFFFF6B6B)
private val CatChipBg = Color(0xFF26262B)

/** צ'יפ קטגוריה בשורת הסינון; לחיצה ארוכה לפתיחת תפריט ניהול. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CategoryChip(
    label: String, selected: Boolean,
    onClick: () -> Unit, onLongClick: (() -> Unit)? = null
) {
    val bg by animateColorAsState(
        if (selected) CatAccent else CatChipBg,
        tween(180), label = "chipBg")
    val fg by animateColorAsState(
        if (selected) Color.White else Color(0xFFCFCFD4),
        tween(180), label = "chipFg")
    val mod = Modifier.clip(RoundedCornerShape(999.dp)).background(bg)
        .padding(horizontal = 16.dp, vertical = 8.dp)
    val clickable = if (onLongClick != null) {
        mod.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else mod.clickable(onClick = onClick)
    Box(clickable) {
        Text(label, color = fg, fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold
            else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun CategoryOptionRow(
    label: String, selected: Boolean, onClick: () -> Unit
) {
    Row(Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .background(if (selected) Color(0xFF2E2E34) else Color.Transparent)
        .clickable(onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = CatTxt, fontSize = 15.sp,
            modifier = Modifier.weight(1f), maxLines = 1)
        if (selected) {
            Icon(Icons.Outlined.Check, null, tint = CatAccent,
                modifier = Modifier.size(18.dp))
        }
    }
}

/** דיאלוג שיוך אלבום לקטגוריה: בחר/הסר שיוך + יצירה חדשה. */
@Composable
internal fun AlbumCategoryDialog(
    albumName: String,
    categories: List<AlbumCategory>,
    currentCategoryId: String?,
    onAssign: (String?) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit
) {
    CossAlertDialog(onDismissRequest = onDismiss,
        title = { Text("קטגוריה — $albumName", color = CatTxt,
            fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("כל אלבום משויך לקטגוריה אחת לכל היותר. " +
                    "השיוך נשמר בטלפון הזה בלבד.",
                    color = CatDim, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                CategoryOptionRow("ללא קטגוריה",
                    currentCategoryId == null) {
                    onAssign(null)
                }
                categories.forEach { cat ->
                    CategoryOptionRow(cat.name,
                        currentCategoryId == cat.id) {
                        onAssign(cat.id)
                    }
                }
                Spacer(Modifier.height(4.dp))
                SettingsDivider()
                Row(Modifier.fillMaxWidth()
                    .clickable(onClick = onCreateNew)
                    .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Add, null, tint = CatAccent,
                        modifier = Modifier.size(18.dp))
                    Text("צור קטגוריה חדשה", color = CatAccent,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("סגור", color = CatDim)
            }
        })
}

/** יצירה/שינוי שם קטגוריה: שדה שם אחד וכפתור אישור. */
@Composable
internal fun CategoryNameDialog(
    title: String, initial: String, confirmLabel: String,
    onConfirm: (String) -> Unit, onDismiss: () -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial) }
    CossAlertDialog(onDismissRequest = onDismiss,
        title = { Text(title, color = CatTxt,
            fontWeight = FontWeight.Bold) },
        text = { NField(name, { name = it }, "שם הקטגוריה") },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim()) }) {
                Text(confirmLabel, color = CatAccent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ביטול", color = CatDim)
            }
        })
}

/** אישור מחיקת קטגוריה: האלבומים לא נמחקים, רק השיוך. */
@Composable
internal fun DeleteCategoryDialog(
    category: AlbumCategory,
    onConfirm: () -> Unit, onDismiss: () -> Unit
) {
    CossAlertDialog(onDismissRequest = onDismiss,
        title = { Text("למחוק את \"${category.name}\"?",
            color = CatTxt, fontWeight = FontWeight.Bold) },
        text = {
            Text("הקטגוריה תיעלם מהרשימה, ואלבומים ששויכו אליה " +
                "יחזרו להיות ללא קטגוריה. האלבומים והתמונות " +
                "לא נמחקים.", color = CatDim)
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("מחק", color = CatDanger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ביטול", color = CatDim)
            }
        })
}
