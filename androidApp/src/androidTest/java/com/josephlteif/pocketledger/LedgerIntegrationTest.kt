package com.josephlteif.pocketledger

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class LedgerIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @get:Rule
    val migrations = MigrationTestHelper(instrumentation, LedgerDatabase::class.java)

    @Test fun archiveLargerThanCursorWindowPreservesUnicode() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        try {
            val archive = LedgerArchiveEntity(json = """{"note":"${"abc💰".repeat(400_000)}"}""")
            db.ledger().insert(archive)
            assertEquals(archive, db.ledger().archive())
        } finally {
            db.close()
        }
    }

    @Test fun photoDecodeBoundsLargeReceiptImages() {
        val source = android.graphics.Bitmap.createBitmap(3200, 800, android.graphics.Bitmap.Config.ARGB_8888)
        val output = java.io.ByteArrayOutputStream()
        source.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
        source.recycle()
        val decoded = receiptBitmap(output.toByteArray())
        assertEquals(1600, decoded.width)
        assertEquals(400, decoded.height)
        decoded.recycle()
    }

    @Test fun upgradesPreserveExistingRecords() {
        for (version in 1..9) {
            val name = "upgrade-test-$version"
            migrations.createDatabase(name, version).apply {
                execSQL("INSERT INTO LedgerAccount(id,name,currency,openingMinor) VALUES ('a','Cash','USD',10000)")
                execSQL("INSERT INTO LedgerEntry(id,accountId,amountMinor,isExpense,note,createdAt) VALUES ('e','a',350,1,'Lunch',1)")
                close()
            }
            migrations.runMigrationsAndValidate(name, 10, true, MIGRATION_1_2, MIGRATION_2_3,
                MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8,
                MIGRATION_8_9, MIGRATION_9_10).apply {
                query("SELECT openingMinor - amountMinor FROM LedgerAccount JOIN LedgerEntry ON accountId = LedgerAccount.id").use {
                    assertTrue(it.moveToFirst())
                    assertEquals(9650L, it.getLong(0))
                }
                close()
            }
        }
    }

    @Test fun failedRestoreRollsBackAndReceiptSurvivesReopen() = runBlocking {
        val name = "restore-rollback-test"
        context.deleteDatabase(name)
        val snapshot = LedgerSnapshot(
            accounts = listOf(LedgerAccount("a", "Cash", "USD", 10000)),
            entries = listOf(LedgerEntry("e", "a", 350, true, "Lunch", 1)),
            receipts = listOf(LedgerReceiptEntity("r", "e", "receipt.jpg", "image/jpeg", byteArrayOf(1, 2, 3))),
        )
        var db = Room.databaseBuilder(context, LedgerDatabase::class.java, name).build()
        try {
            val failed = runCatching {
                db.withTransaction {
                    db.ledger().insertBackup(snapshot)
                    error("Interrupted before commit")
                }
            }
            assertEquals("Interrupted before commit", failed.exceptionOrNull()?.message)
            assertTrue(db.ledger().accounts().isEmpty())
            assertTrue(db.ledger().receipts().isEmpty())
            db.withTransaction { db.ledger().insertBackup(snapshot) }
            db.close()
            db = Room.databaseBuilder(context, LedgerDatabase::class.java, name).build()
            assertArrayEquals(snapshot.receipts.single().bytes, db.ledger().receipts().single().bytes)
            db.ledger().delete(snapshot.entries.single())
            assertTrue(db.ledger().receipts().isEmpty())
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun legacyPinMigratesAndPersistsWithoutPlaintext() {
        check(context.packageName.endsWith(".integration")) { "Use -PledgerDeviceTests" }
        val prefs = context.getSharedPreferences("pocket_ledger_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString("app_lock_pin", "0421").commit()
        val lock = LedgerLock(context)
        assertTrue(lock.enabled)
        assertFalse(prefs.contains("app_lock_pin"))
        assertFalse(lock.verify("1234"))
        assertTrue(LedgerLock(context).verify("0421"))
        repeat(5) { assertFalse(lock.verify("0000")) }
        assertFalse(lock.verify("0421"))
        assertTrue(lock.update(null, false))
        assertFalse(LedgerLock(context).enabled)
    }

    @Test fun swiftBundleRestoresIntoEmptyRoomLedger() = runBlocking {
        val json = instrumentation.context.assets.open("ios-bundle.json").bufferedReader().use { it.readText() }
        val ledger = requireNotNull(parseV1BackupJson(json))
        val db = Room.inMemoryDatabaseBuilder(context, LedgerDatabase::class.java).build()
        try {
            val dao = db.ledger()
            db.withTransaction { dao.insertBackup(ledger) }
            val accounts = dao.accounts()
            val entries = dao.entries()
            assertEquals(ledger.accounts, accounts)
            assertEquals(ledger.entries.toSet(), entries.toSet())
            assertEquals(6750L, LedgerSnapshot(accounts, entries).balances?.get(accounts.single().id))
            assertEquals(ledger.budgetLimits, dao.budgetLimits())
            assertEquals(ledger.budgetHistory, dao.budgetHistory())
            assertEquals(ledger.loans, dao.loans())
            assertEquals(ledger.schedules, dao.schedules())
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), dao.receipts().single().bytes)
        } finally {
            db.close()
        }
    }
}
