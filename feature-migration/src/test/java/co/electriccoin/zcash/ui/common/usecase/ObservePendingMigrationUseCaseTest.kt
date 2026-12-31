package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.AccountUuid
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class ObservePendingMigrationUseCaseTest {
    private val account = AccountUuid.new(ByteArray(16) { it.toByte() })
    private val otherAccount = AccountUuid.new(ByteArray(16) { (it + 1).toByte() })
    private val pending = MutableStateFlow(true)
    private val synchronizer =
        mockk<Synchronizer> {
            every { hasPendingMigration(account) } returns pending
            every { hasPendingMigration(otherAccount) } returns MutableStateFlow(false)
        }
    private val synchronizers = MutableStateFlow<Synchronizer?>(null)
    private val provider =
        mockk<SynchronizerProvider> {
            every { this@mockk.synchronizer } returns synchronizers
            coEvery { getSynchronizerOrNull() } answers { synchronizers.value }
        }
    private val useCase = ObservePendingMigrationUseCase(provider)

    @Test
    fun followsUnknownPendingAndCleared() =
        runTest {
            val emissions = mutableListOf<Boolean?>()
            backgroundScope.launch { useCase(account).toList(emissions) }
            runCurrent()
            synchronizers.value = synchronizer
            runCurrent()
            pending.value = false
            runCurrent()

            assertEquals(listOf(null, true, false), emissions)
        }

    @Test
    fun requireNoneIsPerAccountAndFailsClosed() =
        runTest {
            assertFailsWith<IllegalStateException> { useCase.requireNone(account) }

            synchronizers.value = synchronizer
            assertFailsWith<IllegalStateException> { useCase.requireNone(account) }
            useCase.requireNone(otherAccount)

            pending.value = false
            useCase.requireNone(account)
        }

    @Test
    fun aFailedReadIsUnknown() =
        runTest {
            every { synchronizer.hasPendingMigration(account) } returns flow { error("unreadable") }
            synchronizers.value = synchronizer

            val emissions = mutableListOf<Boolean?>()
            backgroundScope.launch { useCase(account).toList(emissions) }
            runCurrent()

            assertEquals(listOf<Boolean?>(null), emissions)
            assertFailsWith<IllegalStateException> { useCase.requireNone(account) }
        }
}
