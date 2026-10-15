package co.electriccoin.zcash.ui.screen.swap.detail.support

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.FakeSwapQuoteStatus
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.GetReloadableSwapQuoteUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSwapStatusUseCase
import co.electriccoin.zcash.ui.common.usecase.SendEmailUseCase
import co.electriccoin.zcash.ui.common.usecase.SwapData
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Report Issue looks the swap up by its swap key, so the support email of a Maya swap, keyed by its deposit
 * transaction because every Maya swap shares one deposit address, carries that swap; a NEAR swap is still found by
 * its own deposit address.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapSupportVMTest {
    private val sendEmail = mockk<SendEmailUseCase>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aMayaSwapIsReportedWithItsDepositTransaction() =
        runTest {
            val maya = metadata(provider = "maya", depositAddress = MAYA_VAULT, depositTxId = "mayatx")

            val sent = report(swapKey = "mayatx", stored = maya)

            assertEquals(maya, sent.metadata)
            assertEquals("mayatx", sent.metadata?.depositTxId)
            assertEquals(MAYA_VAULT, sent.status?.depositAddress?.address)
        }

    @Test
    fun aNearSwapIsReportedWithItsDepositAddress() =
        runTest {
            val near = metadata(provider = "near", depositAddress = "t1near", depositTxId = null)

            val sent = report(swapKey = "t1near", stored = near)

            assertEquals(near, sent.metadata)
            assertEquals("t1near", sent.status?.depositAddress?.address)
        }

    private suspend fun TestScope.report(swapKey: String, stored: TransactionSwapMetadata): SwapData {
        val metadataRepository =
            mockk<MetadataRepository>(relaxed = true) {
                coEvery { getSwapMetadata(any()) } returns null
                coEvery { getSwapMetadata(stored.swapKey) } returns stored
            }
        val swapRepository =
            mockk<SwapRepository> {
                every { providers } returns SwapProvider.entries
                coEvery { checkSwapStatus(stored) } returns
                    FakeSwapQuoteStatus(
                        status = SwapStatus.EXPIRED,
                        depositAddress = DynamicSwapAddress(stored.depositAddress)
                    )
            }
        val vm =
            SwapSupportVM(
                args = SwapSupportArgs(swapKey),
                getReloadableSwapQuote =
                    GetReloadableSwapQuoteUseCase(GetSwapStatusUseCase(metadataRepository, swapRepository)),
                navigationRouter = mockk(relaxed = true),
                sendEmailUseCase = sendEmail,
            )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }

        assertNotNull(vm.state.value).reportIssueButton.onClick()

        val sent = slot<SwapData>()
        coVerify(exactly = 1) { sendEmail.invoke(capture(sent)) }
        coVerify(exactly = 1) { metadataRepository.getSwapMetadata(swapKey) }
        return sent.captured
    }

    private fun metadata(
        provider: String,
        depositAddress: String,
        depositTxId: String?,
    ) = TransactionSwapMetadata(
        depositAddress = depositAddress,
        provider = provider,
        totalFees = Zatoshi(0),
        totalFeesUsd = BigDecimal.ZERO,
        lastUpdated = Instant.ofEpochSecond(1_700_000_000),
        origin = SwapAssetTestFixture.zecSimpleAsset(),
        destination = SwapAssetTestFixture.simpleAsset(),
        mode = SwapMode.EXACT_INPUT,
        status = SwapStatus.PENDING,
        amountOutFormatted = BigDecimal.ONE,
        depositTxId = depositTxId,
    )

    private companion object {
        const val MAYA_VAULT = "u1mayavault"
    }
}
