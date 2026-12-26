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
import app.radiolab.core.Export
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

@Dao
interface LabDao {
    @Query("SELECT * FROM experiments ORDER BY id DESC") fun experiments(): Flow<List<ExperimentEntity>>
    @Insert suspend fun add(e: ExperimentEntity): Long
    @Query("DELETE FROM experiments WHERE id = :id") suspend fun delete(id: Long)
    @Query("SELECT id FROM completed_lessons") fun lessons(): Flow<List<String>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun complete(l: LessonEntity)
    @Query("DELETE FROM completed_lessons WHERE id = :id") suspend fun reopen(id: String)
}

@Database(entities = [ExperimentEntity::class, LessonEntity::class], version = 1, exportSchema = false)
abstract class LabDatabase : RoomDatabase() {
    abstract fun dao(): LabDao

    companion object {
        fun open(context: Context): LabDatabase = Room.databaseBuilder(context, LabDatabase::class.java, "radiolab.db").build()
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
            dao.add(ExperimentEntity(createdMillis = System.currentTimeMillis(), kind = kind, title = title, summary = if (cut) "$summary (dati troncati)" else summary, measured = measured, parameters = Export.json(parameters), csv = data))
            notify(if (cut) "Salvato in archivio, ma i dati erano troppi e sono stati troncati" else "Salvato in archivio")
        }
    }

    override fun delete(id: Long) { scope.launch { dao.delete(id) } }
    override fun setLessonCompleted(lesson: String, completed: Boolean) {
        scope.launch { if (completed) dao.complete(LessonEntity(lesson, System.currentTimeMillis())) else dao.reopen(lesson) }
    }
}
