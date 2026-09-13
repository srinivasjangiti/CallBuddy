package com.callvault.pro.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ValidationResultDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: ValidationResultDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = db.validationResultDao()
    }

    @After
    fun tearDown() { db.close() }

    private fun makeEntity(ts: Long = System.currentTimeMillis()) = ValidationResultEntity(
        timestampMs = ts,
        manufacturer = "Xiaomi",
        brand = "Redmi",
        model = "Note 12 Pro 5G",
        romIdentifier = "MIUI 14",
        probeResultsJson = """[{"source":"AUDIO_RECORD_VOICE_RECOGNITION","verdict":"WORKS","detail":"OK","rms":280.0}]""",
        selectedEngineId = "xiaomi_voice_recognition",
        confidenceScore = 0.72f
    )

    @Test
    fun insertAndGetLatestReturnsNewest() = runTest {
        val old = System.currentTimeMillis() - 5000L
        val now = System.currentTimeMillis()
        dao.insert(makeEntity(old))
        dao.insert(makeEntity(now))
        val latest = dao.getLatest()
        assertNotNull(latest)
        assertEquals(now, latest?.timestampMs)
    }

    @Test
    fun deleteOlderThanRemovesStaleEntries() = runTest {
        val old = System.currentTimeMillis() - 10_000L
        val recent = System.currentTimeMillis()
        dao.insert(makeEntity(old))
        dao.insert(makeEntity(recent))
        dao.deleteOlderThan(recent - 5000L)
        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals(recent, all.first().timestampMs)
    }

    @Test
    fun getLatestReturnsNullWhenEmpty() = runTest {
        val latest = dao.getLatest()
        assertNull(latest)
    }
}
