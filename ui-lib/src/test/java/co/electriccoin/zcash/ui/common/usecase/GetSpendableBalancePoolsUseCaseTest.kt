package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountBalance
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The transparent amount a move can draw is the SDK's spendable unshielded value: unknown stays null (the row is
 * hidden, never shown as zero), known counts as it is, whatever the unshielded total says.
 */
class GetSpendableBalancePoolsUseCaseTest {
    private val uuid = AccountUuid.new(ByteArray(16) { it.toByte() })

    @Test
    fun anUnknownSpendableTransparentValueStaysNullAndLeavesTheTotal() =
        runTest {
            val pools = observe(unshieldedSpendable = null)

            assertNull(pools.transparent)
            assertEquals(Zatoshi(ORCHARD), pools.total)
        }

    @Test
    fun theSpendableTransparentValueIsTheAmountNotTheUnshieldedTotal() =
        runTest {
            val pools = observe(unshieldedSpendable = Zatoshi(40_000L))

            assertEquals(Zatoshi(40_000L), pools.transparent)
            assertEquals(Zatoshi(ORCHARD + 40_000L), pools.total)
        }

    @Test
    fun aKnownZeroSpendableTransparentValueIsZero() =
        runTest {
            assertEquals(Zatoshi(0L), observe(unshieldedSpendable = Zatoshi(0L)).transparent)
        }

    private suspend fun observe(unshieldedSpendable: Zatoshi?): BalancePools {
        fun wallet(available: Long) = WalletBalance(Zatoshi(available), Zatoshi(0L), Zatoshi(0L))
        val balance =
            AccountBalance(
                sapling = wallet(0L),
                orchard = wallet(ORCHARD),
                ironwood = wallet(0L),
                unshielded = Zatoshi(UNSHIELDED),
                unshieldedSpendable = unshieldedSpendable,
            )
        val synchronizer =
            mockk<Synchronizer> { every { walletBalances } returns MutableStateFlow(mapOf(uuid to balance)) }
        val account =
            ZodlAccount(
                sdkAccount = Account.new(uuid),
                unifiedAddress = "unified",
                transparentAddress = "transparent",
                saplingAddress = "sapling",
                orchardBalance = null,
                saplingBalance = null,
                ironwoodBalance = null,
                transparentBalance = null,
                isSelected = true,
                tpqBalance = TPQBalance.ZERO,
            )
        val useCase =
            GetSpendableBalancePoolsUseCase(
                synchronizerProvider =
                    mockk { every { this@mockk.synchronizer } returns MutableStateFlow(synchronizer) },
                accountDataSource = mockk { every { selectedAccount } returns MutableStateFlow(account) },
                persistableWalletProvider =
                    mockk { every { persistableWallet } returns MutableStateFlow(mockk(relaxed = true)) },
            )
        return useCase.observe().filterNotNull().first()
    }
}

private const val ORCHARD = 1_000_000L

private const val UNSHIELDED = 90_000L
