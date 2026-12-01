package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.MetadataDataSource
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.metadata.AccountMetadataV3
import co.electriccoin.zcash.ui.common.model.metadata.MetadataSimpleSwapAssetV3
import co.electriccoin.zcash.ui.common.model.metadata.MetadataV3
import co.electriccoin.zcash.ui.common.model.metadata.SwapMetadataV3
import co.electriccoin.zcash.ui.common.model.metadata.SwapsMetadataV3
import co.electriccoin.zcash.ui.common.provider.MetadataKeyStorageProvider
import co.electriccoin.zcash.ui.common.serialization.metadata.MetadataKey
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A transaction's swap is found by its deposit transaction id. Maya's vault address is shared by every Maya
 * swap, so a Maya swap is never matched by address, while a NEAR swap keeps matching by its own deposit address.
 */
class MetadataRepositorySwapMatchTest {
    private val metadataKey = mockk<MetadataKey>()
    private val account =
        mockk<WalletAccount> { every { sdkAccount } returns Account.new(AccountUuid.new(ByteArray(16))) }

    @Test
    fun aMayaSwapIsMatchedByItsDepositTransaction() =
        runTest {
            val repository = repository(mayaSwap("tx1"), mayaSwap("tx2"))

            val swap = repository.observeTransactionMetadata(transaction("tx2", MAYA_VAULT)).first().swapMetadata

            assertEquals("tx2", swap?.depositTxId)
            assertEquals("tx2", swap?.swapKey)
        }

    @Test
    fun aMayaSwapIsNeverMatchedByTheSharedVaultAddress() =
        runTest {
            val repository = repository(mayaSwap("tx1"))

            val swap = repository.observeTransactionMetadata(transaction("other", MAYA_VAULT)).first().swapMetadata

            assertNull(swap)
        }

    @Test
    fun aNearSwapIsStillMatchedByItsDepositAddress() =
        runTest {
            val repository = repository(swap(provider = "near", depositAddress = "t1near", depositTxId = null))

            val swap = repository.observeTransactionMetadata(transaction("any", "t1near")).first().swapMetadata

            assertEquals("t1near", swap?.swapKey)
        }

    @Test
    fun aSwapIsLookedUpByItsKey() =
        runTest {
            val repository = repository(mayaSwap("tx1"), mayaSwap("tx2"))

            assertEquals("tx2", repository.getSwapMetadata("tx2")?.depositTxId)
        }

    /** A NEAR swap written before keys existed is still found by its deposit address. */
    @Test
    fun aNearSwapIsLookedUpByItsDepositAddress() =
        runTest {
            val repository = repository(swap(provider = "near", depositAddress = "t1near", depositTxId = "tx1"))

            assertEquals("t1near", repository.getSwapMetadata("t1near")?.depositAddress)
        }

    /** The shared vault address names no single Maya swap, so it never finds one. */
    @Test
    fun aMayaSwapIsNeverLookedUpByTheSharedVaultAddress() =
        runTest {
            val repository = repository(mayaSwap("tx1"))

            assertNull(repository.getSwapMetadata(MAYA_VAULT))
        }

    /** The refund address and the quote-time USD values saved with a swap reach its business object. */
    @Test
    fun aSwapCarriesItsRefundAddressAndQuoteUsdValues() =
        runTest {
            val repository =
                repository(
                    mayaSwap("tx1").copy(
                        refundAddress = "u1refund",
                        amountInUsd = BigDecimal("3.25"),
                        amountOutUsd = BigDecimal("3.1"),
                    )
                )

            val swap = repository.getSwapMetadata("tx1")

            assertEquals("u1refund", swap?.refundAddress)
            assertEquals(BigDecimal("3.25"), swap?.amountInUsd)
            assertEquals(BigDecimal("3.1"), swap?.amountOutUsd)
        }

    /**
     * The asset identifiers, the quoted amount received and the refunded amount saved with a swap reach its business
     * object.
     */
    @Test
    fun aSwapCarriesItsAssetIdentifiersAndQuotedAmount() =
        runTest {
            val repository =
                repository(
                    mayaSwap("tx1").copy(
                        fromAssetId = "ZEC.ZEC",
                        toAssetId = "BTC.BTC",
                        quotedAmountOutFormatted = BigDecimal("0.007"),
                        refundedAmountFormatted = BigDecimal("0.0987"),
                    )
                )

            val swap = repository.getSwapMetadata("tx1")

            assertEquals("ZEC.ZEC", swap?.originAssetId)
            assertEquals("BTC.BTC", swap?.destinationAssetId)
            assertEquals(BigDecimal("0.007"), swap?.quotedAmountOutFormatted)
            assertEquals(BigDecimal("0.0987"), swap?.refundedAmountFormatted)
        }

    /** A record saved before those fields existed leaves them unset. */
    @Test
    fun anOlderSwapHasNoRefundAddressOrQuoteUsdValues() =
        runTest {
            val swap = repository(mayaSwap("tx1")).getSwapMetadata("tx1")

            assertNull(swap?.refundAddress)
            assertNull(swap?.amountInUsd)
            assertNull(swap?.amountOutUsd)
            assertNull(swap?.originAssetId)
            assertNull(swap?.destinationAssetId)
            assertNull(swap?.quotedAmountOutFormatted)
            assertNull(swap?.refundedAmountFormatted)
        }

    private fun repository(vararg swaps: SwapMetadataV3): MetadataRepositoryImpl {
        val metadata =
            MetadataV3(
                lastUpdated = Instant.ofEpochMilli(0),
                accountMetadata =
                    AccountMetadataV3(
                        bookmarked = emptyList(),
                        read = emptyList(),
                        annotations = emptyList(),
                        swaps = SwapsMetadataV3(swapIds = swaps.toList(), lastUsedAssetHistory = emptySet())
                    )
            )
        return MetadataRepositoryImpl(
            accountDataSource =
                mockk<AccountDataSource> {
                    every { selectedAccount } returns flowOf(account)
                    every { allAccounts } returns MutableStateFlow(listOf(account))
                    coEvery { getSelectedAccount() } returns account
                },
            metadataDataSource = mockk<MetadataDataSource> { every { observe(metadataKey) } returns flowOf(metadata) },
            metadataKeyStorageProvider =
                mockk<MetadataKeyStorageProvider>().also { provider ->
                    coEvery { provider.get(any()) } returns metadataKey
                },
            persistableWalletProvider = mockk(),
            simpleSwapAssetProvider = mockk(relaxed = true)
        )
    }

    private fun transaction(txId: String, recipientAddress: String?): Transaction =
        mockk {
            every { id } returns mockk<TransactionId> { every { txIdString() } returns txId }
            every { recipient } returns recipientAddress
        }

    private fun mayaSwap(depositTxId: String) =
        swap(provider = "maya", depositAddress = MAYA_VAULT, depositTxId = depositTxId)

    private fun swap(provider: String, depositAddress: String, depositTxId: String?) =
        SwapMetadataV3(
            depositAddress = depositAddress,
            provider = provider,
            totalFees = Zatoshi(0),
            totalUSDFeesInternal = BigDecimal.ZERO,
            lastUpdated = Instant.ofEpochMilli(0),
            fromAsset = MetadataSimpleSwapAssetV3(token = "zec", chain = "zec"),
            toAsset = MetadataSimpleSwapAssetV3(token = "btc", chain = "btc"),
            exactInput = true,
            status = SwapStatus.PENDING,
            amountOutFormatted = BigDecimal.ONE,
            depositTxId = depositTxId,
        )

    private companion object {
        const val MAYA_VAULT = "u1mayavault"
    }
}
