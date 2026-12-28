package io.github.clovercmd.otozuku.ultimate

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.clovercmd.otozuku.MainActivity
import io.github.clovercmd.otozuku.shizuku.ShizukuManager

class OtozukuTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        ShizukuManager.refresh(this)
        qsTile?.apply {
            label = "Otozuku"
            contentDescription = "Buka Otozuku Ultimate"
            state = if (ShizukuManager.isActive()) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (Build.VERSION.SDK_INT >= 29) {
                subtitle = if (ShizukuManager.isActive()) "Shizuku aktif" else "Shizuku belum aktif"
            }
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pending = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
