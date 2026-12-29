package co.electriccoin.zcash.ui.common.mapper

import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.TransactionId
import cash.z.ecc.android.sdk.model.TransactionOutput
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip318Kind
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.repository.ReceiveTransaction
import co.electriccoin.zcash.ui.common.repository.SendTransaction
import co.electriccoin.zcash.ui.common.repository.ShieldTransaction
import co.electriccoin.zcash.ui.common.repository.Transaction
import co.electriccoin.zcash.ui.common.repository.TransactionMetadata
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.usecase.ActivityData
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.every
import io.mockk.mockk
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActivityMapperTest {
    private val mapper = ActivityMapper()
    private val id = TransactionId.new(ByteArray(32) { 1 })
    private val amount = Zatoshi(100_000)
    private val overview =
        mockk<TransactionOverview> {
            every { zip318Kind } returns Zip318Kind.NOT_CLASSIFIED
            every { tpqReceived } returns null
            every { minedHeight } returns null
        }
    private val tpqOverview =
        mockk<TransactionOverview> {
            every { zip318Kind } returns Zip318Kind.NOT_CLASSIFIED
            every { tpqReceived } returns Zatoshi(452_280_000)
            every { minedHeight } returns null
        }

    @Test
    fun failedOnChainTransactionsOmitTheirAmount() {
        val transactions =
            listOf(
                failedSend,
                failedSend.copy(isRejected = true),
                ReceiveTransaction.Failed(id, amount, null, 0, emptyList(), overview, null),
                ShieldTransaction.Failed(id, amount, 0, null, emptyList(), null, overview, null)
            )

        transactions.forEach { transaction ->
            assertNull(mapActivity(activity(transaction)).value)
        }
    }

    @Test
    fun failedAndExpiredSwapAndCrossPayOmitTheirAmount() {
        listOf(SwapStatus.FAILED, SwapStatus.EXPIRED).forEach { status ->
            assertNull(mapActivity(ActivityData.BySwap(swap(status, intoZec = true))).value)
            listOf(SwapMode.EXACT_INPUT, SwapMode.EXACT_OUTPUT).forEach { mode ->
                val row = mapActivity(activity(successfulSend, swap(status, mode)))
                assertNull(row.value)
                val icon =
                    if (mode == SwapMode.EXACT_OUTPUT) {
                        R.drawable.ic_activity_pay_failed
                    } else {
                        R.drawable.ic_activity_send_failed
                    }
                assertEquals(icon, row.bigIcon)
            }
        }
    }

    @Test
    fun failedFundingTakesPrecedenceOverPendingProviderStatus() {
        val row = mapActivity(activity(failedSend, swap(SwapStatus.PENDING, SwapMode.EXACT_OUTPUT)))

        assertNull(row.value)
        assertEquals(R.drawable.ic_activity_pay_failed, row.bigIcon)
    }

    @Test
    fun otherStatusesKeepTheirAmount() {
        val pendingSend = SendTransaction.Pending(id, amount, null, 0, null, emptyList(), overview, null)
        assertNotNull(mapActivity(activity(pendingSend)).value)
        assertNotNull(mapActivity(activity(successfulSend)).value)

        listOf(SwapStatus.PENDING, SwapStatus.PROCESSING, SwapStatus.SUCCESS, SwapStatus.REFUNDED).forEach { status ->
            assertNotNull(mapActivity(ActivityData.BySwap(swap(status, intoZec = true))).value)
            assertNotNull(mapActivity(activity(successfulSend, swap(status, SwapMode.EXACT_OUTPUT))).value)
        }
    }

    @Test
    fun aMoveToTPQGetsItsOwnRowWithTheAmountThatArrived() {
        val pending = SendTransaction.Pending(id, amount, null, 0, null, emptyList(), tpqOverview, null)

        val row = mapActivity(activity(pending))

        assertEquals(R.string.transaction_history_movingToPq, (row.title as StringResource.ByResource).resource)
        assertEquals(R.drawable.ic_transaction_pq_move_pending, row.bigIcon)
        assertEquals(false, row.isShielded)
        assertEquals(
            stringRes(Zatoshi(452_280_000)),
            (row.value as StyledStringResource.ByStringResource).resource
        )
    }

    @Test
    fun aConfirmedMoveToTPQReadsMoved() {
        val success = SendTransaction.Success(id, amount, null, 0, null, emptyList(), tpqOverview, null)

        val row = mapActivity(activity(success))

        assertEquals(R.string.transaction_movedToPq, (row.title as StringResource.ByResource).resource)
        assertEquals(R.drawable.ic_transaction_pq_move, row.bigIcon)
    }

    @Test
    fun aFailedMoveToTPQShowsTheAmountUnderARedTitle() {
        val failed = SendTransaction.Failed(id, amount, null, 0, null, emptyList(), tpqOverview, null)

        val row = mapActivity(activity(failed))

        assertEquals(R.string.transaction_movingToPqFailed, (row.title as StringResource.ByResource).resource)
        assertEquals(StringResourceColor.UTILITY_ERROR, row.titleColor)
        assertEquals(R.drawable.ic_transaction_pq_move_failed, row.bigIcon)
        assertEquals(
            stringRes(Zatoshi(452_280_000)),
            (row.value as StyledStringResource.ByStringResource).resource
        )
    }

    @Test
    fun movingAndMovedTPQRowsKeepThePrimaryTitle() {
        listOf(
            SendTransaction.Pending(id, amount, null, 0, null, emptyList(), tpqOverview, null),
            SendTransaction.Success(id, amount, null, 0, null, emptyList(), tpqOverview, null)
        ).forEach { transaction ->
            assertEquals(StringResourceColor.PRIMARY, mapActivity(activity(transaction)).titleColor)
        }
    }

    @Test
    fun anOrdinaryFailedSendHidesItsAmountUnderThePrimaryTitle() {
        val row = mapActivity(activity(failedSend))

        assertEquals(R.string.transaction_history_sending_failed, (row.title as StringResource.ByResource).resource)
        assertEquals(StringResourceColor.PRIMARY, row.titleColor)
        assertNull(row.value)
    }

    @Test
    fun anOrdinarySendIsNotATPQMove() {
        val row = mapActivity(activity(successfulSend))

        assertEquals(R.string.transaction_sent, (row.title as StringResource.ByResource).resource)
    }

    @Test
    fun aSendMissingItsDetailsHasNoShieldedBadge() {
        assertEquals(false, mapActivity(activity(minedSend(hasDetails = false))).isShielded)
        assertEquals(true, mapActivity(activity(minedSend(hasDetails = true))).isShielded)
    }

    @Test
    fun aReceiveMissingItsDetailsKeepsItsShieldedBadge() {
        listOf(false, true).forEach { hasDetails ->
            val receive =
                ReceiveTransaction.Success(id, amount, null, 0, listOf(shieldedOutput), mined(hasDetails), null)

            assertEquals(true, mapActivity(activity(receive)).isShielded)
        }
    }

    private val shieldedOutput = mockk<TransactionOutput> { every { pool } returns TransactionPool.ORCHARD }

    private fun minedSend(hasDetails: Boolean) =
        SendTransaction.Success(id, amount, null, 0, null, listOf(shieldedOutput), mined(hasDetails), null)

    private fun mined(hasDetails: Boolean) =
        mockk<TransactionOverview> {
            every { zip318Kind } returns Zip318Kind.NOT_CLASSIFIED
            every { tpqReceived } returns null
            every { minedHeight } returns BlockHeight.new(3_000_000L)
            every { raw } returns if (hasDetails) FirstClassByteArray(ByteArray(1)) else null
        }

    private val failedSend = SendTransaction.Failed(id, amount, null, 0, null, emptyList(), overview, null)
    private val successfulSend = SendTransaction.Success(id, amount, null, 0, null, emptyList(), overview, null)

    private fun mapActivity(data: ActivityData) =
        mapper.createTransactionState(data, Instant.EPOCH, {}, {}, {})

    private fun activity(transaction: Transaction, swap: TransactionSwapMetadata? = null) =
        ActivityData.ByTransaction(transaction, TransactionMetadata(false, false, null, swap))

    private fun swap(
        status: SwapStatus,
        mode: SwapMode = SwapMode.EXACT_INPUT,
        intoZec: Boolean = false
    ) =
        TransactionSwapMetadata(
            depositAddress = "deposit",
            provider = "provider",
            totalFees = Zatoshi(0),
            totalFeesUsd = BigDecimal.ZERO,
            lastUpdated = Instant.EPOCH,
            origin = if (intoZec) SwapAssetTestFixture.simpleAsset() else SwapAssetTestFixture.zecSimpleAsset(),
            destination = if (intoZec) SwapAssetTestFixture.zecSimpleAsset() else SwapAssetTestFixture.simpleAsset(),
            mode = mode,
            status = status,
            amountOutFormatted = BigDecimal.ONE
        )
}
