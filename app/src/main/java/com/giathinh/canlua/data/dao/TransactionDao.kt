package com.giathinh.canlua.data.dao

import androidx.room.*
import com.giathinh.canlua.data.model.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE cardId = :cardId ORDER BY date DESC, id DESC")
    fun getTransactionsByCardId(cardId: Long): Flow<List<Transaction>>

    @Query("SELECT * FROM transactions WHERE cardId = :cardId AND operationId = :operationId LIMIT 1")
    suspend fun getByOperationId(cardId: Long, operationId: String): Transaction?

    @Insert
    suspend fun insertTransaction(transaction: Transaction): Long

    @Update
    suspend fun updateTransaction(transaction: Transaction)

    @Delete
    suspend fun deleteTransaction(transaction: Transaction)

    @Query("DELETE FROM transactions WHERE cardId = :cardId")
    suspend fun deleteTransactionsByCardId(cardId: Long)

    @Query("SELECT SUM(amount) FROM transactions WHERE cardId = :cardId AND type = 'PAYMENT'")
    suspend fun getTotalPaidAmountByCardId(cardId: Long): Double?

    @Query("SELECT SUM(amount) FROM transactions WHERE cardId = :cardId AND type = 'DEPOSIT'")
    suspend fun getTotalDepositAmountByCardId(cardId: Long): Double?

    // === Phase 4: Cross-device sync ===

    @Query("SELECT * FROM transactions WHERE firestoreId = :fsId LIMIT 1")
    suspend fun getByFirestoreId(fsId: String): Transaction?

    @Query("UPDATE transactions SET firestoreId = :fsId WHERE id = :localId")
    suspend fun updateFirestoreId(localId: Long, fsId: String)

    @Query("""
        SELECT COUNT(*) FROM transactions t
        INNER JOIN cards c ON t.cardId = c.id
        WHERE c.ownerUid = :uid AND (t.firestoreId IS NULL OR t.firestoreId = '')
    """)
    suspend fun countUnsyncedTransactionsForOwner(uid: String): Int
}

