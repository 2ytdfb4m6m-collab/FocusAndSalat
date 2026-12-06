package com.example.focusandsalat

import android.Manifest
import android.app.AppOpsManager
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BG = Color(0xFF090D16)
private val CARD = Color(0xFF131B2E)
private val CHIP = Color(0xFF1E293B)
private val GREEN = Color(0xFF10B981)
private val AMBER = Color(0xFFFBBF24)
private val MUTED = Color(0xFF94A3B8)

/** Tableau de bord Compose (thème sombre). */
class MainActivity : ComponentActivity() {
    private val refresh = mutableIntStateOf(0)
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { MaterialTheme(colorScheme = darkColorScheme()) { Dashboard(refresh.intValue) } }
    }

    override fun onResume() {
        super.onResume()
        refresh.intValue++
        FocusManager.scheduleAll(this)
        if (FocusManager.isStudy(this)) FocusManager.startStudy(this)
    }
}

data class AppInfo(val label: String, val pkg: String, val icon: ImageBitmap)
data class Perm(val label: String, val ok: Boolean, val intent: Intent)

private fun loadApps(c: Context): List<AppInfo> {
    val pm = c.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.loadIcon(pm).toBitmap(72, 72).asImageBitmap()) }
        .filter { it.pkg != c.packageName }
        .distinctBy { it.pkg }
}

private fun permissions(c: Context): List<Perm> {
    val dpm = c.getSystemService(DevicePolicyManager::class.java)
    val admin = ComponentName(c, MyDeviceAdminReceiver::class.java)
    val ops = c.getSystemService(AppOpsManager::class.java)
    @Suppress("DEPRECATION")
    val mode = if (Build.VERSION.SDK_INT >= 29)
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
    else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
    val pkg = Uri.parse("package:" + c.packageName)
    return listOf(
        Perm("1. Verrouillage Écran (Device Admin)", dpm.isAdminActive(admin),
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Nécessaire pour verrouiller l'écran.")),
        Perm("2. Détection des Apps (Usage Access)", mode == AppOpsManager.MODE_ALLOWED,
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)),
        Perm("3. Écran de Blocage (Superposition)", Settings.canDrawOverlays(c),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)),
        Perm("4. Ne pas tuer en arrière-plan (Batterie)",
            c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName),
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
    )
}

private fun pickTime(c: Context, cur: String, onPick: (String) -> Unit) {
    val m = FocusManager.minutes(cur)
    TimePickerDialog(c, { _, h, mi -> onPick("%02d:%02d".format(h, mi)) }, m / 60, m % 60, true).show()
}

@Composable
private fun Box2(content: @Composable ColumnScope.() -> Unit) =
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CARD).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content
    )

@Composable
fun Dashboard(refresh: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var quota by remember { mutableIntStateOf(FocusManager.quota(ctx)) }
    var study by remember { mutableStateOf(FocusManager.isStudy(ctx)) }
    var start by remember { mutableStateOf(FocusManager.start(ctx)) }
    var end by remember { mutableStateOf(FocusManager.end(ctx)) }
    var city by remember { mutableStateOf(FocusManager.city(ctx)) }
    var prayers by remember { mutableStateOf(FocusManager.prayers(ctx)) }
    var blocked by remember { mutableStateOf(FocusManager.blocked(ctx)) }
    var query by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf(emptyList<AppInfo>()) }
    val missing = remember(refresh) { permissions(ctx).filter { !it.ok } }

    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { loadApps(ctx) } }
    LaunchedEffect(Unit) {
        while (true) { quota = FocusManager.quota(ctx); study = FocusManager.isStudy(ctx); delay(1000) }
    }

    fun sync(forCity: String) {
        scope.launch {
            syncing = true
            val r = withContext(Dispatchers.IO) { PrayerApi.fetch(forCity) }
            syncing = false
            if (r != null) {
                FocusManager.setPrayerTimes(ctx, r)
                prayers = FocusManager.prayers(ctx)
                FocusManager.scheduleAll(ctx)
                Toast.makeText(ctx, "Horaires $forCity mis à jour ✓", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(ctx, "Pas de connexion : horaires inchangés", Toast.LENGTH_SHORT).show()
        }
    }

    val shown = apps.filter { it.label.contains(query, ignoreCase = true) }
        .sortedWith(compareByDescending<AppInfo> { it.pkg in blocked }.thenBy { it.label.lowercase() })

    LazyColumn(
        Modifier.fillMaxSize().background(BG),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Assalamu Alaykum", color = MUTED, fontSize = 13.sp)
                    Text("Focus & Salat Pro", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                }
                Row(
                    Modifier.clip(RoundedCornerShape(20.dp))
                        .background(if (study) Color(0x3310B981) else CHIP).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(if (study) GREEN else Color(0xFF64748B)))
                    Spacer(Modifier.width(6.dp))
                    Text(if (study) "Étude Active" else "En veille", color = if (study) Color(0xFF34D399) else MUTED, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF065F46), CARD))).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Réserve Mensuelle (2h / mois) ⏳", color = Color(0xFFA7F3D0), fontSize = 13.sp)
                Text("${quota / 3600}h %02dmin restantes".format(quota % 3600 / 60), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
                LinearProgressIndicator(
                    progress = { quota / FocusManager.QUOTA_TOTAL.toFloat() },
                    Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = GREEN, trackColor = Color(0x26FFFFFF)
                )
                Text("0min restante = Verrouillage immédiat de l’écran et des apps bloquées.", color = Color(0xFFCBD5E1), fontSize = 12.sp)
            }
        }
        if (missing.isNotEmpty()) item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF1E1B2E)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Configuration Anti-Kill (Obligatoire)", color = AMBER, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                missing.forEach { p ->
                    OutlinedButton(onClick = { ctx.startActivity(p.intent) }, Modifier.fillMaxWidth().height(40.dp)) {
                        Text(p.label, color = GREEN, fontSize = 13.sp)
                    }
                }
            }
        }
        item {
            Box2 {
                Text("📖 Horaire d’Étude", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("Début" to start, "Fin" to end).forEach { (label, value) ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(CHIP).clickable {
                                pickTime(ctx, value) {
                                    if (label == "Début") start = it else end = it
                                    FocusManager.setStudyTimes(ctx, start, end)
                                }
                            }.padding(12.dp)
                        ) {
                            Text(label, color = MUTED, fontSize = 12.sp)
                            Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Button(
                    onClick = {
                        if (study) FocusManager.stopStudy(ctx) else FocusManager.startStudy(ctx)
                        study = !study
                    },
                    Modifier.fillMaxWidth().height(42.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = if (study) Color(0xFFEF4444) else GREEN, contentColor = Color.White)
                ) { Text(if (study) "Arrêter la session" else "Lancer le blocage maintenant", fontWeight = FontWeight.Bold) }
            }
        }
        item {
            Box2 {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("🕌 Salat ($city)", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { sync(city) }, enabled = !syncing) {
                        Text(if (syncing) "Sync..." else "↻ Auto-Sync", color = Color(0xFFF59E0B))
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusManager.CITIES.forEach { c ->
                        val shape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier.clip(shape)
                                .background(if (c == city) Color(0xFF4A4458) else Color.Transparent)
                                .border(1.dp, if (c == city) Color.Transparent else Color(0xFF938F99), shape)
                                .clickable { city = c; FocusManager.setCity(ctx, c); sync(c) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) { Text(c, color = if (c == city) Color(0xFFE8DEF8) else Color(0xFFCAC4D0), fontSize = 12.sp) }
                    }
                }
                prayers.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CHIP).padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(p.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                p.time, color = AMBER, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable {
                                    pickTime(ctx, p.time) { FocusManager.setPrayerTime(ctx, p.name, it); prayers = FocusManager.prayers(ctx) }
                                }.padding(8.dp)
                            )
                            Switch(
                                checked = p.on,
                                onCheckedChange = { FocusManager.setPrayerOn(ctx, p.name, it); prayers = FocusManager.prayers(ctx) },
                                colors = SwitchDefaults.colors(checkedTrackColor = GREEN, checkedThumbColor = Color(0xFF042F2E))
                            )
                        }
                    }
                }
            }
        }
        item {
            Column {
                Text("Applications installées à bloquer (${blocked.size})", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    placeholder = { Text("Rechercher une application...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White)
                )
            }
        }
        items(shown, key = { it.pkg }) { a ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CARD)
                    .clickable {
                        blocked = if (a.pkg in blocked) blocked - a.pkg else blocked + a.pkg
                        FocusManager.setBlocked(ctx, blocked)
                    }.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(a.icon, a.label, Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(a.label, color = Color.White, maxLines = 1)
                    Text(a.pkg, color = Color(0xFF64748B), fontSize = 11.sp, maxLines = 1)
                }
                Checkbox(
                    checked = a.pkg in blocked, onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = GREEN, checkmarkColor = BG)
                )
            }
        }
    }
}
