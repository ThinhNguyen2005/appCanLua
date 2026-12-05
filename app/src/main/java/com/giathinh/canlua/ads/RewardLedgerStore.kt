package com.giathinh.canlua.ads

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class RewardGrantStatus {
    GRANTED,
    DUPLICATE_IGNORED,
    INVALID_REQUEST,
}

data class RewardGrantResult(
    val status: RewardGrantStatus,
    val transactionId: String,
    val totalBalance: Int,
)

/**
 * Idempotent reward ledger. Earned rewards remain preserved even if ad caps or configs roll back.
 * Only verified reward-earned signals (never ad dismissal, clicks, or paid events) may invoke grant.
 */
interface RewardLedgerStore {
    fun grantIfEligible(
        transactionId: String,
        placement: String,
        rewardType: String,
        amount: Int,
    ): RewardGrantResult

    fun hasTransaction(transactionId: String): Boolean
    fun balanceFor(rewardType: String): Int
}

internal class RewardLedgerEngine(
    private val hasTx: (String) -> Boolean,
    private val getBalance: (String) -> Int,
    private val commitGrant: (txId: String, rewardType: String, nextBalance: Int) -> Unit,
) {
    private val lock = Any()

    fun grantIfEligible(
        transactionId: String,
        @Suppress("UNUSED_PARAMETER") placement: String,
        rewardType: String,
        amount: Int,
    ): RewardGrantResult = synchronized(lock) {
        val cleanTx = transactionId.trim()
        val cleanType = rewardType.trim()
        if (cleanTx.isEmpty() || cleanType.isEmpty() || amount <= 0) {
            return RewardGrantResult(
                status = RewardGrantStatus.INVALID_REQUEST,
                transactionId = cleanTx,
                totalBalance = if (cleanType.isEmpty()) 0 else getBalance(cleanType),
            )
        }
        if (hasTx(cleanTx)) {
            return RewardGrantResult(
                status = RewardGrantStatus.DUPLICATE_IGNORED,
                transactionId = cleanTx,
                totalBalance = getBalance(cleanType),
            )
        }
        val nextBalance = getBalance(cleanType) + amount
        commitGrant(cleanTx, cleanType, nextBalance)
        return RewardGrantResult(
            status = RewardGrantStatus.GRANTED,
            transactionId = cleanTx,
            totalBalance = nextBalance,
        )
    }
}

class InMemoryRewardLedgerStore : RewardLedgerStore {
    private val transactions = linkedSetOf<String>()
    private val balances = mutableMapOf<String, Int>()

    private val engine = RewardLedgerEngine(
        hasTx = { it in transactions },
        getBalance = { balances[it] ?: 0 },
        commitGrant = { txId, rewardType, nextBalance ->
            transactions.add(txId)
            balances[rewardType] = nextBalance
        },
    )

    override fun grantIfEligible(
        transactionId: String,
        placement: String,
        rewardType: String,
        amount: Int,
    ): RewardGrantResult = engine.grantIfEligible(transactionId, placement, rewardType, amount)

    override fun hasTransaction(transactionId: String): Boolean =
        synchronized(transactions) { transactionId.trim() in transactions }

    override fun balanceFor(rewardType: String): Int =
        synchronized(balances) { balances[rewardType.trim()] ?: 0 }
}

@Singleton
class PrefsRewardLedgerStore @Inject constructor(
    @ApplicationContext context: Context,
) : RewardLedgerStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val engine = RewardLedgerEngine(
        hasTx = { tx -> tx in readTransactions() },
        getBalance = { type -> prefs.getInt(balanceKey(type), 0) },
        commitGrant = { txId, rewardType, nextBalance ->
            val updated = readTransactions().toMutableSet().apply { add(txId) }
            prefs.edit()
                .putStringSet(KEY_TRANSACTIONS, updated)
                .putInt(balanceKey(rewardType), nextBalance)
                .apply()
        },
    )

    override fun grantIfEligible(
        transactionId: String,
        placement: String,
        rewardType: String,
        amount: Int,
    ): RewardGrantResult = engine.grantIfEligible(transactionId, placement, rewardType, amount)

    override fun hasTransaction(transactionId: String): Boolean =
        transactionId.trim() in readTransactions()

    override fun balanceFor(rewardType: String): Int =
        prefs.getInt(balanceKey(rewardType.trim()), 0)

    private fun readTransactions(): Set<String> =
        prefs.getStringSet(KEY_TRANSACTIONS, emptySet()).orEmpty()

    private fun balanceKey(rewardType: String): String = "balance_$rewardType"

    companion object {
        private const val PREFS_NAME = "canlua_reward_ledger"
        private const val KEY_TRANSACTIONS = "tx_ids"
    }
}
