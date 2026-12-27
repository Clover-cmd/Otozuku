package io.github.clovercmd.otozuku.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.clovercmd.otozuku.Prefs
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.ConditionType
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.ProfileEntity
import io.github.clovercmd.otozuku.data.Risk
import io.github.clovercmd.otozuku.data.RoutineEntity
import io.github.clovercmd.otozuku.data.TriggerType
import io.github.clovercmd.otozuku.data.Validation
import io.github.clovercmd.otozuku.data.ActionCodec

@Composable
fun RiskChip(risk: Risk) {
    val color = when (risk) {
        Risk.AMAN -> Brand.Lime
        Risk.HATI_HATI -> Brand.Amber
        Risk.AHLI -> Brand.Coral
    }
    Text(
        text = risk.label,
        color = color,
        style = MaterialTheme.typography.labelMedium,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> EnumDropdown(
    label: String,
    selected: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Brand.Muted)
        Spacer(Modifier.height(4.dp))
        GlassCard(
            strong = true,
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }
        ) {
            Text(
                optionLabel(selected),
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = { onSelect(option); expanded = false }
                )
            }
        }
    }
}

data class InstalledApp(val label: String, val packageName: String)

@Composable
fun AppPickerDialog(onDismiss: () -> Unit, onPick: (InstalledApp) -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps = remember {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        context.packageManager.queryIntentActivities(intent, 0)
            .map {
                InstalledApp(
                    it.loadLabel(context.packageManager).toString(),
                    it.activityInfo.packageName
                )
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }
    val filtered = apps.filter {
        query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih aplikasi") },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Cari") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(filtered) { app ->
                        Column(
                            Modifier.fillMaxWidth()
                                .clickable { onPick(app) }
                                .padding(vertical = 8.dp)
                        ) {
                            Text(app.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.labelMedium,
                                color = Brand.Muted
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
fun ActionEditorList(
    actions: MutableList<OtoAction>,
    profileNames: List<String>,
) {
    val context = LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var pickerForIndex by remember { mutableStateOf<Int?>(null) }
    val expert = Prefs.expertMode(context)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.forEachIndexed { index, action ->
            GlassCard {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(action.type.label, fontWeight = FontWeight.SemiBold)
                            RiskChip(action.type.risk)
                        }
                        IconButton(onClick = { actions.removeAt(index) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Hapus aksi")
                        }
                    }
                    if (action.type.needsValue) {
                        if (action.type == ActionType.RUN_PROFILE && profileNames.isNotEmpty()) {
                            EnumDropdown(
                                label = "Profil",
                                selected = action.value.ifBlank { profileNames.first() },
                                options = profileNames,
                                optionLabel = { it },
                                onSelect = { actions[index] = action.copy(value = it) }
                            )
                        } else {
                            OutlinedTextField(
                                value = action.value,
                                onValueChange = { actions[index] = action.copy(value = it) },
                                label = { Text(action.type.valueHint) },
                                singleLine = action.type != ActionType.SHELL,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (action.type in setOf(
                                ActionType.FREEZE_APP, ActionType.UNFREEZE_APP,
                                ActionType.FORCE_STOP, ActionType.OPEN_APP
                            )
                        ) {
                            OutlinedButton(onClick = { pickerForIndex = index }) {
                                Text("Pilih dari aplikasi terpasang")
                            }
                        }
                        Validation.validateAction(action)?.let {
                            Text(it, color = Brand.Coral, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text("  Tambah aksi")
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Tambah aksi") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(ActionType.entries.filter { expert || it != ActionType.SHELL }) { type ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    actions.add(OtoAction(type, defaultValue(type, profileNames)))
                                    showAdd = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(type.label, fontWeight = FontWeight.SemiBold)
                                Text(type.valueHint, color = Brand.Muted)
                            }
                            RiskChip(type.risk)
                        }
                    }
                    if (!expert) {
                        item {
                            Text(
                                "Shell command bebas hanya tersedia di Mode Ahli (menu Tentang).",
                                color = Brand.Muted,
                                modifier = Modifier.padding(top = 10.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Batal") } }
        )
    }

    pickerForIndex?.let { index ->
        AppPickerDialog(
            onDismiss = { pickerForIndex = null },
            onPick = { app ->
                if (index in actions.indices) {
                    actions[index] = actions[index].copy(value = app.packageName)
                }
                pickerForIndex = null
            }
        )
    }
}

private fun defaultValue(type: ActionType, profileNames: List<String>): String = when (type) {
    ActionType.REFRESH_RATE -> "60"
    ActionType.BATTERY_SAVER -> "on"
    ActionType.PRIVATE_DNS -> "dns.google"
    ActionType.RUN_PROFILE -> profileNames.firstOrNull() ?: ""
    else -> ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutineEditorScreen(
    existing: RoutineEntity?,
    profileNames: List<String>,
    onBack: () -> Unit,
    onSave: (RoutineEntity) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }
    var trigger by remember { mutableStateOf(existing?.trigger() ?: TriggerType.MANUAL) }
    var triggerValue by remember { mutableStateOf(existing?.triggerValue ?: "") }
    var condition by remember { mutableStateOf(existing?.condition() ?: ConditionType.NONE) }
    val actions = remember {
        mutableStateListOf<OtoAction>().apply { addAll(existing?.actions() ?: emptyList()) }
    }
    var appPickerForTrigger by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                title = { Text(if (existing == null) "Rangkaian baru" else "Edit rangkaian") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = "Tutup")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Nama rangkaian") },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Aktif", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }
            item {
                Text("Saat", style = MaterialTheme.typography.titleMedium, color = Brand.Lime)
                Spacer(Modifier.height(6.dp))
                EnumDropdown("Pemicu", trigger, TriggerType.entries, { it.label }) { trigger = it }
                if (trigger.needsValue) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = triggerValue, onValueChange = { triggerValue = it },
                        label = { Text(trigger.valueHint) },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    if (trigger == TriggerType.APP_OPENED) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(onClick = { appPickerForTrigger = true }) {
                            Text("Pilih aplikasi")
                        }
                        Text(
                            "Pemicu ini butuh izin Akses Penggunaan (Usage Access). " +
                                "Tanpa izin itu, pemicu tidak akan berjalan.",
                            color = Brand.Muted
                        )
                    }
                    Validation.validateTrigger(trigger, triggerValue)?.let {
                        Text(it, color = Brand.Coral)
                    }
                }
                if (trigger == TriggerType.BOOT) {
                    Text(
                        "Catatan: setelah reboot, Shizuku di perangkat non-root biasanya " +
                            "harus dimulai ulang manual. Aksi akan tercatat gagal sampai Shizuku aktif.",
                        color = Brand.Amber
                    )
                }
            }
            item {
                Text("Jika", style = MaterialTheme.typography.titleMedium, color = Brand.Cyan)
                Spacer(Modifier.height(6.dp))
                EnumDropdown("Kondisi", condition, ConditionType.entries, { it.label }) {
                    condition = it
                }
            }
            item {
                Text("Lakukan", style = MaterialTheme.typography.titleMedium, color = Brand.Lime)
                Spacer(Modifier.height(6.dp))
                ActionEditorList(actions, profileNames)
            }
            error?.let { item { Text(it, color = Brand.Coral) } }
            item {
                Button(
                    onClick = {
                        val problems = mutableListOf<String>()
                        if (name.isBlank()) problems += "Nama rangkaian kosong."
                        Validation.validateTrigger(trigger, triggerValue)?.let { problems += it }
                        if (actions.isEmpty()) problems += "Tambahkan minimal satu aksi."
                        actions.forEach { a ->
                            Validation.validateAction(a)?.let { problems += it }
                        }
                        if (problems.isEmpty()) {
                            onSave(
                                (existing ?: RoutineEntity(name = name)).copy(
                                    name = name.trim(),
                                    enabled = enabled,
                                    triggerType = trigger.name,
                                    triggerValue = triggerValue.trim(),
                                    conditionType = condition.name,
                                    actionsEncoded = ActionCodec.encode(actions.toList()),
                                )
                            )
                        } else {
                            error = problems.joinToString("\n")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Simpan rangkaian") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (appPickerForTrigger) {
        AppPickerDialog(
            onDismiss = { appPickerForTrigger = false },
            onPick = { triggerValue = it.packageName; appPickerForTrigger = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditorScreen(
    existing: ProfileEntity?,
    profileNames: List<String>,
    onBack: () -> Unit,
    onSave: (ProfileEntity) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var description by remember { mutableStateOf(existing?.description ?: "") }
    val actions = remember {
        mutableStateListOf<OtoAction>().apply { addAll(existing?.actions() ?: emptyList()) }
    }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                title = { Text(if (existing == null) "Profil baru" else "Edit profil") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.Close, contentDescription = "Tutup")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Nama profil") },
                    enabled = existing?.builtin != true,
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                if (existing?.builtin == true) {
                    Text("Profil bawaan: nama tidak bisa diubah, aksinya bisa.", color = Brand.Muted)
                }
            }
            item {
                OutlinedTextField(
                    value = description, onValueChange = { description = it },
                    label = { Text("Deskripsi") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Text("Aksi profil", style = MaterialTheme.typography.titleMedium, color = Brand.Lime)
                Spacer(Modifier.height(6.dp))
                ActionEditorList(actions, profileNames)
            }
            error?.let { item { Text(it, color = Brand.Coral) } }
            item {
                Button(
                    onClick = {
                        val problems = mutableListOf<String>()
                        if (name.isBlank()) problems += "Nama profil kosong."
                        actions.forEach { a ->
                            Validation.validateAction(a)?.let { problems += it }
                        }
                        if (problems.isEmpty()) {
                            onSave(
                                (existing ?: ProfileEntity(name = name)).copy(
                                    name = name.trim(),
                                    description = description.trim(),
                                    actionsEncoded = ActionCodec.encode(actions.toList()),
                                )
                            )
                        } else error = problems.joinToString("\n")
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Simpan profil") }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
