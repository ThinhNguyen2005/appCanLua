package com.giathinh.canlua.repository

import com.giathinh.canlua.data.firestore.FirestoreCard
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FirestoreRepositoryTest {

    private lateinit var firestore: FirebaseFirestore
    private lateinit var auth: FirebaseAuth
    private lateinit var repository: FirestoreRepository

    @Before
    fun setup() {
        firestore = mockk(relaxed = true)
        auth = mockk(relaxed = true)
        repository = FirestoreRepository(firestore = firestore, auth = auth)
    }

    @Test
    fun `getAllCards fails closed when user is not logged in`() = runTest {
        every { auth.currentUser } returns null

        val result = repository.getAllCards()

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.collection(any()) }
    }

    @Test
    fun `getAllWeightEntries fails closed when user is not logged in`() = runTest {
        every { auth.currentUser } returns null

        val result = repository.getAllWeightEntries()

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.collection(any()) }
    }

    @Test
    fun `getAllTransactions fails closed when user is not logged in`() = runTest {
        every { auth.currentUser } returns null

        val result = repository.getAllTransactions()

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.collection(any()) }
    }

    @Test
    fun `getWeightEntriesByCardId fails closed when user is not logged in`() = runTest {
        every { auth.currentUser } returns null

        val result = repository.getWeightEntriesByCardId("card-1")

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.collection(any()) }
    }

    @Test
    fun `getTransactionsByCardId fails closed when user is not logged in`() = runTest {
        every { auth.currentUser } returns null

        val result = repository.getTransactionsByCardId("card-1")

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.collection(any()) }
    }

    @Test
    fun `syncCard fails closed when user is not logged in`() = runTest {
        every { auth.currentUser } returns null

        val result = repository.syncCard(FirestoreCard(id = "card-1", name = "Test"))

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.collection(any()) }
    }

    @Test
    fun `executeBatchSync rejects mismatched ownerUid`() = runTest {
        val user = mockk<FirebaseUser>()
        every { user.uid } returns "uid-a"
        every { auth.currentUser } returns user

        val result = repository.executeBatchSync(
            cards = emptyList(),
            weightEntries = emptyList(),
            transactions = emptyList(),
            newCardsCount = 0,
            ownerUid = "uid-b"
        )

        assertTrue(result.isFailure)
        verify(exactly = 0) { firestore.batch() }
    }

    @Test
    fun `getAllCards scopes query strictly to current userId`() = runTest {
        val user = mockk<FirebaseUser>()
        every { user.uid } returns "uid-123"
        every { auth.currentUser } returns user

        val cardsCollection = mockk<CollectionReference>()
        val filteredQuery = mockk<Query>()
        val snapshot = mockk<QuerySnapshot>()
        every { snapshot.documents } returns emptyList()
        every { firestore.collection("cards") } returns cardsCollection
        every { cardsCollection.whereEqualTo("userId", "uid-123") } returns filteredQuery
        every { filteredQuery.get() } returns Tasks.forResult(snapshot)

        val result = repository.getAllCards()

        assertTrue(result.isSuccess)
        verify(exactly = 1) { cardsCollection.whereEqualTo("userId", "uid-123") }
    }
}
