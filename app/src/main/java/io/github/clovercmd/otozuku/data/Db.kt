package io.github.clovercmd.otozuku.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "routines")
data class RoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val enabled: Boolean = true,
    val triggerType: String = TriggerType.MANUAL.name,
    val triggerValue: String = "",
    val conditionType: String = ConditionType.NONE.name,
    val actionsEncoded: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long? = null,
    val lastResult: String? = null,
) {
    fun trigger(): TriggerType =
        runCatching { TriggerType.valueOf(triggerType) }.getOrDefault(TriggerType.MANUAL)
    fun condition(): ConditionType =
        runCatching { ConditionType.valueOf(conditionType) }.getOrDefault(ConditionType.NONE)
    fun actions(): List<OtoAction> = ActionCodec.decode(actionsEncoded)
}

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val actionsEncoded: String = "",
    val builtin: Boolean = false,
) {
    fun actions(): List<OtoAction> = ActionCodec.decode(actionsEncoded)
}

@Entity(tableName = "logs")
data class LogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val sourceName: String,
    val triggerLabel: String,
    val actionLabel: String,
    val success: Boolean,
    val message: String,
    /** Encoded inverse actions for "Pulihkan", empty when not reversible. */
    val undoEncoded: String = "",
    val undone: Boolean = false,
)

/** Snapshot taken automatically before a debloat/batch freeze or uninstall. */
@Entity(tableName = "restore_points")
data class RestorePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val label: String,
    val actionType: String,
    /** Encoded RestoreItem lines, see RestoreCodec. */
    val itemsEncoded: String = "",
    val restored: Boolean = false,
)

@Dao
interface RestorePointDao {
    @Query("SELECT * FROM restore_points ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RestorePointEntity>>

    @Insert suspend fun insert(point: RestorePointEntity): Long
    @Update suspend fun update(point: RestorePointEntity)
    @Query("DELETE FROM restore_points WHERE id = :id") suspend fun delete(id: Long)
}

@Dao
interface RoutineDao {
    @Query("SELECT * FROM routines ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<RoutineEntity>>

    @Query("SELECT * FROM routines WHERE enabled = 1")
    suspend fun enabled(): List<RoutineEntity>

    @Query("SELECT * FROM routines WHERE id = :id")
    suspend fun byId(id: Long): RoutineEntity?

    @Insert suspend fun insert(routine: RoutineEntity): Long
    @Update suspend fun update(routine: RoutineEntity)
    @Query("DELETE FROM routines WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE routines SET lastRunAt = :at, lastResult = :result WHERE id = :id")
    suspend fun markRun(id: Long, at: Long, result: String)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY builtin DESC, name ASC")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE name = :name LIMIT 1")
    suspend fun byName(name: String): ProfileEntity?

    @Query("SELECT COUNT(*) FROM profiles") suspend fun count(): Int
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(profile: ProfileEntity): Long
    @Update suspend fun update(profile: ProfileEntity)
    @Query("DELETE FROM profiles WHERE id = :id AND builtin = 0") suspend fun delete(id: Long)
}

@Dao
interface LogDao {
    @Query("SELECT * FROM logs ORDER BY timestamp DESC LIMIT 200")
    fun observeRecent(): Flow<List<LogEntity>>

    @Query("SELECT * FROM logs ORDER BY timestamp DESC LIMIT 1")
    suspend fun latest(): LogEntity?

    @Insert suspend fun insert(log: LogEntity): Long
    @Query("UPDATE logs SET undone = 1 WHERE id = :id") suspend fun markUndone(id: Long)
    @Query("DELETE FROM logs") suspend fun clear()
}

@Database(
    entities = [
        RoutineEntity::class, ProfileEntity::class, LogEntity::class,
        RestorePointEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class OtozukuDb : RoomDatabase() {
    abstract fun routines(): RoutineDao
    abstract fun profiles(): ProfileDao
    abstract fun logs(): LogDao
    abstract fun restorePoints(): RestorePointDao

    companion object {
        /** v1 -> v2 adds restore points; existing routines/profiles/logs are kept. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS restore_points (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, label TEXT NOT NULL, " +
                        "actionType TEXT NOT NULL, itemsEncoded TEXT NOT NULL, " +
                        "restored INTEGER NOT NULL)"
                )
            }
        }

        @Volatile private var instance: OtozukuDb? = null
        fun get(context: Context): OtozukuDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, OtozukuDb::class.java, "otozuku.db"
            ).addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build().also { instance = it }
        }
    }
}

/** Built-in profiles seeded on first launch. Users pick target apps by editing. */
object Seed {
    fun profiles(): List<ProfileEntity> = listOf(
        ProfileEntity(
            name = "Hemat Baterai",
            description = "Aktifkan hemat baterai dan turunkan refresh rate ke 60 Hz.",
            actionsEncoded = ActionCodec.encode(listOf(
                OtoAction(ActionType.BATTERY_SAVER, "on"),
                OtoAction(ActionType.REFRESH_RATE, "60"),
            )),
            builtin = true,
        ),
        ProfileEntity(
            name = "Mode Game",
            description = "Naikkan refresh rate ke 120 Hz dan matikan hemat baterai.",
            actionsEncoded = ActionCodec.encode(listOf(
                OtoAction(ActionType.BATTERY_SAVER, "off"),
                OtoAction(ActionType.REFRESH_RATE, "120"),
            )),
            builtin = true,
        ),
        ProfileEntity(
            name = "Mode Malam",
            description = "Private DNS aman dan refresh rate 60 Hz. Ganti hostname sesuai selera.",
            actionsEncoded = ActionCodec.encode(listOf(
                OtoAction(ActionType.PRIVATE_DNS, "dns.google"),
                OtoAction(ActionType.REFRESH_RATE, "60"),
            )),
            builtin = true,
        ),
        ProfileEntity(
            name = "Fokus",
            description = "Bekukan aplikasi pengalih perhatian pilihanmu. Edit profil ini untuk memilih aplikasi.",
            actionsEncoded = "",
            builtin = true,
        ),
    )

    fun sampleRoutine(): RoutineEntity = RoutineEntity(
        name = "Baterai 20% langsung hemat",
        enabled = false,
        triggerType = TriggerType.BATTERY_BELOW.name,
        triggerValue = "20",
        conditionType = ConditionType.NOT_CHARGING.name,
        actionsEncoded = ActionCodec.encode(listOf(
            OtoAction(ActionType.RUN_PROFILE, "Hemat Baterai"),
            OtoAction(ActionType.NOTIFY, "Baterai 20%. Profil Hemat Baterai aktif."),
        )),
    )
}
