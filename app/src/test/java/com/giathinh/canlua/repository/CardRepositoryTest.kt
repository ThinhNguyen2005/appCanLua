package com.giathinh.canlua.repository

import com.giathinh.canlua.data.dao.CardDao
import com.giathinh.canlua.data.dao.TransactionDao
import com.giathinh.canlua.data.dao.WeightEntryDao
import com.giathinh.canlua.data.dao.DeletedCardDao
import com.giathinh.canlua.data.database.AppDatabase
import com.giathinh.canlua.data.model.Card
import com.giathinh.canlua.data.model.WeightEntry
import com.giathinh.canlua.data.model.Transaction
import com.giathinh.canlua.data.model.TransactionType
import com.giathinh.canlua.util.CccdCrypto
import com.google.firebase.auth.FirebaseUser
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import androidx.room.withTransaction
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

class CardRepositoryTest {

    private val cardDao        = mockk<CardDao>(relaxed = true)
    private val weightEntryDao = mockk<WeightEntryDao>(relaxed = true)
    private val transactionDao = mockk<TransactionDao>(relaxed = true)
    private val deletedCardDao = mockk<DeletedCardDao>(relaxed = true)
    private val authManager    = mockk<AuthManager>(relaxed = true)
    private val db             = mockk<AppDatabase>(relaxed = true)

    private val firebaseUser = mockk<FirebaseUser> {
        every { uid } returns "user-123"
    }

    private val repository = CardRepository(
        db             = db,
        cardDao        = cardDao,
        weightEntryDao = weightEntryDao,
        transactionDao = transactionDao,
        deletedCardDao = deletedCardDao,
        authManager    = authManager
    )

    @Before
    fun setUp() {
        // withTransaction là suspend extension top-level trong androidx.room.
        // Dùng mockkStatic để stub: execute lambda ngay lập tức trong test coroutine.
        mockkStatic("androidx.room.RoomDatabaseKt")
        coEvery { db.withTransaction<Any?>(any()) } coAnswers {
            @Suppress("UNCHECKED_CAST")
            val block = secondArg<suspend () -> Any?>()
            block()
        }
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
    }

    @Test
    fun `insertCard should stamp ownerUid, lastModifiedMs and encrypt cccd`() = runTest {
        every { authManager.currentUser } returns firebaseUser
        
        val inputCard = Card(
            id = 0L,
            name = "Farmer A",
            cccd = "123456789",
            date = Date(1000L),
            ownerUid = "",
            lastModifiedMs = 0L
        )

        val cardSlot = slot<Card>()
        coEvery { cardDao.insertCard(capture(cardSlot)) } returns 42L

        val resultId = repository.insertCard(inputCard)

        assertEquals(42L, resultId)
        assertTrue(cardSlot.isCaptured)
        val captured = cardSlot.captured
        assertEquals("user-123", captured.ownerUid)
        assertTrue(captured.lastModifiedMs > 0L)
        // Verify CCCD is encrypted
        assertTrue(captured.cccd?.startsWith("v3:") == true)
        assertEquals("123456789", CccdCrypto.decrypt(captured.cccd, captured.ownerUid))
    }

    @Test
    fun `updateCard should update lastModifiedMs, encrypt cccd and preserve original transaction date`() = runTest {
        every { authManager.currentUser } returns firebaseUser
        
        val originalDate = Date(50000L)
        val inputCard = Card(
            id = 100L,
            name = "Farmer A",
            cccd = "123456789",
            date = originalDate,
            ownerUid = "user-123",
            lastModifiedMs = 10L
        )

        val cardSlot = slot<Card>()
        coEvery { cardDao.updateCard(capture(cardSlot)) } returns Unit

        repository.updateCard(inputCard)

        assertTrue(cardSlot.isCaptured)
        val captured = cardSlot.captured
        assertEquals(100L, captured.id)
        // Verify original date is preserved and NOT overwritten with System.currentTimeMillis()
        assertEquals(originalDate.time, captured.date.time)
        assertTrue(captured.lastModifiedMs > 10L)
        assertTrue(captured.cccd?.startsWith("v3:") == true)
        assertEquals("123456789", CccdCrypto.decrypt(captured.cccd, captured.ownerUid))
    }

    @Test
    fun `updateCardCalculations should update aggregates and preserve original transaction date`() = runTest {
        every { authManager.currentUser } returns firebaseUser

        val originalDate = Date(70000L)
        val originalCard = Card(
            id = 200L,
            name = "Farmer B",
            cccd = "987654321",
            date = originalDate,
            ownerUid = "user-123",
            lastModifiedMs = 10L,
            pricePerKg = 8000.0,
            moisturePercent = 15.0,
            bagWeight = 0.5      // 2 bao × 0.5 kg = 1.0 kg bì tổng
        )

        coEvery { cardDao.getCardById(200L, "user-123") } returns originalCard

        // 2 dòng cân: 100.5 + 99.5 = 200.0 kg thô
        val weightEntries = listOf(
            WeightEntry(id = 1L, cardId = 200L, weight = 100.5, bagWeight = 0.0, impurityWeight = 0.0, netWeight = 0.0, timestamp = 1000L),
            WeightEntry(id = 2L, cardId = 200L, weight = 99.5,  bagWeight = 0.0, impurityWeight = 0.0, netWeight = 0.0, timestamp = 2000L)
        )
        coEvery { weightEntryDao.getWeightEntriesByCardIdSync(200L) } returns weightEntries

        // RiceSettlement đọc paid/deposit trực tiếp từ transactionDao
        coEvery { transactionDao.getTotalPaidAmountByCardId(200L) }    returns 50000.0
        coEvery { transactionDao.getTotalDepositAmountByCardId(200L) } returns 10000.0

        val cardSlot = slot<Card>()
        coEvery { cardDao.updateCard(capture(cardSlot)) } returns Unit

        repository.updateCardCalculations(200L)

        // Entries phải được cập nhật bì/tạp chất/netWeight
        coVerify { weightEntryDao.updateWeightEntries(any()) }

        assertTrue(cardSlot.isCaptured)
        val captured = cardSlot.captured
        assertEquals(200L, captured.id)
        // Date gốc không bị ghi đè
        assertEquals(originalDate.time, captured.date.time)

        // totalWeight = tổng thô = 200.0 kg
        assertEquals(200.0, captured.totalWeight, 0.01)

        // RiceSettlement (UNIT = 100.0):
        //   raw = [10050, 9950] units, totalRaw = 20000
        //   bag = 100 units tổng (2 × 50), chia [50, 50]
        //   gross = [10000, 9900] units, totalGross = 19900
        //   moisture 15% → factor = 85/86 → totalNet = round(19900 × 85/86) = 19669
        //   netWeight = 196.69 kg
        assertEquals(196.69, captured.netWeight, 0.001)
        assertEquals(2, captured.bagCount)

        // amount = 19669 × 8000 / 100 = 1_573_520
        // remaining = 1_573_520 - 50_000 - 10_000 = 1_513_520
        assertEquals(1_573_520.0, captured.totalAmount, 1.0)
        assertEquals(1_513_520.0, captured.remainingAmount, 1.0)
        assertEquals(0.0, captured.overpaidAmount, 0.01)
    }

    @Test
    fun `addWeightEntryAndRecalc should return null and not insert when card is locked`() = runTest {
        every { authManager.currentUser } returns firebaseUser
        val lockedCard = Card(id = 300L, name = "Locked Farmer", date = Date(0L), ownerUid = "user-123", isLocked = true)
        coEvery { cardDao.getCardById(300L, "user-123") } returns lockedCard

        val count = repository.addWeightEntryAndRecalc(300L, 50.0)

        assertEquals(null, count)
        coVerify(exactly = 0) { weightEntryDao.insertWeightEntry(any()) }
    }

    @Test
    fun `addWeightEntryAndRecalc should insert entry, recalculate and return valid count`() = runTest {
        every { authManager.currentUser } returns firebaseUser
        val unlockedCard = Card(id = 400L, name = "Active Farmer", date = Date(0L), ownerUid = "user-123", isLocked = false, pricePerKg = 7000.0)
        coEvery { cardDao.getCardById(400L, "user-123") } returns unlockedCard
        coEvery { weightEntryDao.insertWeightEntry(any()) } returns 1L
        coEvery { weightEntryDao.getWeightEntriesByCardIdSync(400L) } returns listOf(
            WeightEntry(id = 1L, cardId = 400L, weight = 50.25)
        )
        coEvery { transactionDao.getTotalPaidAmountByCardId(400L) } returns 0.0
        coEvery { transactionDao.getTotalDepositAmountByCardId(400L) } returns 0.0
        coEvery { cardDao.updateCard(any()) } returns Unit

        val count = repository.addWeightEntryAndRecalc(400L, 50.25)

        assertEquals(1, count)
        coVerify(exactly = 1) { weightEntryDao.insertWeightEntry(any()) }
    }

    @Test
    fun `getCardsWithDetails should fetch details and decrypt CCCD`() = runTest {
        val encryptedCccd = CccdCrypto.encrypt("037092111222", "user-123")
        val card = Card(id = 1L, name = "Farmer", date = Date(0L), ownerUid = "user-123", cccd = encryptedCccd)
        val details = com.giathinh.canlua.data.model.CardWithDetails(card = card, entries = emptyList(), transactions = emptyList())
        coEvery { cardDao.getCardsWithDetails("user-123") } returns listOf(details)

        val result = repository.getCardsWithDetails("user-123")

        assertEquals(1, result.size)
        assertEquals("037092111222", result[0].card.cccd)
    }

    @Test
    fun `importBackupBatch should insert cards, entries, txs and update calculations atomically`() = runTest {
        coEvery { cardDao.insertCard(any()) } returns 500L
        coEvery { weightEntryDao.insertWeightEntry(any()) } returns 10L
        coEvery { transactionDao.insertTransaction(any()) } returns 20L
        coEvery { cardDao.getCardById(500L, "user-123") } returns Card(id = 500L, name = "Farmer", date = Date(0L), ownerUid = "user-123")

        val wrapper = com.giathinh.canlua.util.BackupManager.CardBackupWrapper(
            card = Card(id = 1L, name = "Imported", date = Date(0L)),
            entries = listOf(WeightEntry(id = 2L, cardId = 1L, weight = 50.0)),
            transactions = listOf(Transaction(id = 3L, cardId = 1L, amount = 1000.0, type = TransactionType.PAYMENT, date = Date(0L)))
        )

        val count = repository.importBackupBatch("user-123", listOf(wrapper))

        assertEquals(1, count)
        coVerify(exactly = 1) { cardDao.insertCard(match { it.ownerUid == "user-123" && it.id == 0L }) }
        coVerify(exactly = 1) { weightEntryDao.insertWeightEntry(match { it.cardId == 500L && it.id == 0L }) }
        coVerify(exactly = 1) { transactionDao.insertTransaction(match { it.cardId == 500L && it.id == 0L }) }
    }

    @Test
    fun `recalculatePulledCard preserves remoteLastModifiedMs instead of bumping clock`() = runTest {
        every { authManager.currentUser } returns firebaseUser
        val remoteModified = 1_700_000_123_456L
        val pulledCard = Card(
            id = 210L,
            name = "Pulled",
            date = Date(0L),
            ownerUid = "user-123",
            pricePerKg = 7_000.0,
            lastModifiedMs = remoteModified
        )
        coEvery { cardDao.getCardById(210L, "user-123") } returns pulledCard
        coEvery { weightEntryDao.getWeightEntriesByCardIdSync(210L) } returns listOf(
            WeightEntry(id = 1L, cardId = 210L, weight = 100.0)
        )
        coEvery { transactionDao.getTotalPaidAmountByCardId(210L) } returns 0.0
        coEvery { transactionDao.getTotalDepositAmountByCardId(210L) } returns 0.0
        val updatedSlot = slot<Card>()
        coEvery { cardDao.updateCard(capture(updatedSlot)) } returns Unit

        repository.recalculatePulledCard(210L, remoteModified)

        assertEquals(remoteModified, updatedSlot.captured.lastModifiedMs)
    }

    @Test
    fun `getAllCards reactively switches uid when authStateFlow emits new user`() = runTest {
        val userA = mockk<FirebaseUser> { every { uid } returns "uid-A" }
        val userB = mockk<FirebaseUser> { every { uid } returns "uid-B" }
        val authFlow = kotlinx.coroutines.flow.MutableStateFlow<FirebaseUser?>(userA)
        every { authManager.currentUser } returns userA
        every { authManager.authStateFlow } returns authFlow
        every { cardDao.getAllCards("uid-A") } returns flowOf(listOf(Card(id = 1L, name = "A", ownerUid = "uid-A", date = Date(0L))))
        every { cardDao.getAllCards("uid-B") } returns flowOf(listOf(Card(id = 2L, name = "B", ownerUid = "uid-B", date = Date(0L))))

        val emissions = mutableListOf<List<String>>()
        val job = launch(kotlinx.coroutines.Dispatchers.Unconfined) {
            repository.getAllCards().collect { list ->
                emissions.add(list.map { it.name })
            }
        }
        every { authManager.currentUser } returns userB
        authFlow.value = userB
        job.cancel()

        assertTrue(emissions.contains(listOf("A")))
        assertTrue(emissions.contains(listOf("B")))
    }
}
