package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.preference.EncryptedPreferenceProvider
import co.electriccoin.zcash.preference.api.PreferenceProvider
import co.electriccoin.zcash.preference.model.entry.PreferenceKey
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** MOB-1934: Tor can be off for the app session while the stored setting stays on. */
@OptIn(ExperimentalCoroutinesApi::class)
class IsTorEnabledStorageProviderTest {
    private val store = InMemoryPreferenceProvider()

    @Test
    fun turningTorOffForTheSessionKeepsTheStoredSetting() =
        runTest {
            val provider = provider().apply { store(true) }

            provider.turnOffForSession()

            assertEquals(false, provider.get())
            assertEquals(true, provider.getStored())
            assertEquals("true", store.values.value["is_tor_Enabled"])
        }

    @Test
    fun observersFollowTheSession() =
        runTest {
            val provider = provider().apply { store(true) }
            val values = mutableListOf<Boolean?>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { provider.observe().toList(values) }

            provider.turnOffForSession()
            provider.endSession(assertNotNull(provider.offSession))

            assertEquals(listOf<Boolean?>(true, false, true), values)
        }

    @Test
    fun onlyATorThatIsOnCanBeOffForTheSession() =
        runTest {
            val provider = provider().apply { turnOffForSession() }
            assertEquals(false, provider.observeIsOffForSession().first())

            provider.store(true)
            assertEquals(false, provider.observeIsOffForSession().first())
            provider.turnOffForSession()
            assertEquals(true, provider.observeIsOffForSession().first())

            provider.store(false)
            assertEquals(false, provider.observeIsOffForSession().first())
        }

    @Test
    fun aSettingThatWasNeverChosenStaysNull() =
        runTest {
            val provider = provider()

            provider.turnOffForSession()

            assertNull(provider.get())
            assertNull(provider.getStored())
        }

    @Test
    fun anExplicitChoiceEndsTheSessionOverride() =
        runTest {
            val provider = provider().apply { store(true) }

            provider.turnOffForSession()
            provider.store(true)
            assertEquals(true, provider.get())

            provider.turnOffForSession()
            provider.clear()
            assertNull(provider.get())
            store.putString(PreferenceKey("is_tor_Enabled"), "true")
            assertEquals(true, provider.get())
        }

    @Test
    fun anEarlierSessionCanNotEndTheNextOne() =
        runTest {
            val provider = provider().apply { store(true) }
            provider.turnOffForSession()
            val earlier = assertNotNull(provider.offSession)

            provider.turnOffForSession()
            provider.endSession(earlier)
            assertEquals(false, provider.get())

            provider.endSession(assertNotNull(provider.offSession))
            assertEquals(true, provider.get())
            assertNull(provider.offSession)
        }

    @Test
    fun aRestartedAppHasTorOnAgain() =
        runTest {
            provider().apply {
                store(true)
                turnOffForSession()
            }

            assertEquals(true, provider().get())
        }

    private fun provider() =
        IsTorEnabledStorageProviderImpl(
            mockk<EncryptedPreferenceProvider> { coEvery { this@mockk.invoke() } returns store }
        )
}

/** Hand-written because MockK can't record suspend members that take the [PreferenceKey] value class. */
private class InMemoryPreferenceProvider : PreferenceProvider {
    val values = MutableStateFlow<Map<String, String?>>(emptyMap())

    override suspend fun hasKey(key: PreferenceKey) = key.key in values.value

    override suspend fun putString(key: PreferenceKey, value: String?) = values.update { it + (key.key to value) }

    override suspend fun getString(key: PreferenceKey) = values.value[key.key]

    override fun observe(key: PreferenceKey): Flow<String?> = values.map { it[key.key] }.distinctUntilChanged()

    override suspend fun remove(key: PreferenceKey) = values.update { it - key.key }

    override suspend fun putStringSet(key: PreferenceKey, value: Set<String>?) = error("Not used")

    override suspend fun putLong(key: PreferenceKey, value: Long?) = error("Not used")

    override suspend fun getLong(key: PreferenceKey) = error("Not used")

    override suspend fun getStringSet(key: PreferenceKey) = error("Not used")

    override suspend fun clearPreferences() = error("Not used")
}
