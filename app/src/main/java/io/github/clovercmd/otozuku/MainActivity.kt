package io.github.clovercmd.otozuku

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.Backup
import io.github.clovercmd.otozuku.data.LogEntity
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.ProfileEntity
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.RoutineEntity
import io.github.clovercmd.otozuku.engine.AutomationEngine
import io.github.clovercmd.otozuku.service.AutomationService
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import io.github.clovercmd.otozuku.ui.AppsTab
import io.github.clovercmd.otozuku.ui.GlassCard
import io.github.clovercmd.otozuku.ui.LiquidGlassBackground
import io.github.clovercmd.otozuku.ui.Brand
import io.github.clovercmd.otozuku.ui.OtozukuTheme
import io.github.clovercmd.otozuku.ui.ProfileEditorScreen
import io.github.clovercmd.otozuku.ui.RoutineEditorScreen
import io.github.clovercmd.otozuku.ultimate.LabsTab
import io.github.clovercmd.otozuku.ultimate.PluginTab
import io.github.clovercmd.otozuku.ultimate.ToolsTab
import io.github.clovercmd.otozuku.ultimate.UltimateDashboard
import io.github.clovercmd.otozuku.ultimate.UltimatePrefs
import io.github.clovercmd.otozuku.ultimate.UltimateSettings
import io.github.clovercmd.otozuku.v2.AccessCenterTab
import io.github.clovercmd.otozuku.v2.LibraryTabV2
import io.github.clovercmd.otozuku.v2.ThemeSettingsV2
import io.github.clovercmd.otozuku.v2.V2OnboardingScreen
import io.github.clovercmd.otozuku.warnetku.WarnetKuSummaryCard
import io.github.clovercmd.otozuku.warnetku.WarnetKuTab
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        setContent {
            var themeName by remember { mutableStateOf(UltimatePrefs.theme(this)) }
            var darkTheme by remember { mutableStateOf(UltimatePrefs.darkTheme(this)) }
            OtozukuTheme(themeName, darkTheme) {
                LiquidGlassBackground {
                    OtozukuAppUi(initialTab = intent?.getStringExtra("open_tab"), onThemeChanged = {
                        themeName = UltimatePrefs.theme(this)
                        darkTheme = UltimatePrefs.darkTheme(this)
                    })
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuManager.refresh(this)
    }
}

private enum class Tab(val label: String, val labelEn: String) {
    HOME("Beranda", "Home"), WARNETKU("WarnetKu", "WarnetKu"),
    ACCESS("Akses", "Access"), LABS("Labs", "Labs"),
    PLUGIN("Plugin", "Plugins"), LIBRARY("Library", "Library"),
    APPS("Aplikasi", "Apps"), AUTOMATION("Otomasi", "Automation"),
    TOOLS("Alat", "Tools"), SETTINGS("Setelan", "Settings")
}

private sealed interface Screen {
    data object Main : Screen
    data class EditRoutine(val routine: RoutineEntity?) : Screen
    data class EditProfile(val profile: ProfileEntity?) : Screen
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OtozukuAppUi(initialTab: String? = null, onThemeChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(if (initialTab == "warnetku") Tab.WARNETKU else Tab.HOME) }
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var onboardingDone by remember { mutableStateOf(UltimatePrefs.onboardingDone(context)) }

    val routines by db.routines().observeAll().collectAsState(initial = emptyList())
    val profiles by db.profiles().observeAll().collectAsState(initial = emptyList())
    val logs by db.logs().observeRecent().collectAsState(initial = emptyList())
    val shizukuState by ShizukuManager.state.collectAsState()

    LaunchedEffect(Unit) { ShizukuManager.init(context) }

    if (!onboardingDone) {
        V2OnboardingScreen(onDone = { onboardingDone = true })
        return
    }

    when (val current = screen) {
        is Screen.EditRoutine -> {
            RoutineEditorScreen(
                existing = current.routine,
                profileNames = profiles.map { it.name },
                onBack = { screen = Screen.Main },
                onSave = { routine ->
                    scope.launch {
                        if (routine.id == 0L) db.routines().insert(routine)
                        else db.routines().update(routine)
                        AutomationService.scheduleTimeTriggers(context)
                        AutomationService.start(context)
                        withContext(Dispatchers.Main) { screen = Screen.Main }
                    }
                }
            )
            return
        }
        is Screen.EditProfile -> {
            ProfileEditorScreen(
                existing = current.profile,
                profileNames = profiles.map { it.name },
                onBack = { screen = Screen.Main },
                onSave = { profile ->
                    scope.launch {
                        if (profile.id == 0L) db.profiles().insert(profile)
                        else db.profiles().update(profile)
                        withContext(Dispatchers.Main) { screen = Screen.Main }
                    }
                }
            )
            return
        }
        Screen.Main -> Unit
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                title = {
                    Column {
                        Text("Otozuku v${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold)
                        Text(
                            "Shizuku + ADB nirkabel · WarnetKu · Plugin · Labs",
                            style = MaterialTheme.typography.labelMedium,
                            color = Brand.Muted
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (!UltimatePrefs.sideNavigation(context)) {
                NavigationBar(
                    containerColor = Brand.SurfaceVariant,
                    tonalElevation = 0.dp,
                ) {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item, onClick = { tab = item },
                            icon = {
                                Icon(
                                    when (item) {
                                        Tab.HOME -> Icons.Filled.Home
                                        Tab.WARNETKU -> Icons.Filled.ShoppingCart
                                        Tab.ACCESS -> Icons.Filled.CheckCircle
                                        Tab.LABS -> Icons.Filled.Star
                                        Tab.PLUGIN -> Icons.Filled.Add
                                        Tab.LIBRARY -> Icons.Filled.Info
                                        Tab.APPS -> Icons.Filled.List
                                        Tab.AUTOMATION -> Icons.Filled.PlayArrow
                                        Tab.TOOLS -> Icons.Filled.Settings
                                        Tab.SETTINGS -> Icons.Filled.Info
                                    },
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    if (UltimatePrefs.language(context) == "en")
                                        item.labelEn else item.label
                                )
                            },
                            alwaysShowLabel = false,
                            colors = navItemColors()
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.AUTOMATION) {
                FloatingActionButton(
                    onClick = { screen = Screen.EditRoutine(null) },
                    containerColor = Brand.Lime, contentColor = Color(0xFF14240A)
                ) { Icon(Icons.Filled.Add, contentDescription = "Rangkaian baru") }
            }
        }
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            if (UltimatePrefs.sideNavigation(context)) {
                NavigationRail(containerColor = Brand.SurfaceVariant) {
                    Tab.entries.forEach { item ->
                        NavigationRailItem(
                            selected = tab == item,
                            onClick = { tab = item },
                            icon = {
                                Icon(
                                    when (item) {
                                        Tab.HOME -> Icons.Filled.Home
                                        Tab.WARNETKU -> Icons.Filled.ShoppingCart
                                        Tab.ACCESS -> Icons.Filled.CheckCircle
                                        Tab.LABS -> Icons.Filled.Star
                                        Tab.PLUGIN -> Icons.Filled.Add
                                        Tab.LIBRARY -> Icons.Filled.Info
                                        Tab.APPS -> Icons.Filled.List
                                        Tab.AUTOMATION -> Icons.Filled.PlayArrow
                                        Tab.TOOLS -> Icons.Filled.Settings
                                        Tab.SETTINGS -> Icons.Filled.Info
                                    },
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    if (UltimatePrefs.language(context) == "en")
                                        item.labelEn else item.label
                                )
                            },
                        )
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxSize()) {
                when (tab) {
                    Tab.HOME -> HomeTab(
                        shizukuState = shizukuState,
                        routines = routines,
                        profiles = profiles,
                        logs = logs,
                        onOpenRoutines = { tab = Tab.AUTOMATION },
                        onOpenLabs = { tab = Tab.LABS },
                        onOpenPlugins = { tab = Tab.PLUGIN },
                        onOpenTools = { tab = Tab.TOOLS },
                        onOpenWarnetKu = { tab = Tab.WARNETKU },
                    )
                    Tab.WARNETKU -> WarnetKuTab()
                    Tab.ACCESS -> AccessCenterTab(logs)
                    Tab.LABS -> LabsTab()
                    Tab.PLUGIN -> PluginTab()
                    Tab.LIBRARY -> LibraryTabV2()
                    Tab.APPS -> AppsTab(shizukuState = shizukuState)
                    Tab.AUTOMATION -> AutomationTab(
                        routines = routines,
                        profiles = profiles,
                        logs = logs,
                        onEditRoutine = { screen = Screen.EditRoutine(it) },
                        onEditProfile = { screen = Screen.EditProfile(it) },
                    )
                    Tab.TOOLS -> ToolsTab()
                    Tab.SETTINGS -> AboutTab(routines = routines, profiles = profiles, onThemeChanged = onThemeChanged)
                }
            }
        }
    }
}

@Composable
private fun AutomationTab(
    routines: List<RoutineEntity>,
    profiles: List<ProfileEntity>,
    logs: List<LogEntity>,
    onEditRoutine: (RoutineEntity?) -> Unit,
    onEditProfile: (ProfileEntity?) -> Unit,
) {
    var section by remember { mutableStateOf("Rangkaian") }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Rangkaian", "Profil", "Jejak").forEach { item ->
                FilterChip(
                    selected = section == item,
                    onClick = { section = item },
                    label = { Text(item) },
                )
            }
            if (section == "Profil") {
                TextButton(onClick = { onEditProfile(null) }) { Text("Profil baru") }
            }
        }
        when (section) {
            "Rangkaian" -> RoutinesTab(routines = routines, onEdit = onEditRoutine)
            "Profil" -> ProfilesTab(profiles = profiles, onEdit = onEditProfile)
            else -> LogsTab(logs = logs)
        }
    }
}
@Composable
private fun navItemColors() = androidx.compose.material3.NavigationBarItemDefaults.colors(
    selectedIconColor = Brand.Lime,
    selectedTextColor = Brand.OnDark,
    indicatorColor = Brand.Lime.copy(alpha = 0.22f),
    unselectedIconColor = Brand.Muted,
    unselectedTextColor = Brand.Muted,
)

@Composable
private fun StatusCard(state: ShizukuState) {
    val context = LocalContext.current
    val (color, explanation) = when (state) {
        ShizukuState.NOT_INSTALLED -> Brand.Coral to
            "Pasang Shizuku terlebih dahulu, lalu mulai layanannya lewat Wireless debugging atau ADB."
        ShizukuState.NOT_RUNNING -> Brand.Amber to
            "Buka aplikasi Shizuku dan mulai layanannya. Di perangkat non-root, Shizuku perlu dimulai ulang setelah reboot."
        ShizukuState.NOT_GRANTED -> Brand.Amber to
            "Shizuku berjalan, tetapi Otozuku belum diberi izin. Ketuk tombol di bawah."
        ShizukuState.ACTIVE_ADB -> Brand.Lime to
            "Mode ADB/shell: cukup untuk sebagian besar aksi, tetapi bukan root penuh. " +
                "Sebagian aksi bisa dibatasi Android atau OEM."
        ShizukuState.ACTIVE_ROOT -> Brand.Lime to
            "Mode root: akses paling luas. Tetap hati-hati dengan aksi berlabel Ahli."
    }
    GlassCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (state == ShizukuState.ACTIVE_ADB || state == ShizukuState.ACTIVE_ROOT)
                        Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null, tint = color
                )
                Text(
                    "  Status Shizuku", style = MaterialTheme.typography.titleMedium
                )
            }
            Text(state.label, color = color, fontWeight = FontWeight.Bold)
            Text(explanation, color = Brand.Muted)
            when (state) {
                ShizukuState.NOT_INSTALLED -> OutlinedButton(onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
                    )
                }) { Text("Unduh Shizuku") }
                ShizukuState.NOT_RUNNING -> OutlinedButton(onClick = {
                    val intent = context.packageManager
                        .getLaunchIntentForPackage("moe.shizuku.privileged.api")
                    if (intent != null) context.startActivity(intent)
                    else Toast.makeText(context, "Shizuku tidak ditemukan", Toast.LENGTH_SHORT).show()
                }) { Text("Buka Shizuku") }
                ShizukuState.NOT_GRANTED -> Button(onClick = { ShizukuManager.requestPermission() }) {
                    Text("Minta izin Shizuku")
                }
                else -> Unit
            }
            TextButton(onClick = { ShizukuManager.refresh(context) }) { Text("Periksa lagi") }
        }
    }
}

@Composable
private fun HomeTab(
    shizukuState: ShizukuState,
    routines: List<RoutineEntity>,
    profiles: List<ProfileEntity>,
    logs: List<LogEntity>,
    onOpenRoutines: () -> Unit,
    onOpenLabs: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenWarnetKu: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            UltimateDashboard(
                shizukuState = shizukuState,
                logs = logs,
                onOpenLabs = onOpenLabs,
                onOpenPlugins = onOpenPlugins,
                onOpenTools = onOpenTools,
            )
        }
        item { WarnetKuSummaryCard(onOpen = onOpenWarnetKu) }
        item { StatusCard(shizukuState) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard("Rangkaian aktif", routines.count { it.enabled }.toString(), Modifier.weight(1f))
                StatCard("Total rangkaian", routines.size.toString(), Modifier.weight(1f))
            }
        }
        item {
            Text("Profil cepat", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                profiles.take(4).forEach { profile ->
                    GlassCard {
                        Row(
                            Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(profile.name, fontWeight = FontWeight.SemiBold)
                                Text(profile.description, color = Brand.Muted)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    AutomationEngine.runProfileByName(
                                        context, profile.name, "Profil cepat"
                                    )
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            "Profil ${profile.name} dijalankan. Lihat Jejak.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }) {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = "Jalankan ${profile.name}",
                                    tint = Brand.Lime
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Text("Eksekusi terakhir", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            val latestLog = logs.firstOrNull()
            if (latestLog == null) {
                Text("Belum ada eksekusi. Buat rangkaian pertamamu.", color = Brand.Muted)
            } else {
                LogCard(latestLog, showUndo = false)
            }
        }
        item {
            Button(onClick = onOpenRoutines, modifier = Modifier.fillMaxWidth()) {
                Text("Lihat rangkaian")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    GlassCard(modifier = modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, color = Brand.Lime)
            Text(label, color = Brand.Muted)
        }
    }
}

@Composable
private fun RoutinesTab(routines: List<RoutineEntity>, onEdit: (RoutineEntity?) -> Unit) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    var confirmRun by remember { mutableStateOf<RoutineEntity?>(null) }

    if (routines.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text("Belum ada rangkaian.", style = MaterialTheme.typography.titleMedium)
            Text(
                "Ketuk tombol + untuk membuat rangkaian Saat–Jika–Lakukan pertamamu.",
                color = Brand.Muted
            )
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(routines, key = { it.id }) { routine ->
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            routine.name, Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Switch(
                            checked = routine.enabled,
                            onCheckedChange = { checked ->
                                scope.launch {
                                    db.routines().update(routine.copy(enabled = checked))
                                    AutomationService.scheduleTimeTriggers(context)
                                    AutomationService.start(context)
                                }
                            }
                        )
                    }
                    Text(
                        "Saat ${routine.trigger().label}" +
                            if (routine.triggerValue.isNotBlank()) " ${routine.triggerValue}" else "",
                        color = Brand.Lime
                    )
                    Text("Jika ${routine.condition().label}", color = Brand.Cyan)
                    routine.actions().forEach { action ->
                        Text("Lakukan ${action.describe()}", color = Brand.Muted)
                    }
                    routine.lastResult?.let {
                        Text("Terakhir: $it", style = MaterialTheme.typography.labelMedium, color = Brand.Muted)
                    }
                    Row {
                        IconButton(onClick = {
                            val dangerous = routine.actions().any { it.type.risk != Risk.AMAN }
                            if (dangerous && !Prefs.dangerousConfirmed(context)) {
                                confirmRun = routine
                            } else {
                                AutomationEngine.runRoutineAsync(context, routine, "Manual")
                                Toast.makeText(context, "Rangkaian dijalankan. Lihat Jejak.", Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Jalankan", tint = Brand.Lime)
                        }
                        IconButton(onClick = { onEdit(routine) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit")
                        }
                        IconButton(onClick = {
                            scope.launch { db.routines().delete(routine.id) }
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Hapus", tint = Brand.Coral)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    confirmRun?.let { routine ->
        AlertDialog(
            onDismissRequest = { confirmRun = null },
            title = { Text("Jalankan aksi berisiko?") },
            text = {
                Text(
                    "Rangkaian \"${routine.name}\" berisi aksi berlabel Hati-hati/Ahli. " +
                        "Aksi seperti membekukan aplikasi atau shell command bisa mengubah " +
                        "perilaku perangkat. Hasil dan pemulihannya tercatat di Jejak bila bisa dibatalkan."
                )
            },
            confirmButton = {
                Button(onClick = {
                    Prefs.setDangerousConfirmed(context)
                    AutomationEngine.runRoutineAsync(context, routine, "Manual")
                    confirmRun = null
                }) { Text("Jalankan") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRun = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun ProfilesTab(profiles: List<ProfileEntity>, onEdit: (ProfileEntity?) -> Unit) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(profiles, key = { it.id }) { profile ->
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(profile.name, style = MaterialTheme.typography.titleMedium)
                            if (profile.builtin) {
                                Text("Profil bawaan", style = MaterialTheme.typography.labelMedium, color = Brand.Cyan)
                            }
                        }
                        IconButton(onClick = {
                            scope.launch {
                                AutomationEngine.runProfileByName(context, profile.name, "Manual")
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Profil dijalankan. Lihat Jejak.", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "Jalankan", tint = Brand.Lime)
                        }
                        IconButton(onClick = { onEdit(profile) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Edit")
                        }
                        if (!profile.builtin) {
                            IconButton(onClick = {
                                scope.launch { db.profiles().delete(profile.id) }
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Hapus", tint = Brand.Coral)
                            }
                        }
                    }
                    if (profile.description.isNotBlank()) {
                        Text(profile.description, color = Brand.Muted)
                    }
                    if (profile.actions().isEmpty()) {
                        Text("Belum ada aksi. Edit profil untuk menambahkan.", color = Brand.Amber)
                    }
                    profile.actions().forEach { action ->
                        Text("Lakukan ${action.describe()}", color = Brand.Muted)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun LogCard(log: LogEntity, showUndo: Boolean) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    val time = remember(log.timestamp) {
        SimpleDateFormat("dd MMM yyyy HH:mm:ss", Locale("id", "ID")).format(Date(log.timestamp))
    }
    GlassCard {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (log.success) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (log.success) Brand.Lime else Brand.Coral
                )
                Text(
                    "  ${log.sourceName}", fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(time, style = MaterialTheme.typography.labelMedium, color = Brand.Muted)
            }
            Text("Pemicu: ${log.triggerLabel}", color = Brand.Cyan)
            Text(log.actionLabel)
            Text(log.message, color = Brand.Muted)
            if (showUndo && log.undoEncoded.isNotBlank() && !log.undone) {
                OutlinedButton(onClick = {
                    scope.launch {
                        val undo = io.github.clovercmd.otozuku.data.ActionCodec.decode(log.undoEncoded)
                        AutomationEngine.executeActions(
                            context, undo, "Pemulihan ${log.sourceName}", "Pulihkan", depth = 0
                        )
                        db.logs().markUndone(log.id)
                    }
                }) { Text("Pulihkan") }
            }
            if (log.undone) {
                Text("Sudah dipulihkan.", style = MaterialTheme.typography.labelMedium, color = Brand.Muted)
            }
        }
    }
}

@Composable
private fun LogsTab(logs: List<LogEntity>) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Jejak eksekusi", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (logs.isNotEmpty()) {
                TextButton(onClick = { scope.launch { db.logs().clear() } }) {
                    Text("Bersihkan")
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (logs.isEmpty()) {
            Text("Belum ada jejak. Jalankan profil atau rangkaian untuk melihat hasilnya.", color = Brand.Muted)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(logs, key = { it.id }) { log -> LogCard(log, showUndo = true) }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun AboutTab(routines: List<RoutineEntity>, profiles: List<ProfileEntity>, onThemeChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { OtozukuDb.get(context) }
    val scope = rememberCoroutineScope()
    var expert by remember { mutableStateOf(Prefs.expertMode(context)) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(Backup.export(routines, profiles).toByteArray())
                    }
                }.onSuccess {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Cadangan diekspor.", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Ekspor gagal: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText() ?: error("File kosong")
                    val result = Backup.import(text)
                    result.profiles.forEach { db.profiles().insert(it) }
                    result.routines.forEach { db.routines().insert(it) }
                    AutomationService.scheduleTimeTriggers(context)
                    result
                }.onSuccess { result ->
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            "Impor selesai: ${result.routines.size} rangkaian, ${result.profiles.size} profil.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }.onFailure {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Impor gagal: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Otozuku", style = MaterialTheme.typography.headlineMedium, color = Brand.Lime)
                    Text("Shizuku + ADB nirkabel · WarnetKu · Plugin · Labs", color = Brand.Muted)
                    Text("Versi ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium)
                    Text(
                        "Aplikasi otomasi Android open source berbasis Shizuku. " +
                            "Data rangkaian tersimpan lokal di perangkat, tanpa akun dan tanpa server.",
                        color = Brand.Muted
                    )
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Dibuat oleh", style = MaterialTheme.typography.titleMedium)
                    Text("Fikri", fontWeight = FontWeight.Bold)
                    LinkRow("TikTok", "@gtfelaina", "https://www.tiktok.com/@gtfelaina")
                    LinkRow("GitHub", "Clover-cmd", "https://github.com/Clover-cmd")
                    LinkRow(
                        "Repository", "Clover-cmd/Otozuku",
                        "https://github.com/Clover-cmd/Otozuku"
                    )
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Mode Ahli", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Mengizinkan aksi shell command bebas. Perintah berjalan dengan " +
                                    "identitas shell/root Shizuku. Gunakan hanya bila kamu paham risikonya.",
                                color = Brand.Muted
                            )
                        }
                        Switch(
                            checked = expert,
                            onCheckedChange = {
                                expert = it
                                Prefs.setExpertMode(context, it)
                            }
                        )
                    }
                    OutlinedButton(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                        )
                    }) { Text("Izin Akses Penggunaan (pemicu aplikasi dibuka)") }
                }
            }
        }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Cadangan", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Ekspor rangkaian dan profil buatanmu sebagai JSON, atau impor dari file cadangan Otozuku.",
                        color = Brand.Muted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { exportLauncher.launch("otozuku-backup.json") }) {
                            Text("Ekspor JSON")
                        }
                        OutlinedButton(onClick = {
                            importLauncher.launch(arrayOf("application/json", "text/plain"))
                        }) { Text("Impor JSON") }
                    }
                }
            }
        }
        item { ThemeSettingsV2(onThemeChanged) }
        item {
            OutlinedButton(onClick = {
                UltimatePrefs.setOnboardingDone(context, false)
                Toast.makeText(context, "Onboarding akan tampil lagi saat aplikasi dibuka ulang.", Toast.LENGTH_LONG).show()
            }) { Text("Ulangi onboarding") }
        }
        item { UltimateSettings() }
        item {
            GlassCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Lisensi & batas akses", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Otozuku dilisensikan di bawah GPL-3.0. Shizuku adalah proyek terpisah " +
                            "oleh RikkaApps; Otozuku bukan aplikasi resmi Shizuku.",
                        color = Brand.Muted
                    )
                    Text(
                        "Mode ADB/shell bukan root penuh: Android, SELinux, dan OEM tetap " +
                            "membatasi sebagian aksi. Kegagalan dicatat apa adanya di Jejak.",
                        color = Brand.Muted
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun LinkRow(label: String, value: String, url: String) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth()
            .clickable {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), color = Brand.Muted)
        Text(value, color = Brand.Cyan, fontWeight = FontWeight.SemiBold)
    }
}
