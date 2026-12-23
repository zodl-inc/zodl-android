package co.electriccoin.zcash.ui.common.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Whether the PQ spending warning (MOB-2986) was already answered with Continue Anyway for the Pay or Swap being
 * quoted, so the quote's Confirm never shows it a second time for the same transaction.
 */
interface TPQSpendWarningRepository {
    /**
     * True once the input screen's warning, or the quote's Confirm warning, was answered with Continue Anyway for the
     * current Review or Get a Quote tap; every new tap on the input screen sets it again.
     */
    val isWarned: StateFlow<Boolean>

    fun setWarned(isWarned: Boolean)
}

class TPQSpendWarningRepositoryImpl : TPQSpendWarningRepository {
    override val isWarned = MutableStateFlow(false)

    override fun setWarned(isWarned: Boolean) = this.isWarned.update { isWarned }
}
