package io.github.clovercmd.otozuku.v2

import android.annotation.SuppressLint

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import io.github.clovercmd.otozuku.MainActivity
import io.github.clovercmd.otozuku.R
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import io.github.clovercmd.otozuku.shizuku.ShizukuState
import io.github.clovercmd.otozuku.warnetku.WarnetKuLogic
import io.github.clovercmd.otozuku.warnetku.WarnetKuStore
import io.github.clovercmd.otozuku.warnetku.WarnetUnitKind

class OtozukuWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ShizukuManager.refresh(context)
        AdbWirelessManager.refresh(context)
        val status = when {
            AdbWirelessManager.isConnected() -> "ADB nirkabel aktif"
            ShizukuManager.isActive() -> "Shizuku aktif"
            else -> "Akses belum aktif"
        }
        val warnet = WarnetKuStore.load(context)
        val activePc = warnet.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PC }
        val activePhone = warnet.sessions.count { it.status == "active" && it.kind == WarnetUnitKind.PHONE }
        val detail = "WarnetKu $activePc/${warnet.settings.pcCount} PC · $activePhone HP · " +
            WarnetKuLogic.rupiah(WarnetKuLogic.revenueToday(warnet, System.currentTimeMillis()))
        ids.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.otozuku_widget)
            views.setTextViewText(R.id.widget_status, status)
            views.setTextViewText(R.id.widget_detail, detail)
            val pending = PendingIntent.getActivity(
                context, id, Intent(context, MainActivity::class.java)
                    .putExtra("open_tab", "warnetku"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            manager.updateAppWidget(id, views)
        }
    }
}

class ProfileTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        ShizukuManager.refresh(this)
        val prefs = getSharedPreferences("otozuku_ultimate", Context.MODE_PRIVATE)
        val profile = prefs.getString("active_profile", "Belum ada profil") ?: "Belum ada profil"
        qsTile?.apply {
            label = "Profil Otozuku"
            subtitle = profile
            state = if (ShizukuManager.isActive() || AdbWirelessManager.isConnected()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(
                this, 77, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION") startActivityAndCollapse(intent)
        }
    }
}
