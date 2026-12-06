package com.giathinh.canlua.repository

import com.giathinh.canlua.data.firestore.FirestoreCard
import com.giathinh.canlua.data.firestore.FirestoreTransaction
import com.giathinh.canlua.data.firestore.FirestoreWeightEntry
import com.giathinh.canlua.util.AccountQuotaSnapshot
import com.giathinh.canlua.util.PremiumQuotaLogic
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
@Suppress("TooManyFunctions")
class FirestoreRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    private val userId: String?
        get() = auth.currentUser?.uid

    // Cards collection
    private val cardsCollection
        get() = firestore.collection("cards")

    // Weight entries collection
    private val weightEntriesCollection
        get() = firestore.collection("weightEntries")

    // Transactions collection
    private val transactionsCollection
        get() = firestore.collection("transactions")

    fun generateCardId(): String = cardsCollection.document().id
    fun generateWeightEntryId(): String = weightEntriesCollection.document().id
    fun generateTransactionId(): String = transactionsCollection.document().id

    suspend fun executeBatchSync(
        cards: List<FirestoreCard>,
        weightEntries: List<FirestoreWeightEntry>,
        transactions: List<FirestoreTransaction>,
        newCardsCount: Int,
        ownerUid: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val currentUid = userId
            if (currentUid.isNullOrBlank() || ownerUid.isBlank() || ownerUid != currentUid) {
                return@withContext Result.failure(IllegalStateException("User session mismatch or not logged in"))
            }

            val batch = firestore.batch()
            val now = System.currentTimeMillis()

            // Add cards
            cards.forEach { card ->
                val docRef = cardsCollection.document(card.id)
                batch.set(docRef, card.copy(userId = currentUid, syncTimestamp = now))
            }

            // Add weight entries
            weightEntries.forEach { entry ->
                val docRef = weightEntriesCollection.document(entry.id)
                batch.set(docRef, entry.copy(userId = currentUid, syncTimestamp = now))
            }

            // Add transactions
            transactions.forEach { tx ->
                val docRef = transactionsCollection.document(tx.id)
                batch.set(docRef, tx.copy(userId = currentUid, syncTimestamp = now))
            }

            // Increment profile cardCount if there are new cards (merge avoids failing when profile doc does not exist yet)
            if (newCardsCount > 0) {
                val profileRef = firestore.collection("profiles").document(currentUid)
                batch.set(
                    profileRef,
                    mapOf("uid" to currentUid, "cardCount" to FieldValue.increment(newCardsCount.toLong())),
                    SetOptions.merge()
                )
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ========== Card Operations ==========

    suspend fun syncCard(card: FirestoreCard): Result<String> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            val cardWithUser = card.copy(
                userId = uid,
                syncTimestamp = System.currentTimeMillis()
            )
            val docRef = if (card.id.isNotEmpty()) {
                cardsCollection.document(card.id)
            } else {
                cardsCollection.document()
            }
            docRef.set(cardWithUser).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCardById(cardId: String): Result<FirestoreCard?> {
        return try {
            if (userId.isNullOrBlank()) {
                return Result.failure(IllegalStateException("User not logged in"))
            }
            val document = cardsCollection.document(cardId).get().await()
            if (document.exists()) {
                val card = document.toObject(FirestoreCard::class.java)
                Result.success(card)
            } else {
                Result.success(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllCards(): Result<List<FirestoreCard>> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))

            val snapshot = cardsCollection
                .whereEqualTo("userId", uid)
                .get()
                .await()
            val cards = snapshot.documents.mapNotNull { it.toObject(FirestoreCard::class.java) }
            Result.success(cards)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCard(cardId: String): Result<Unit> {
        return try {
            if (userId.isNullOrBlank()) {
                return Result.failure(IllegalStateException("User not logged in"))
            }
            cardsCollection.document(cardId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ========== Weight Entry Operations ==========

    suspend fun syncWeightEntry(weightEntry: FirestoreWeightEntry): Result<String> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            val entryWithUser = weightEntry.copy(
                userId = uid,
                syncTimestamp = System.currentTimeMillis()
            )
            val docRef = if (weightEntry.id.isNotEmpty()) {
                weightEntriesCollection.document(weightEntry.id)
            } else {
                weightEntriesCollection.document()
            }
            docRef.set(entryWithUser).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getWeightEntriesByCardId(cardId: String): Result<List<FirestoreWeightEntry>> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            // NOTE: Sort client-side để tránh composite index (whereEqualTo + orderBy).
            val snapshot = weightEntriesCollection
                .whereEqualTo("userId", uid)
                .whereEqualTo("cardId", cardId)
                .get()
                .await()
            val entries = snapshot.documents
                .mapNotNull { it.toObject(FirestoreWeightEntry::class.java) }
                .sortedByDescending { it.timestamp }
            Result.success(entries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteWeightEntry(entryId: String): Result<Unit> {
        return try {
            if (userId.isNullOrBlank()) {
                return Result.failure(IllegalStateException("User not logged in"))
            }
            weightEntriesCollection.document(entryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllWeightEntries(): Result<List<FirestoreWeightEntry>> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))

            val snapshot = weightEntriesCollection
                .whereEqualTo("userId", uid)
                .get()
                .await()
            val entries = snapshot.documents.mapNotNull { it.toObject(FirestoreWeightEntry::class.java) }
            Result.success(entries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ========== Transaction Operations ==========

    suspend fun syncTransaction(transaction: FirestoreTransaction): Result<String> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            val transactionWithUser = transaction.copy(
                userId = uid,
                syncTimestamp = System.currentTimeMillis()
            )
            val docRef = if (transaction.id.isNotEmpty()) {
                transactionsCollection.document(transaction.id)
            } else {
                transactionsCollection.document()
            }
            docRef.set(transactionWithUser).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getTransactionsByCardId(cardId: String): Result<List<FirestoreTransaction>> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            // NOTE: Bỏ .orderBy("date") server-side để tránh composite index requirement.
            // Sort client-side — 1 card thường có vài chục transactions, perf không vấn đề.
            val snapshot = transactionsCollection
                .whereEqualTo("userId", uid)
                .whereEqualTo("cardId", cardId)
                .get()
                .await()
            val transactions = snapshot.documents
                .mapNotNull { it.toObject(FirestoreTransaction::class.java) }
                .sortedByDescending { it.date }
            Result.success(transactions)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteTransaction(transactionId: String): Result<Unit> {
        return try {
            if (userId.isNullOrBlank()) {
                return Result.failure(IllegalStateException("User not logged in"))
            }
            transactionsCollection.document(transactionId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getAllTransactions(): Result<List<FirestoreTransaction>> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))

            val snapshot = transactionsCollection
                .whereEqualTo("userId", uid)
                .get()
                .await()
            val transactions = snapshot.documents.mapNotNull { it.toObject(FirestoreTransaction::class.java) }
            Result.success(transactions)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ========== Trader Operations (Phase 2.4) ==========

    /**
     * (lockedByTraderId == uid).
     */
    fun observeMyTraderCards(): Flow<List<FirestoreCard>> = callbackFlow {
        val uid = userId
        if (uid == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        // NOTE: Bỏ .orderBy("date") server-side để tránh yêu cầu composite index
        // (whereEqualTo + orderBy ở field khác → Firestore bắt buộc composite index).
        // Sort client-side vì 1 trader chỉ có vài chục/trăm card đã verify.
        val registration: ListenerRegistration = cardsCollection
            .whereEqualTo("lockedByTraderId", uid)
            .addSnapshotListener(Dispatchers.IO.asExecutor(), MetadataChanges.EXCLUDE) { snapshot, error ->
                if (error != null) {
                    // Không crash app — trả emptyList, để UI tự hiển thị empty state.
                    trySend(emptyList())
                    return@addSnapshotListener
                }
                val cards = snapshot?.documents
                    ?.mapNotNull { it.toObject(FirestoreCard::class.java) }
                    .orEmpty()
                    .sortedByDescending { it.date }
                trySend(cards)
            }
        awaitClose { registration.remove() }
    }.distinctUntilChanged()

    /**
     * Realtime stream transactions thuộc về list cardId của trader.
     * Chunk 10 ID/query để giữ tổng số lệnh get() trong Firestore Security Rules dưới ngưỡng giới hạn.
     */
    fun observeTransactionsForCards(cardIds: List<String>): Flow<List<FirestoreTransaction>> = callbackFlow {
        if (cardIds.isEmpty() || userId.isNullOrBlank()) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val chunks = cardIds.distinct().chunked(10)
        val latestByChunk = MutableList(chunks.size) { emptyList<FirestoreTransaction>() }
        val registrations = mutableListOf<ListenerRegistration>()

        chunks.forEachIndexed { index, chunk ->
            val registration = transactionsCollection
                .whereIn("cardId", chunk)
                .addSnapshotListener(Dispatchers.IO.asExecutor(), MetadataChanges.EXCLUDE) { snapshot, error ->
                    latestByChunk[index] = if (error != null) {
                        emptyList()
                    } else {
                        snapshot?.documents
                            ?.mapNotNull { it.toObject(FirestoreTransaction::class.java) }
                            .orEmpty()
                    }
                    trySend(latestByChunk.flatten().sortedByDescending { it.date })
                }
            registrations += registration
        }

        awaitClose { registrations.forEach { it.remove() } }
    }.distinctUntilChanged()

    // ========== Analytics Counter Operations ==========

    suspend fun incrementAiQueryCount(): Result<Unit> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            firestore.collection("profiles").document(uid)
                .set(
                    mapOf("uid" to uid, "aiQueryCount" to FieldValue.increment(1)),
                    SetOptions.merge()
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun incrementCardCount(): Result<Unit> {
        return try {
            val uid = userId?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("User not logged in"))
            firestore.collection("profiles").document(uid)
                .set(
                    mapOf("uid" to uid, "cardCount" to FieldValue.increment(1)),
                    SetOptions.merge()
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchAccountQuotaSnapshot(uid: String): AccountQuotaSnapshot? {
        if (uid.isBlank()) return null
        return try {
            val doc = firestore.collection("profiles").document(uid).get().await()
            if (!doc.exists()) return null
            val eaGrantedAt = (doc.getLong("earlyAdopterGrantedAt") ?: 0L).coerceAtLeast(0L)
            val dailyCreatedDate = doc.getString("dailyCreatedDate")
            val dailyCreatedCount = (doc.getLong("dailyCreatedCount") ?: 0L).toInt().coerceAtLeast(0)
            val aiDailyDate = doc.getString("aiDailyDate")
            val aiDailyCount = (doc.getLong("aiDailyCount") ?: 0L).toInt().coerceAtLeast(0)
            val roleSwitchCount = (doc.getLong("roleSwitchCount") ?: 0L).toInt().coerceAtLeast(0)
            val rawSeasons = doc.get("analyzedSeasons") as? List<*>
            val analyzedSeasons = rawSeasons
                ?.mapNotNull { it as? String }
                ?.filter { it.isNotBlank() }
                ?.take(PremiumQuotaLogic.MAX_SYNCED_SEASONS)
                ?.toSet()
                ?: emptySet()

            AccountQuotaSnapshot(
                earlyAdopterGrantedAtMs = eaGrantedAt,
                dailyCreatedDate = dailyCreatedDate,
                dailyCreatedCount = dailyCreatedCount,
                aiDailyDate = aiDailyDate,
                aiDailyCount = aiDailyCount,
                roleSwitchCount = roleSwitchCount,
                analyzedSeasons = analyzedSeasons,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun pushAccountQuotaSnapshot(uid: String, snapshot: AccountQuotaSnapshot): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("Blank uid"))
        return try {
            val payload = mutableMapOf<String, Any>(
                "uid" to uid,
                "dailyCreatedCount" to snapshot.dailyCreatedCount.coerceAtLeast(0),
                "aiDailyCount" to snapshot.aiDailyCount.coerceAtLeast(0),
                "roleSwitchCount" to snapshot.roleSwitchCount.coerceAtLeast(0),
                "analyzedSeasons" to snapshot.analyzedSeasons.take(PremiumQuotaLogic.MAX_SYNCED_SEASONS),
            )
            snapshot.dailyCreatedDate?.take(DATE_KEY_MAX_LEN)?.let { payload["dailyCreatedDate"] = it }
            snapshot.aiDailyDate?.take(DATE_KEY_MAX_LEN)?.let { payload["aiDailyDate"] = it }
            if (snapshot.earlyAdopterGrantedAtMs > 0L) {
                payload["earlyAdopterGrantedAt"] = snapshot.earlyAdopterGrantedAtMs
            }

            firestore.collection("profiles").document(uid)
                .set(payload, SetOptions.merge())
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private companion object {
        const val DATE_KEY_MAX_LEN = 16
    }
}


