package app.radiolab

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.radiolab.data.KnownDeviceEntity
import app.radiolab.data.LabDatabase
import app.radiolab.data.SessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LabDatabaseTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "migration-test.db"

    @After fun clean() { context.deleteDatabase(name) }

    @Test fun updateFromVersion1KeepsTheArchive() {
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile!!.mkdirs() }, null).use { db ->
            db.execSQL("CREATE TABLE experiments (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, created_millis INTEGER NOT NULL, kind TEXT NOT NULL, title TEXT NOT NULL, summary TEXT NOT NULL, measured INTEGER NOT NULL, parameters TEXT NOT NULL, csv TEXT NOT NULL)")
            db.execSQL("CREATE TABLE completed_lessons (id TEXT NOT NULL, completed_millis INTEGER NOT NULL, PRIMARY KEY(id))")
            db.execSQL("INSERT INTO experiments VALUES (7, 1000, 'BLE', 'Old', 'kept', 1, '{}', 'a,b')")
            db.execSQL("INSERT INTO completed_lessons VALUES ('carrier', 1000)")
            db.version = 1
        }
        val db = LabDatabase.open(context, name)
        try {
            runBlocking {
                val dao = db.dao()
                assertEquals(listOf("Old"), dao.experiments().first().map { it.title })
                assertEquals(listOf("carrier"), dao.lessons().first())

                dao.register(KnownDeviceEntity(alias = "Test", flipper = true), "C0:00:00:00:00:01", 1)
                val id = dao.knownDevices().first().single().id
                dao.add(SessionEntity(createdMillis = 1, deviceId = id, label = "A", address = "C0:00:00:00:00:01", distanceMeters = 1.0, samples = "1,-60", format = null, txPower = null, legacy = null))
                assertEquals(null, dao.sessions().first().single().legacy)
                dao.forget(id)
                assertEquals(0, dao.knownDevices().first().size + dao.knownAddresses().first().size + dao.sessions().first().size)
                assertEquals(1, dao.experiments().first().size)
            }
        } finally { db.close() }
    }
}
