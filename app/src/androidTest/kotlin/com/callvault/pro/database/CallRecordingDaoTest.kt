package com.callvault.pro.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.callvault.pro.domain.model.RecordingQuality
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CallRecordingDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: CallRecordingDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = db.callRecordingDao()
    }

    @After
    fun tearDown() { db.close() }

    private fun makeEntity(
        phoneNumber: String = "+911234567890",
        quality: String = RecordingQuality.SUCCESS.name,
        success: Boolean = true
    ) = CallRecordingEntity(
        contactName = "Test Contact",
        phoneNumber = phoneNumber,
        callType = "INCOMING",
        timestamp = System.currentTimeMillis(),
        duration = 60L,
        filePath = "/data/test/${phoneNumber.filter { it.isDigit() }}.m4a",
        fileSize = 102400L,
        recordingSuccessful = success,
        quality = quality,
        qualityReason = "Test",
        peakRms = 350.0,
        averageRms = 220.0
    )

    @Test
    fun insertAndRetrieveById() = runTest {
        val id = dao.insert(makeEntity())
        assertTrue("Insert should return a positive ID", id > 0)
        val retrieved = dao.getById(id)
        assertNotNull(retrieved)
        assertEquals("+911234567890", retrieved?.phoneNumber)
    }

    @Test
    fun observeAllReturnsInsertedEntries() = runTest {
        dao.insert(makeEntity("+911111111111"))
        dao.insert(makeEntity("+912222222222"))
        val all = dao.observeAll().first()
        assertEquals(2, all.size)
    }

    @Test
    fun deleteRemovesEntry() = runTest {
        val id = dao.insert(makeEntity())
        val entity = dao.getById(id)!!
        dao.delete(entity)
        assertNull(dao.getById(id))
    }

    @Test
    fun updateHealthPersistsNewValues() = runTest {
        val id = dao.insert(makeEntity(quality = RecordingQuality.FAILED.name, success = false))
        dao.updateHealth(
            id = id,
            quality = RecordingQuality.SUCCESS.name,
            reason = "Recovered",
            peakRms = 500.0,
            avgRms = 300.0,
            fileSize = 204800L,
            duration = 90L,
            success = true
        )
        val updated = dao.getById(id)
        assertEquals(RecordingQuality.SUCCESS.name, updated?.quality)
        assertEquals(90L, updated?.duration)
        assertTrue(updated?.recordingSuccessful == true)
    }

    @Test
    fun findByFilePathReturnsMostRecent() = runTest {
        val path = "/data/test/call.m4a"
        dao.insert(makeEntity().copy(filePath = path))
        val found = dao.findByFilePath(path)
        assertNotNull(found)
        assertEquals(path, found?.filePath)
    }

    @Test
    fun deleteByIdsRemovesMultipleEntries() = runTest {
        val id1 = dao.insert(makeEntity("+910000000001"))
        val id2 = dao.insert(makeEntity("+910000000002"))
        dao.insert(makeEntity("+910000000003"))
        dao.deleteByIds(listOf(id1, id2))
        assertEquals(1, dao.observeAll().first().size)
    }

    @Test
    fun observeTotalStorageBytesAggregatesCorrectly() = runTest {
        dao.insert(makeEntity().copy(fileSize = 100_000L))
        dao.insert(makeEntity().copy(fileSize = 200_000L))
        val total = dao.observeTotalStorageBytes().first()
        assertEquals(300_000L, total)
    }
}
