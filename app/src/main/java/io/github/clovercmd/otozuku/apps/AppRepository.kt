package io.github.clovercmd.otozuku.apps

import android.app.usage.StorageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.clovercmd.otozuku.data.ActionType
import io.github.clovercmd.otozuku.data.OtoAction
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.RestorePointEntity
import io.github.clovercmd.otozuku.engine.ActionOutcome
import io.github.clovercmd.otozuku.engine.AutomationEngine
import java.io.File

/**
 * Reads the installed-package catalog, including system apps that were
 * uninstalled for the current user (MATCH_UNINSTALLED_PACKAGES), and
 * detects current default-role holders that must be protected.
 */
object AppRepository {

    fun dynamicProtected(context: Context): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val pm = context.packageManager

        fun resolve(intent: Intent): String? = runCatching {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        }.getOrNull()

        resolve(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        )?.let { result[it] = "launcher" }

        runCatching {
            Settings.Secure.getString(
                context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
            )?.let { ComponentName.unflattenFromString(it)?.packageName }
        }.getOrNull()?.let { result[it] = "keyboard" }

        runCatching {
            (context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager)
                .defaultDialerPackage
        }.getOrNull()?.let { result[it] = "aplikasi telepon" }

        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }
            .getOrNull()?.let { result[it] = "aplikasi SMS" }

        resolve(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
        )?.let { if (it != "android") result[it] = "browser" }

        result[context.packageName] = "Otozuku sendiri"
        return result
    }

    /** Blocking; call from Dispatchers.IO. */
    fun loadApps(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val dynamicProtected = dynamicProtected(context)
        val flags = PackageManager.MATCH_UNINSTALLED_PACKAGES or
            PackageManager.GET_PERMISSIONS
        @Suppress("DEPRECATION")
        val packages: List<PackageInfo> = pm.getInstalledPackages(flags)
        val storageStats = runCatching {
            context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        }.getOrNull()
        val user = Process.myUserHandle()

        return packages.mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val pkg = info.packageName
            val system = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            val installedForUser = (appInfo.flags and ApplicationInfo.FLAG_INSTALLED) != 0
            val suspended = (appInfo.flags and ApplicationInfo.FLAG_SUSPENDED) != 0
            val status = when {
                !installedForUser -> AppStatus.UNINSTALLED_USER
                suspended -> AppStatus.SUSPENDED
                !appInfo.enabled -> AppStatus.DISABLED
                else -> AppStatus.ENABLED
            }
            val stats = storageStats?.let { manager ->
                runCatching {
                    manager.queryStatsForUid(StorageManager.UUID_DEFAULT, appInfo.uid)
                }.getOrNull()
            }
            val apkSize = runCatching {
                appInfo.sourceDir?.let { File(it).length() }?.takeIf { it > 0 }
            }.getOrNull()
            val (risk, reason) = RiskClassifier.classify(pkg, system, dynamicProtected)
            AppEntry(
                packageName = pkg,
                label = runCatching { appInfo.loadLabel(pm).toString() }
                    .getOrDefault(pkg),
                versionName = info.versionName ?: "-",
                versionCode = info.longVersionCode,
                system = system,
                status = status,
                apkSize = apkSize,
                dataSize = stats?.dataBytes,
                cacheSize = stats?.cacheBytes,
                installer = runCatching {
                    pm.getInstallSourceInfo(pkg).installingPackageName
                }.getOrNull(),
                firstInstallTime = info.firstInstallTime,
                lastUpdateTime = info.lastUpdateTime,
                targetSdk = appInfo.targetSdkVersion,
                minSdk = appInfo.minSdkVersion,
                permissions = info.requestedPermissions?.toList().orEmpty(),
                risk = risk,
                riskReason = reason,
            )
        }
    }

    /** Blocking icon render; call from Dispatchers.IO and cache the result. */
    fun loadIcon(context: Context, packageName: String): ImageBitmap? {
        return runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val size = 96
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
}

data class BatchResult(
    val outcomes: List<ActionOutcome>,
    val skippedProtected: List<AppEntry>,
    val restorePointId: Long?,
)

/**
 * Executes App Manager / debloat batch actions through the existing
 * AutomationEngine so every action is logged in Jejak with undo data.
 * Protected packages are always skipped for freeze/uninstall/clear-data,
 * and a restore point is stored before freeze/uninstall batches.
 */
object AppActions {

    private val guardedActions = setOf(
        ActionType.FREEZE_APP, ActionType.UNINSTALL_USER, ActionType.CLEAR_DATA,
    )

    suspend fun executeBatch(
        context: Context,
        targets: List<AppEntry>,
        actionType: ActionType,
        sourceLabel: String,
        createRestorePoint: Boolean,
    ): BatchResult {
        val dynamicProtected = AppRepository.dynamicProtected(context)
        val (allowed, skipped) = if (actionType in guardedActions) {
            targets.partition {
                !it.protected && it.packageName !in dynamicProtected
            }
        } else {
            targets to emptyList()
        }

        val db = OtozukuDb.get(context)
        var restorePointId: Long? = null
        if (createRestorePoint && allowed.isNotEmpty() &&
            (actionType == ActionType.FREEZE_APP || actionType == ActionType.UNINSTALL_USER)
        ) {
            // Snapshot first with success=false; updated with real results below.
            val snapshot = allowed.map {
                RestoreItem(it.packageName, it.label, it.status, actionType, success = false)
            }
            restorePointId = db.restorePoints().insert(
                RestorePointEntity(
                    label = sourceLabel,
                    actionType = actionType.name,
                    itemsEncoded = RestoreCodec.encode(snapshot),
                )
            )
        }

        val actions = allowed.map { OtoAction(actionType, it.packageName) }
        val outcomes = AutomationEngine.executeActions(
            context, actions, sourceLabel, "App Manager", depth = 0
        )

        if (restorePointId != null) {
            val byPackage = outcomes.associateBy { it.action.value }
            val items = allowed.map { app ->
                RestoreItem(
                    packageName = app.packageName,
                    label = app.label,
                    previousStatus = app.status,
                    actionTaken = actionType,
                    success = byPackage[app.packageName]?.success == true,
                )
            }
            db.restorePoints().update(
                RestorePointEntity(
                    id = restorePointId,
                    label = sourceLabel,
                    actionType = actionType.name,
                    itemsEncoded = RestoreCodec.encode(items),
                )
            )
        }
        return BatchResult(outcomes, skipped, restorePointId)
    }

    suspend fun restorePoint(
        context: Context,
        point: RestorePointEntity,
    ): List<ActionOutcome> {
        val items = RestoreCodec.decode(point.itemsEncoded)
        val actions = RestoreCodec.restoreActions(items)
        if (actions.isEmpty()) return emptyList()
        val outcomes = AutomationEngine.executeActions(
            context, actions, "Pulihkan: ${point.label}", "Restore point", depth = 0
        )
        if (outcomes.all { it.success }) {
            OtozukuDb.get(context).restorePoints().update(point.copy(restored = true))
        }
        return outcomes
    }
}
