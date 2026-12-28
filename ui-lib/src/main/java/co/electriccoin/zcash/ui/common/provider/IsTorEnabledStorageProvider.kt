package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.preference.EncryptedPreferenceProvider
import co.electriccoin.zcash.preference.model.entry.PreferenceKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update

/**
 * Whether Tor is on right now: the stored setting, except that a Tor that is on reads as off after
 * [turnOffForSession]. [get] and [observe] give this effective value, [getStored] the setting itself. Null means that
 * the user has not chosen yet. [store] and [clear] are explicit choices, so they also end the session override.
 */
interface IsTorEnabledStorageProvider : NullableBooleanStorageProvider {
    /** The persisted setting, whatever this session overrides. */
    suspend fun getStored(): Boolean?

    /** Whether Tor is off only because of [turnOffForSession], while the setting itself is on. */
    fun observeIsOffForSession(): Flow<Boolean>

    /** Stands for the last [turnOffForSession] while it is in effect, otherwise null. */
    val offSession: Any?

    /** Turns Tor off until the app session ends. Kept in memory only and never persisted. */
    fun turnOffForSession()

    /**
     * Ends the [turnOffForSession] that [offSession] stood for, so that the stored setting applies again. Does nothing
     * when Tor was turned off anew since.
     */
    fun endSession(offSession: Any)
}

class IsTorEnabledStorageProviderImpl(
    preferenceHolder: EncryptedPreferenceProvider,
) : IsTorEnabledStorageProvider {
    private val stored = StoredIsTorEnabledProvider(preferenceHolder)

    private val currentOffSession = MutableStateFlow<Any?>(null)

    override val offSession: Any? get() = currentOffSession.value

    override suspend fun get(): Boolean? = effective(stored.get(), offSession)

    override fun observe(): Flow<Boolean?> =
        combine(stored.observe(), currentOffSession, ::effective).distinctUntilChanged()

    override suspend fun getStored(): Boolean? = stored.get()

    override suspend fun store(amount: Boolean) {
        stored.store(amount)
        currentOffSession.update { null }
    }

    override suspend fun clear() {
        stored.clear()
        currentOffSession.update { null }
    }

    override fun observeIsOffForSession(): Flow<Boolean> =
        combine(stored.observe(), currentOffSession) { stored, offSession -> stored == true && offSession != null }
            .distinctUntilChanged()

    override fun turnOffForSession() = currentOffSession.update { Any() }

    override fun endSession(offSession: Any) = currentOffSession.update { if (it === offSession) null else it }

    private fun effective(
        stored: Boolean?,
        offSession: Any?
    ): Boolean? = if (stored == true && offSession != null) false else stored
}

private class StoredIsTorEnabledProvider(
    override val preferenceHolder: EncryptedPreferenceProvider,
) : BaseNullableBooleanStorageProvider(
        key = PreferenceKey("is_tor_Enabled"),
    )
