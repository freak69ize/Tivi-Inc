package com.tiviinc.stream

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Which installed file manager opens backups and the local movie folder. Empty means the system chooser. */
object FileExplorerPref {
    private const val PREFS = "ipvio_explorer"
    const val NONE = "None / System default"
    private const val FAIL = "The preferred file explorer could not be opened."

    class App(val label: String, val pkg: String, val cls: String, val icon: Drawable)

    fun label(ctx: Context): String {
        val pkg = pkg(ctx) ?: return NONE
        return apps(ctx).firstOrNull { it.pkg == pkg }?.label ?: NONE
    }

    fun pkg(ctx: Context): String? {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val pkg = p.getString("pkg", null)?.takeIf { it.isNotBlank() } ?: return null
        val installed = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess
        return if (installed) pkg else null
    }

    fun set(ctx: Context, pkg: String, cls: String) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("pkg", pkg).putString("cls", cls).apply()
    }

    fun clear(ctx: Context) {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** The same intent, aimed at the saved file manager. Null when nothing is chosen. */
    fun pin(ctx: Context, intent: Intent): Intent? {
        val pkg = pkg(ctx) ?: return null
        return Intent(intent).setPackage(pkg)
    }

    fun apps(ctx: Context): List<App> {
        val pm = ctx.packageManager
        val seen = LinkedHashMap<String, App>()
        for (action in listOf(Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT)) {
            for (info in query(ctx, action)) {
                val act = info.activityInfo ?: continue
                if (act.packageName == ctx.packageName || act.packageName in seen) continue
                val name = info.loadLabel(pm)?.toString()?.ifBlank { null } ?: act.packageName
                val icon = runCatching { info.loadIcon(pm) }.getOrNull() ?: continue
                seen[act.packageName] = App(name, act.packageName, act.name, icon)
            }
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }

    private fun query(ctx: Context, action: String): List<ResolveInfo> {
        val openable = Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        val plain = Intent(action).addCategory(Intent.CATEGORY_DEFAULT).setType("*/*")
        return resolve(ctx, openable) + resolve(ctx, plain)
    }

    private fun resolve(ctx: Context, intent: Intent): List<ResolveInfo> = runCatching {
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            ctx.packageManager.queryIntentActivities(intent, 0)
        }
    }.getOrDefault(emptyList())

    fun failMessage(): String = FAIL
}

/** Settings row. Opens the list of file managers and shows the current choice. */
@Composable
fun FileExplorerRow(ctx: Context) {
    var label by remember { mutableStateOf(FileExplorerPref.label(ctx)) }
    var open by remember { mutableStateOf(false) }
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusField)
    Row(
        Modifier.fillMaxWidth().widthIn(max = 760.dp).clip(shape)
            .background(if (f) DS.FocusFill else Surf)
            .border(DS.Line, if (f) DS.FocusFill else DS.Hairline, shape)
            .onFocusChanged { f = it.isFocused }
            .clickable { open = true }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Preferred file explorer", color = if (f) DS.FocusInk else Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text("Used for backups and the local movies folder.", color = if (f) DS.FocusInk.copy(alpha = 0.7f) else Muted, fontSize = 15.sp)
        }
        Text(label, color = if (f) DS.FocusInk else Muted, fontSize = 15.sp, maxLines = 1, modifier = Modifier.widthIn(max = 220.dp))
    }
    if (open) {
        FileExplorerDialog(ctx, onPick = { label = FileExplorerPref.label(ctx); open = false }, onClose = { open = false })
    }
}

@Composable
private fun FileExplorerDialog(ctx: Context, onPick: () -> Unit, onClose: () -> Unit) {
    val apps = remember { FileExplorerPref.apps(ctx) }
    val current = FileExplorerPref.pkg(ctx)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(DS.RadiusPanel)
        Column(
            Modifier.width(640.dp).clip(shape).background(Surf).border(DS.Line, DS.Hairline, shape).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Preferred file explorer", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExplorerChoice(FileExplorerPref.NONE, null, current == null) {
                    FileExplorerPref.clear(ctx); onPick()
                }
                if (apps.isEmpty()) Text("No file manager found. Install one, then open this list again.", color = Muted, fontSize = 15.sp)
                apps.forEach { app ->
                    ExplorerChoice(app.label, app.icon, app.pkg == current) {
                        FileExplorerPref.set(ctx, app.pkg, app.cls); onPick()
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplorerChoice(label: String, icon: Drawable?, selected: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusField)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (f) DS.FocusFill else if (selected) DS.Overlay3 else Color.Transparent)
            .border(DS.Line, if (f) DS.FocusFill else DS.Hairline, shape)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (icon != null) {
            AndroidView(
                factory = { ImageView(it) },
                update = { it.setImageDrawable(icon) },
                modifier = Modifier.size(36.dp)
            )
        } else {
            BoxGap()
        }
        Text(label, color = if (f) DS.FocusInk else Color.White, fontSize = 18.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun BoxGap() {
    androidx.compose.foundation.layout.Spacer(Modifier.width(36.dp))
}
