package dev.waremake.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import dev.waremake.app.R
import dev.waremake.app.data.AppDb
import dev.waremake.app.data.KvEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "Customize": app name, launcher icon, accent color, chat background, text size, bubble roundness, nav tabs.
 *
 * Launcher icon: Android does not allow an app to set an arbitrary launcher icon at runtime. What works reliably:
 *  - predefined variants as <activity-alias> (exactly one enabled) → real launcher icon change, and
 *  - a user image as a *pinned shortcut* on the home screen (the launcher asks for confirmation).
 * The launcher label comes from the alias, so a custom name only shows inside the app and in notifications.
 */
object AppIcons {
    val variants = listOf("Default" to R.mipmap.ic_launcher, "Mint" to R.mipmap.ic_launcher_mint, "Ice" to R.mipmap.ic_launcher_ice,
        "Coral" to R.mipmap.ic_launcher_coral, "Sun" to R.mipmap.ic_launcher_sun, "Plain" to R.mipmap.ic_launcher_plain)
    private fun cn(ctx: Context, v: String) = ComponentName(ctx.packageName, "dev.waremake.app.Icon$v")
    fun current(ctx: Context): String = variants.map { it.first }.firstOrNull { v ->
        when (ctx.packageManager.getComponentEnabledSetting(cn(ctx, v))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> v == "Default"
            else -> false
        }
    } ?: "Default"
    fun set(ctx: Context, v: String) {
        val pm = ctx.packageManager
        // enable the new one first, then disable the others → there is always a launcher entry
        pm.setComponentEnabledSetting(cn(ctx, v), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        variants.map { it.first }.filter { it != v }.forEach {
            pm.setComponentEnabledSetting(cn(ctx, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}

private fun loadScaled(ctx: Context, uri: Uri, max: Int): Bitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    var ss = 1; while (maxOf(o.outWidth, o.outHeight) / (ss * 2) >= max) ss *= 2
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = ss }) }
}.getOrNull()

private fun centerSquare(b: Bitmap, size: Int): Bitmap {
    val s = minOf(b.width, b.height)
    return Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s), size, size, true)
}

fun pinCustomShortcut(ctx: Context, uri: Uri, label: String) {
    val sm = ctx.getSystemService(ShortcutManager::class.java)
    if (sm == null || !sm.isRequestPinShortcutSupported) { Toast.makeText(ctx, "Your launcher doesn't support pinned shortcuts", Toast.LENGTH_LONG).show(); return }
    val b = loadScaled(ctx, uri, 1024) ?: run { Toast.makeText(ctx, "Could not read the image", Toast.LENGTH_SHORT).show(); return }
    // adaptive icon: 108 dp canvas, inner 72 dp visible → put the image on a 432 px square
    val icon = Icon.createWithAdaptiveBitmap(centerSquare(b, 432))
    val intent = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val info = ShortcutInfo.Builder(ctx, "custom-icon-${System.currentTimeMillis()}").setShortLabel(label.take(24)).setIcon(icon).setIntent(intent).build()
    sm.requestPinShortcut(info, null)
}

@Composable
fun CustomizeScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = LocalAccent.current
    val appName by Prefs.appName.collectAsState()
    var nameField by remember { mutableStateOf(appName) }
    var icon by remember { mutableStateOf(AppIcons.current(ctx)) }
    val ts by Prefs.textScale.collectAsState()
    val br by Prefs.bubbleRadius.collectAsState()
    val bg by Prefs.chatBg.collectAsState()
    val dim by Prefs.chatBgDim.collectAsState()
    val hidden by Prefs.hiddenTabs.collectAsState()

    val pickShortcut = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) pinCustomShortcut(ctx, u, appName) }
    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) scope.launch {
            val path = withContext(Dispatchers.IO) {
                loadScaled(ctx, u, 1600)?.let { b ->
                    val dir = File(ctx.filesDir, "custom").apply { mkdirs(); listFiles()?.filter { it.name.startsWith("chat-bg") }?.forEach { it.delete() } }
                    File(dir, "chat-bg-${System.currentTimeMillis()}.jpg").also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) } }.path
                }
            }
            if (path == null) Toast.makeText(ctx, "Could not read the image", Toast.LENGTH_SHORT).show() else Prefs.setChatBg(path)
        }
    }

    Box(Modifier.fillMaxSize().background(C.bg).shimmerBg(accent)) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(bottom = 60.dp)) {
            item {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(Ic.back, desc = "Back", onClick = onBack)
                    Spacer(Modifier.width(14.dp))
                    Text("Customize", style = T.h1.copy(fontSize = 26.sp))
                }
            }
            // ---- name ----
            item { SectionLabel("App name") }
            item {
                SCard {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextFieldGlass(nameField, { nameField = it.take(30) }, "WA Redesign", Modifier.weight(1f)) {
                            val n = nameField.trim().ifEmpty { "WA Redesign" }
                            Prefs.setAppName(n)
                            scope.launch(Dispatchers.IO) { AppDb.get(ctx).dao().putKv(KvEntity("appName", n)) }   // read by the service for notifications
                        }
                        Spacer(Modifier.width(8.dp))
                        DialogBtn("Save", true) {
                            val n = nameField.trim().ifEmpty { "WA Redesign" }; nameField = n
                            Prefs.setAppName(n)
                            scope.launch(Dispatchers.IO) { AppDb.get(ctx).dao().putKv(KvEntity("appName", n)) }
                            Toast.makeText(ctx, "Name saved", Toast.LENGTH_SHORT).show()
                        }
                    }
                    Text("Shown in the app and in notifications. The home-screen label stays “WA Redesign” (Android only allows that through fixed icon variants).",
                        style = T.body.copy(fontSize = 12.5.sp), color = C.fg3, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                }
            }
            // ---- icon ----
            item { SectionLabel("App icon") }
            item {
                SCard {
                    Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        AppIcons.variants.forEach { (n, res) ->
                            val bmp = remember(res) { ctx.getDrawable(res)?.toBitmap(144, 144)?.asImageBitmap() }
                            Column(Modifier.clip(RoundedCornerShape(14.dp)).tap {
                                if (n != icon) { AppIcons.set(ctx, n); icon = n; Toast.makeText(ctx, "Icon changed – your launcher may take a moment", Toast.LENGTH_SHORT).show() }
                            }.padding(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(46.dp).border(2.dp, if (n == icon) accent else Color.Transparent, RoundedCornerShape(14.dp)).padding(3.dp).clip(RoundedCornerShape(11.dp))) {
                                    bmp?.let { Image(it, n, Modifier.fillMaxSize()) }
                                }
                                Text(n, style = T.meta.copy(fontSize = 10.5.sp), color = if (n == icon) C.fg else C.fg3)
                            }
                        }
                    }
                    SRow(Ic.image, "Own image as shortcut", "Pins a home-screen shortcut with your picture", onClick = {
                        pickShortcut.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Chev() }
                }
            }
            // ---- accent ----
            item { SectionLabel("Accent color") }
            item { SCard { AccentPicker() } }
            // ---- chat ----
            item { SectionLabel("Chat") }
            item {
                SCard {
                    SRow(Ic.image, "Chat background", if (bg == null) "Gradient from the profile photo" else "Own image", onClick = {
                        pickBg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        if (bg != null) Text("Remove", style = T.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = C.danger,
                            modifier = Modifier.clip(CircleShape).tap { Prefs.setChatBg(null) }.padding(horizontal = 8.dp, vertical = 4.dp))
                        else Chev()
                    }
                    if (bg != null) SliderRow("Background dimming", "${(dim * 100).toInt()} %", dim, 0f..0.9f) { Prefs.setChatBgDim(it) }
                    SliderRow("Text size", "${(ts * 100).toInt()} %", ts, 0.85f..1.3f) { Prefs.setTextScale((it * 20).toInt() / 20f) }
                    SliderRow("Bubble roundness", "${br.toInt()} dp", br, 4f..28f) { Prefs.setBubbleRadius(it.toInt().toFloat()) }
                    // preview
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Box(Modifier.clip(RoundedCornerShape(br.dp)).background(C.bubbleThem).padding(horizontal = 14.dp, vertical = 9.dp)) { Text("Hey! How does this look?", style = T.msg) }
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.align(Alignment.End).clip(RoundedCornerShape(br.dp)).background(C.bubbleMe(accent)).padding(horizontal = 14.dp, vertical = 9.dp)) { Text("Pretty great 😄", style = T.msg) }
                    }
                }
            }
            // ---- nav ----
            item { SectionLabel("Navigation tabs") }
            item {
                SCard {
                    listOf(Tab.Gruppen, Tab.Anrufe, Tab.Status).forEach { t ->
                        SRow(t.icon, t.label, null) { Toggle(t.name !in hidden) { on -> Prefs.setHiddenTabs(if (on) hidden - t.name else hidden + t.name) } }
                    }
                    Text("Chats and Me are always visible.", style = T.body.copy(fontSize = 12.5.sp), color = C.fg3, modifier = Modifier.padding(16.dp))
                }
            }
        }
    }
}

/** Presets + free color: hue and vividness sliders with live swatch. */
@Composable
private fun AccentPicker() {
    val accent by Prefs.accent.collectAsState()
    val hsv = remember(accent) { FloatArray(3).also { android.graphics.Color.colorToHSV(accent.toArgb(), it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var light by remember { mutableFloatStateOf(hsv[2]) }
    fun apply() { Prefs.setAccent(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, light)))) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        ACCENTS.forEach { (n, c) ->
            Box(Modifier.size(34.dp).border(2.dp, if (c == accent) Color.White else Color.Transparent, CircleShape).padding(4.dp).clip(CircleShape).background(c)
                .tap { Prefs.setAccent(c); val h = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), h); hue = h[0]; sat = h[1]; light = h[2] })
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(accent))
        Spacer(Modifier.width(12.dp))
        Text("#%06X".format(accent.toArgb() and 0xFFFFFF), style = T.body.copy(fontFamily = Inter, fontFeatureSettings = "tnum"), color = C.fg2)
    }
    Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp).fillMaxWidth().height(8.dp).clip(CircleShape)
        .background(Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, .6f, 1f))) })))
    SliderRow("Hue", "${hue.toInt()}°", hue, 0f..359f) { hue = it; apply() }
    SliderRow("Vividness", "${(sat * 100).toInt()} %", sat, 0f..1f) { sat = it; apply() }
    SliderRow("Brightness", "${(light * 100).toInt()} %", light, 0.4f..1f) { light = it; apply() }
    Spacer(Modifier.height(8.dp))
}
