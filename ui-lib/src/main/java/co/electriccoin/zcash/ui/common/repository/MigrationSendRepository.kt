package co.electriccoin.zcash.ui.common.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Whether a migration transfer is being sent, or its result is still on screen. In memory only. */
interface MigrationSendRepository {
    val isSending: Flow<Boolean>

    /** The current value of [isSending]. */
    val isSendingNow: Boolean

    /** Counts per [owner], because a new send screen can open before the previous one is gone. */
    fun hold(owner: Any)

    fun release(owner: Any)
}

class MigrationSendRepositoryImpl : MigrationSendRepository {
    private val owners = MutableStateFlow<Set<Any>>(emptySet())

    override val isSending: Flow<Boolean> = owners.map { it.isNotEmpty() }.distinctUntilChanged()

    override val isSendingNow: Boolean get() = owners.value.isNotEmpty()

    override fun hold(owner: Any) = owners.update { it + owner }

    override fun release(owner: Any) = owners.update { it - owner }
}
