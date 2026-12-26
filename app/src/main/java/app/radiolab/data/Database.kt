package app.radiolab.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.radiolab.core.Export
import app.radiolab.core.tr
import app.radiolab.ui.ExperimentRecord
import app.radiolab.ui.ExperimentService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Entity(tableName = "experiments")
data class ExperimentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "created_millis") val createdMillis: Long,
    val kind: String,
    val title: String,
    val summary: String,
    val measured: Boolean,
    val parameters: String,
    val csv: String,
)

@Entity(tableName = "completed_lessons")
data class LessonEntity(@PrimaryKey val id: String, @ColumnInfo(name = "completed_millis") val completedMillis: Long)

@Entity(tableName = "known_devices")
data class KnownDeviceEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val alias: String, val flipper: Boolean)

@Entity(tableName = "known_addresses")
data class KnownAddressEntity(@PrimaryKey val address: String, @ColumnInfo(name = "device_id") val deviceId: Long, @ColumnInfo(name = "added_millis") val addedMillis: Long)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "created_millis") val createdMillis: Long,
    @ColumnInfo(name = "device_id") val deviceId: Long,
    val label: String,
    val address: String,
    @ColumnInfo(name = "distance_m") val distanceMeters: Double,
    val samples: String,
    val format: String?,
    @ColumnInfo(name = "tx_power") val txPower: Int?,
    val legacy: Boolean?,
)

@Dao
interface LabDao {
    @Query("SELECT * FROM experiments ORDER BY id DESC") fun experiments(): Flow<List<ExperimentEntity>>
    @Insert suspend fun add(e: ExperimentEntity): Long
    @Query("DELETE FROM experiments WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT id FROM completed_lessons") fun lessons(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun complete(l: LessonEntity)
    @Query("DELETE FROM completed_lessons WHERE id = :id") suspend fun reopen(id: String)

    @Query("SELECT * FROM known_devices ORDER BY id") fun knownDevices(): Flow<List<KnownDeviceEntity>>
    @Query("SELECT * FROM known_addresses ORDER BY added_millis") fun knownAddresses(): Flow<List<KnownAddressEntity>>
    @Insert suspend fun add(d: KnownDeviceEntity): Long
    @Query("UPDATE known_devices SET alias = :alias, flipper = :flipper WHERE id = :id") suspend fun update(id: Long, alias: String, flipper: Boolean)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun link(a: KnownAddressEntity)
    @Query("DELETE FROM known_addresses WHERE address = :address") suspend fun unlink(address: String)
    @Query("DELETE FROM known_devices WHERE id = :id") suspend fun deleteDevice(id: Long)
    @Query("DELETE FROM known_addresses WHERE device_id = :id") suspend fun deleteAddresses(id: Long)

    @Query("SELECT * FROM sessions ORDER BY id DESC") fun sessions(): Flow<List<SessionEntity>>
    @Insert suspend fun add(s: SessionEntity): Long
    @Query("DELETE FROM sessions WHERE id = :id") suspend fun deleteSession(id: Long)
    @Query("DELETE FROM sessions WHERE device_id = :id") suspend fun deleteSessions(id: Long)

    @Transaction
    suspend fun register(d: KnownDeviceEntity, address: String, now: Long) = link(KnownAddressEntity(address, add(d), now))

    @Transaction
    suspend fun forget(id: Long) { deleteSessions(id); deleteAddresses(id); deleteDevice(id) }
}

@Database(entities = [ExperimentEntity::class, LessonEntity::class, KnownDeviceEntity::class, KnownAddressEntity::class, SessionEntity::class], version = 2, exportSchema = false)
abstract class LabDatabase : RoomDatabase() {
    abstract fun dao(): LabDao

    companion object {
        /** Version 2 (app 1.1) adds registered devices and measurement sessions. */
        private val TO_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS known_devices (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, alias TEXT NOT NULL, flipper INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS known_addresses (address TEXT NOT NULL, device_id INTEGER NOT NULL, added_millis INTEGER NOT NULL, PRIMARY KEY(address))")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, created_millis INTEGER NOT NULL, device_id INTEGER NOT NULL, label TEXT NOT NULL, " +
                        "address TEXT NOT NULL, distance_m REAL NOT NULL, samples TEXT NOT NULL, format TEXT, tx_power INTEGER, legacy INTEGER)",
                )
            }
        }

        fun open(context: Context, name: String = "radiolab.db"): LabDatabase =
            Room.databaseBuilder(context, LabDatabase::class.java, name).addMigrations(TO_2).build()
    }
}

/** Beyond this size a row would no longer fit in SQLite's cursor window (2 MB). */
private const val MAX_CSV = 700_000

class RoomExperiments(private val dao: LabDao, private val scope: CoroutineScope, private val notify: (String) -> Unit) : ExperimentService {
    override val all: StateFlow<List<ExperimentRecord>> = dao.experiments()
        .map { l -> l.map { ExperimentRecord(it.id, it.createdMillis, it.kind, it.title, it.summary, it.measured, it.parameters, it.csv) } }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    override val completedLessons: StateFlow<Set<String>> = dao.lessons().map { it.toSet() }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    override fun save(kind: String, title: String, summary: String, measured: Boolean, parameters: Map<String, Any?>, csv: String) {
        val cut = csv.length > MAX_CSV
        // Cut at the end of a line, so the file stays readable.
        val data = if (cut) csv.substring(0, csv.lastIndexOf('\n', MAX_CSV) + 1) else csv
        scope.launch {
            dao.add(ExperimentEntity(createdMillis = System.currentTimeMillis(), kind = kind, title = title, summary = if (cut) tr("$summary (dati troncati)", "$summary (data truncated)") else summary, measured = measured, parameters = Export.json(parameters), csv = data))
            notify(if (cut) tr("Salvato in archivio, ma i dati erano troppi e sono stati troncati", "Saved to the archive, but there was too much data and it was truncated") else tr("Salvato in archivio", "Saved to the archive"))
        }
    }

    override fun delete(id: Long) { scope.launch { dao.delete(id) } }
    override fun setLessonCompleted(lesson: String, completed: Boolean) {
        scope.launch { if (completed) dao.complete(LessonEntity(lesson, System.currentTimeMillis())) else dao.reopen(lesson) }
    }
}
