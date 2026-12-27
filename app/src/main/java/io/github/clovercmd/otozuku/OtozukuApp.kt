package io.github.clovercmd.otozuku

import android.app.Application
import android.content.Context
import io.github.clovercmd.otozuku.data.OtozukuDb
import io.github.clovercmd.otozuku.data.Seed
import io.github.clovercmd.otozuku.service.AutomationService
import io.github.clovercmd.otozuku.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OtozukuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuManager.init(this)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val db = OtozukuDb.get(this@OtozukuApp)
            if (db.profiles().count() == 0) {
                Seed.profiles().forEach { db.profiles().insert(it) }
                db.routines().insert(Seed.sampleRoutine())
            }
            AutomationService.scheduleTimeTriggers(this@OtozukuApp)
        }
        AutomationService.start(this)
    }
}

/** Small local preferences: expert mode and first-dangerous-action consent. */
object Prefs {
    private fun prefs(context: Context) =
        context.getSharedPreferences("otozuku_prefs", Context.MODE_PRIVATE)

    fun expertMode(context: Context): Boolean =
        prefs(context).getBoolean("expert_mode", false)

    fun setExpertMode(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("expert_mode", value).apply()
    }

    fun dangerousConfirmed(context: Context): Boolean =
        prefs(context).getBoolean("dangerous_confirmed", false)

    fun setDangerousConfirmed(context: Context) {
        prefs(context).edit().putBoolean("dangerous_confirmed", true).apply()
    }
}
