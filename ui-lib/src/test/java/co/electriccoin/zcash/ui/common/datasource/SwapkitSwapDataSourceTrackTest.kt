package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuoteMismatchException
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitErrorDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapAsset
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackLegDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackRequestDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackResponseDto
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackStatus
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitTrackType
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import co.electriccoin.zcash.ui.common.provider.SwapkitApiProvider
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.provider.TokenIconProvider
import co.electriccoin.zcash.ui.common.provider.TokenNameProvider
import co.electriccoin.zcash.ui.common.repository.TransactionSwapMetadata
import co.electriccoin.zcash.ui.common.repository.requireStatusMatchesMetadata
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.math.MathContext
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.time.Clock
import kotlin.time.toKotlinInstant

/**
 * [SwapkitSwapDataSource.checkSwapStatus] reads a `/track` answer that describes only the deposit, as SwapKit sends
 * until Maya has observed it, as a pending swap built from the saved metadata, and uses the response's status,
 * assets and amounts only once it describes the swap to the destination asset. A hash SwapKit has not indexed
 * (`txNotFound`) is read the same way as a deposit-only answer.
 */
class SwapkitSwapDataSourceTrackTest {
    private val swapkitApiProvider = mockk<SwapkitApiProvider>()
    private val walletSynchronizer =
        mockk<Synchronizer> { coEvery { validateAddress(any()) } returns AddressType.Unified }
    private val synchronizerProvider =
        mockk<SynchronizerProvider> { coEvery { getSynchronizer() } returns walletSynchronizer }
    private var now: kotlin.time.Instant = Instant.ofEpochSecond(1_700_000_000).toKotlinInstant()
    private val dataSource =
        SwapkitSwapDataSource(
            configs = listOf(SwapkitProviderConfig.MAYA),
            swapkitApiProvider = swapkitApiProvider,
            tokenIconProvider = mockk<TokenIconProvider>(relaxed = true),
            tokenNameProvider = mockk<TokenNameProvider>(relaxed = true),
            blockchainProvider = mockk<BlockchainProvider>(relaxed = true),
            addressResolver = SwapAddressResolver(synchronizerProvider),
            clock =
                object : Clock {
                    override fun now() = this@SwapkitSwapDataSourceTrackTest.now
                }
        )

    private val zec = mayaAsset(tokenTicker = "zec", assetId = "ZEC.ZEC", usdPrice = "40")
    private val btc = mayaAsset(tokenTicker = "btc", assetId = "BTC.BTC", usdPrice = "120000")
    private val eth = mayaAsset(tokenTicker = "eth", assetId = "ETH.ETH", usdPrice = "4000")
    private val tokens = listOf(zec, btc, eth)

    /**
     * The answer SwapKit gave minutes after a real Maya deposit was broadcast: the ZEC send alone, `completed`,
     * with `ZEC.ZEC` on both sides and `-1` amounts. The swap is pending and shows what was saved at submit.
     */
    @Test
    fun theObservedDepositOnlyAnswerIsPendingWithTheSavedSwap() =
        runBlocking<Unit> {
            givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.PENDING, status.status)
            assertEquals(zec, status.originAsset)
            assertEquals(btc, status.destinationAsset)
            assertEquals(MAYA_UA, status.depositAddress.address)
            assertEquals(DESTINATION, status.destinationAddress?.address)
            assertEquals(BigDecimal("0.1"), status.amountInFormatted)
            assertEquals(BigDecimal("3.25"), status.amountInUsd)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertEquals(BigDecimal("3.1"), status.amountOutUsd)
            assertEquals(0, BigDecimal("0.0015").compareTo(status.amountInFee))
            assertEquals(BigDecimal("2"), status.maxSlippage)
            assertNull(status.depositedAmountFormatted)
            assertNull(status.refundedFormatted)
            requireStatusMatchesMetadata(status, metadata)
        }

    /** A deposit-only answer an hour past the deadline is expired, whatever the status of the deposit itself. */
    @Test
    fun aDepositOnlyAnswerPastTheDeadlineAndGraceIsExpired() =
        runBlocking<Unit> {
            givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))
            val deadline = Instant.ofEpochSecond(EXPIRATION)

            now = (deadline + Duration.ofMinutes(59)).toKotlinInstant()
            assertEquals(SwapStatus.PENDING, dataSource.checkSwapStatus(metadata(), tokens).status)

            now = (deadline + Duration.ofMinutes(61)).toKotlinInstant()
            assertEquals(SwapStatus.EXPIRED, dataSource.checkSwapStatus(metadata(), tokens).status)
        }

    /**
     * A hash SwapKit has not indexed (`txNotFound`), as for a deposit saved although its submission failed, is read
     * like a deposit-only answer: pending, built from the saved metadata, never an error.
     */
    @Test
    fun anUnindexedDepositIsPendingWithTheSavedSwap() =
        runBlocking<Unit> {
            givenTrackFails(swapkitError("txNotFound"))
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.PENDING, status.status)
            assertEquals(zec, status.originAsset)
            assertEquals(btc, status.destinationAsset)
            assertEquals(BigDecimal("0.1"), status.amountInFormatted)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertEquals(DESTINATION, status.destinationAddress?.address)
            assertNull(status.depositedAmountFormatted)
            requireStatusMatchesMetadata(status, metadata)
        }

    /** An unindexed deposit an hour past the deadline is expired, so background polling stops. */
    @Test
    fun anUnindexedDepositPastTheDeadlineAndGraceIsExpired() =
        runBlocking<Unit> {
            givenTrackFails(swapkitError("txNotFound"))
            val deadline = Instant.ofEpochSecond(EXPIRATION)

            now = (deadline + Duration.ofMinutes(59)).toKotlinInstant()
            assertEquals(SwapStatus.PENDING, dataSource.checkSwapStatus(metadata(), tokens).status)

            now = (deadline + Duration.ofMinutes(61)).toKotlinInstant()
            assertEquals(SwapStatus.EXPIRED, dataSource.checkSwapStatus(metadata(), tokens).status)
        }

    /**
     * A swap saved as completed stays completed when `/track` later answers `txNotFound` past the deadline, as during
     * an indexer outage, with the saved amounts.
     */
    @Test
    fun aCompletedRecordStaysCompletedWhenTheHashIsNoLongerIndexed() =
        runBlocking<Unit> {
            givenTrackFails(swapkitError("txNotFound"))
            now = (Instant.ofEpochSecond(EXPIRATION) + Duration.ofHours(2)).toKotlinInstant()
            val metadata = metadata().copy(status = SwapStatus.SUCCESS, amountOutFormatted = BigDecimal("0.0069"))

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(BigDecimal("0.1"), status.amountInFormatted)
            assertEquals(BigDecimal("0.0069"), status.amountOutFormatted)
            assertEquals(DESTINATION, status.destinationAddress?.address)
            requireStatusMatchesMetadata(status, metadata)
        }

    /**
     * A swap saved as refunded stays refunded when `/track` answers with the deposit alone, with the refunded amount
     * saved when the refund was first reported.
     */
    @Test
    fun aRefundedRecordStaysRefundedOnADepositOnlyAnswer() =
        runBlocking<Unit> {
            givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))
            val metadata =
                metadata().copy(status = SwapStatus.REFUNDED, refundedAmountFormatted = BigDecimal("0.0987"))

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.REFUNDED, status.status)
            assertEquals(BigDecimal("0.0987"), status.refundedFormatted)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertEquals(DESTINATION, status.destinationAddress?.address)
        }

    /** A swap saved as refunded without a refunded amount, as before the amount was saved, reports none. */
    @Test
    fun aRefundedRecordWithoutASavedAmountReportsNoRefundedAmount() =
        runBlocking<Unit> {
            givenTrackFails(swapkitError("txNotFound"))

            val status = dataSource.checkSwapStatus(metadata().copy(status = SwapStatus.REFUNDED), tokens)

            assertEquals(SwapStatus.REFUNDED, status.status)
            assertNull(status.refundedFormatted)
        }

    /** A saved refunded amount is not reported once the swap is reported with another outcome. */
    @Test
    fun aSavedRefundedAmountIsNotReportedForAnotherOutcome() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")))
            val metadata =
                metadata().copy(status = SwapStatus.REFUNDED, refundedAmountFormatted = BigDecimal("0.0987"))

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertNull(status.refundedFormatted)
        }

    /**
     * A swap saved as expired, its deposit unseen past the deadline, still takes a completion `/track` reports
     * later, with the amount actually received: expired is no outcome, so a late swap is corrected.
     */
    @Test
    fun anExpiredRecordStillTakesALateCompletion() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0068")))
            now = (Instant.ofEpochSecond(EXPIRATION) + Duration.ofHours(2)).toKotlinInstant()

            val status = dataSource.checkSwapStatus(metadata().copy(status = SwapStatus.EXPIRED), tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(BigDecimal("0.0068"), status.amountOutFormatted)
            assertEquals(DESTINATION, status.destinationAddress?.address)
        }

    /**
     * A swap saved as failed stays failed when `/track` describes the swap as still in progress, with the saved
     * amounts rather than the answer's.
     */
    @Test
    fun aFailedRecordIgnoresAnAnswerWithoutAnOutcome() =
        runBlocking<Unit> {
            givenTrack(
                SwapkitTrackResponseDto(
                    type = SwapkitTrackType.SWAP,
                    status = SwapkitTrackStatus.SWAPPING,
                    fromAsset = "ZEC.ZEC",
                    fromAmount = BigDecimal("0.2"),
                    toAsset = "BTC.BTC",
                    toAmount = BigDecimal("0.01"),
                )
            )

            val status = dataSource.checkSwapStatus(metadata().copy(status = SwapStatus.FAILED), tokens)

            assertEquals(SwapStatus.FAILED, status.status)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertNull(status.depositedAmountFormatted)
        }

    /** A swap saved with an outcome still takes another outcome `/track` reports. */
    @Test
    fun aRecordWithAnOutcomeStillTakesAnotherReportedOutcome() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")))

            val status = dataSource.checkSwapStatus(metadata().copy(status = SwapStatus.FAILED), tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(BigDecimal("0.0069"), status.amountOutFormatted)
        }

    /**
     * A record saved without a deadline, as before the deadline was saved, is given the route lifetime: 75 minutes
     * from when it was saved, and expires once the grace past that has run out too.
     */
    @Test
    fun aRecordWithoutADeadlineExpiresSeventyFiveMinutesAfterItWasSavedAndTheGrace() =
        runBlocking<Unit> {
            givenTrackFails(swapkitError("txNotFound"))
            val metadata = metadata().copy(deadline = null)
            val deadline = metadata.lastUpdated + Duration.ofMinutes(75)
            val graceEnd = deadline + Duration.ofMinutes(60)

            now = (graceEnd - Duration.ofSeconds(1)).toKotlinInstant()
            val beforeGraceEnd = dataSource.checkSwapStatus(metadata, tokens)
            assertEquals(SwapStatus.PENDING, beforeGraceEnd.status)
            assertEquals(deadline.toKotlinInstant(), beforeGraceEnd.deadline)

            now = (graceEnd + Duration.ofSeconds(1)).toKotlinInstant()
            assertEquals(SwapStatus.EXPIRED, dataSource.checkSwapStatus(metadata, tokens).status)
        }

    /**
     * Every saved outcome is kept against every answer that reports none, a swap answer still in progress, a
     * deposit-only, an empty or an unindexed one, before the deadline and once it and the grace have passed.
     */
    @Test
    fun aSavedOutcomeIsNeverMovedBackByAnAnswerWithoutOne() =
        runBlocking<Unit> {
            val answers =
                mapOf(
                    "not_started" to { givenTrack(swapAnswer(SwapkitTrackStatus.NOT_STARTED)) },
                    "pending" to { givenTrack(swapAnswer(SwapkitTrackStatus.PENDING)) },
                    "swapping" to { givenTrack(swapAnswer(SwapkitTrackStatus.SWAPPING)) },
                    "unknown" to { givenTrack(swapAnswer(SwapkitTrackStatus.UNKNOWN)) },
                    "no status" to { givenTrack(swapAnswer(null)) },
                    "deposit only" to {
                        givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))
                    },
                    "empty" to { givenTrack(SwapkitTrackResponseDto()) },
                    "txNotFound" to { givenTrackFails(swapkitError("txNotFound")) },
                )
            val times =
                listOf(
                    now,
                    (Instant.ofEpochSecond(EXPIRATION) + Duration.ofHours(2)).toKotlinInstant(),
                )
            for (saved in OUTCOMES) {
                for ((answer, givenAnswer) in answers) {
                    for (time in times) {
                        givenAnswer()
                        now = time

                        val status = dataSource.checkSwapStatus(metadata().copy(status = saved), tokens)

                        assertEquals(saved, status.status, "$saved after a $answer answer at $time")
                    }
                }
            }
        }

    /** Every outcome `/track` reports is taken, whatever status was saved before it, an outcome included. */
    @Test
    fun aReportedOutcomeIsTakenWhateverWasSaved() =
        runBlocking<Unit> {
            val reports =
                mapOf(
                    SwapStatus.SUCCESS to completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")),
                    SwapStatus.FAILED to swapAnswer(SwapkitTrackStatus.FAILED),
                    SwapStatus.REFUNDED to
                        swapAnswer(SwapkitTrackStatus.REFUNDED).copy(toAsset = "ZEC.ZEC", toAddress = "u1refund"),
                )
            for (saved in SwapStatus.entries) {
                for ((reported, answer) in reports) {
                    givenTrack(answer)

                    val status = dataSource.checkSwapStatus(metadata().copy(status = saved), tokens)

                    assertEquals(reported, status.status, "$reported reported over a saved $saved")
                }
            }
        }

    /** A pending swap whose hash is not indexed still expires past the deadline and grace. */
    @Test
    fun aPendingRecordStillExpiresWhenTheHashIsNotIndexed() =
        runBlocking<Unit> {
            givenTrackFails(swapkitError("txNotFound"))
            now = (Instant.ofEpochSecond(EXPIRATION) + Duration.ofHours(2)).toKotlinInstant()

            assertEquals(SwapStatus.EXPIRED, dataSource.checkSwapStatus(metadata(), tokens).status)
        }

    /** Any other SwapKit error of `/track` still propagates. */
    @Test
    fun anotherTrackErrorPropagates() =
        runBlocking<Unit> {
            val error = swapkitError("rateLimitExceeded", status = 429)
            givenTrackFails(error)

            val thrown =
                assertFailsWith<OhttpSwapkitErrorException> {
                    dataSource.checkSwapStatus(metadata(), tokens)
                }
            assertSame(error, thrown)
        }

    /**
     * A `/track` failure without a SwapKit body (the gateway's `429`, a `403` or an unparsable answer) is never read
     * as `txNotFound`: it propagates, so the status poll retries it instead of reading the deposit as unseen.
     */
    @Test
    fun aTrackErrorWithoutASwapkitBodyPropagates() =
        runBlocking<Unit> {
            listOf(429, 403, 502).forEach { status ->
                val error = OhttpSwapkitErrorException(status = status, error = null, url = TRACK_URL)
                givenTrackFails(error)

                val thrown =
                    assertFailsWith<OhttpSwapkitErrorException> {
                        dataSource.checkSwapStatus(metadata(), tokens)
                    }
                assertSame(error, thrown)
            }
        }

    /** A completed swap to the destination asset is a success with the amount actually received. */
    @Test
    fun aCompletedSwapIsASuccessWithTheReceivedAmount() =
        runBlocking<Unit> {
            givenTrack(
                SwapkitTrackResponseDto(
                    type = SwapkitTrackType.SWAP,
                    status = SwapkitTrackStatus.COMPLETED,
                    trackingStatus = SwapkitTrackStatus.COMPLETED,
                    fromAsset = "ZEC.ZEC",
                    fromAmount = BigDecimal("0.1"),
                    toAsset = "BTC.BTC",
                    toAmount = BigDecimal("0.0069"),
                    toAddress = DESTINATION,
                    legs = listOf(depositLeg()),
                )
            )

            val status = dataSource.checkSwapStatus(metadata(), tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(BigDecimal("0.0069"), status.amountOutFormatted)
            assertEquals(BigDecimal("0.1"), status.depositedAmountFormatted)
            assertEquals(BigDecimal("3.1"), status.amountOutUsd)
            assertEquals(DESTINATION, status.destinationAddress?.address)
        }

    /** The last leg paying the destination asset describes the swap even when the top level is the deposit. */
    @Test
    fun theLastLegPayingTheDestinationDescribesTheSwap() =
        runBlocking<Unit> {
            givenTrack(
                Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE).copy(
                    legs =
                        listOf(
                            depositLeg(),
                            SwapkitTrackLegDto(
                                type = SwapkitTrackType.SWAP,
                                status = SwapkitTrackStatus.COMPLETED,
                                fromAsset = "ZEC.ZEC",
                                toAsset = "btc.btc",
                                toAmount = BigDecimal("0.0068"),
                                toAddress = DESTINATION,
                            ),
                        )
                )
            )

            val status = dataSource.checkSwapStatus(metadata(), tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(BigDecimal("0.0068"), status.amountOutFormatted)
        }

    /** A refunded swap reports the refund, paid in ZEC, while the destination keeps the saved amount and address. */
    @Test
    fun aRefundedSwapIsRefundedWithTheRefundedAmount() =
        runBlocking<Unit> {
            givenTrack(
                SwapkitTrackResponseDto(
                    type = SwapkitTrackType.SWAP,
                    status = SwapkitTrackStatus.REFUNDED,
                    fromAsset = "ZEC.ZEC",
                    fromAmount = BigDecimal("0.1"),
                    toAsset = "ZEC.ZEC",
                    toAmount = BigDecimal("0.0987"),
                    toAddress = "u1refund",
                )
            )
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.REFUNDED, status.status)
            assertEquals(BigDecimal("0.0987"), status.refundedFormatted)
            assertEquals(btc, status.destinationAsset)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
            assertEquals(DESTINATION, status.destinationAddress?.address)
            requireStatusMatchesMetadata(status, metadata)
        }

    /** A response of a type this app does not know is read as describing the deposit only: still pending. */
    @Test
    fun anUnknownTypeIsPending() =
        runBlocking<Unit> {
            givenTrack(
                SwapkitTrackResponseDto(
                    type = SwapkitTrackType.UNKNOWN,
                    status = SwapkitTrackStatus.COMPLETED,
                    fromAsset = "ZEC.ZEC",
                    toAsset = "BTC.BTC",
                    toAmount = BigDecimal("0.0069"),
                )
            )

            val status = dataSource.checkSwapStatus(metadata(), tokens)

            assertEquals(SwapStatus.PENDING, status.status)
            assertEquals(BigDecimal("0.007"), status.amountOutFormatted)
        }

    /** An empty answer is pending too, never an error. */
    @Test
    fun anEmptyAnswerIsPending() =
        runBlocking<Unit> {
            givenTrack(SwapkitTrackResponseDto())

            assertEquals(SwapStatus.PENDING, dataSource.checkSwapStatus(metadata(), tokens).status)
        }

    /** A swap-describing answer selling another asset than the saved one is still caught as a mismatch. */
    @Test
    fun aSwapSellingAnotherAssetStillFailsTheMetadataGuard() =
        runBlocking<Unit> {
            givenTrack(
                SwapkitTrackResponseDto(
                    type = SwapkitTrackType.SWAP,
                    status = SwapkitTrackStatus.SWAPPING,
                    fromAsset = "ETH.ETH",
                    toAsset = "BTC.BTC"
                )
            )
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertFailsWith<SwapQuoteMismatchException> { requireStatusMatchesMetadata(status, metadata) }
        }

    /**
     * A record saved before the refund address and the quote-time USD values existed still renders: the USD values
     * come from the loaded prices and the fee from the saved affiliate fee.
     */
    @Test
    fun anOlderRecordStillRendersFromTheLoadedPrices() =
        runBlocking<Unit> {
            givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))

            val status =
                dataSource.checkSwapStatus(
                    metadata().copy(
                        totalFees = Zatoshi(0),
                        refundAddress = null,
                        amountInUsd = null,
                        amountOutUsd = null,
                    ),
                    tokens
                )

            assertEquals(SwapStatus.PENDING, status.status)
            assertEquals(0, BigDecimal("4").compareTo(status.amountInUsd))
            assertEquals(0, BigDecimal("840").compareTo(status.amountOutUsd))
            assertEquals(BigDecimal("0.001"), status.amountInFee)
        }

    /**
     * A record saved without them leaves the amount sent, its USD value and the recipient unset, never zero or
     * Maya's deposit address.
     */
    @Test
    fun aRecordWithoutSavedValuesLeavesThemUnset() =
        runBlocking<Unit> {
            givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))

            val status =
                dataSource.checkSwapStatus(
                    metadata().copy(amountInFormatted = null, amountInUsd = null, destinationAddress = null),
                    tokens
                )

            assertNull(status.amountInFormatted)
            assertNull(status.amountInUsd)
            assertNull(status.destinationAddress)
        }

    /**
     * Two assets of one ticker on one chain: the record's saved identifier picks the one the swap bought, so the
     * swap's completion to it is read as a success rather than a deposit-only answer.
     */
    @Test
    fun theSavedIdentifierTellsApartTwoAssetsOfOneTickerOnOneChain() =
        runBlocking<Unit> {
            val firstUsdc = mayaAsset(tokenTicker = "usdc", assetId = USDC_A, usdPrice = "1", chainTicker = "eth")
            val secondUsdc = mayaAsset(tokenTicker = "usdc", assetId = USDC_B, usdPrice = "1", chainTicker = "eth")
            givenTrack(completedSwapTo(USDC_B, toAmount = BigDecimal("3")))
            val metadata =
                metadata().copy(
                    destination = SwapAssetTestFixture.simpleAsset(tokenTicker = "usdc", chainTicker = "eth"),
                    originAssetId = "ZEC.ZEC",
                    destinationAssetId = USDC_B,
                )

            val status = dataSource.checkSwapStatus(metadata, listOf(zec, firstUsdc, secondUsdc))

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(secondUsdc, status.destinationAsset)
            assertEquals(BigDecimal("3"), status.amountOutFormatted)
            requireStatusMatchesMetadata(status, metadata)
        }

    /** A record saved before the identifiers were saved still resolves both assets by ticker and chain. */
    @Test
    fun aRecordWithoutIdentifiersResolvesByTickerAndChain() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.007")))
            val metadata = metadata()
            assertNull(metadata.destinationAssetId)

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(zec, status.originAsset)
            assertEquals(btc, status.destinationAsset)
        }

    /** A saved identifier the list no longer holds falls back to the saved ticker and chain. */
    @Test
    fun aSavedIdentifierMissingFromTheListFallsBackToTickerAndChain() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.007")))

            val status = dataSource.checkSwapStatus(metadata().copy(destinationAssetId = "BTC.DELISTED"), tokens)

            assertEquals(btc, status.destinationAsset)
        }

    /**
     * The saved quote-time USD value is the quoted amount's; a swap paying out less than quoted shows the value of
     * what it paid, scaled by the ratio of the amounts, and one paying the quoted amount keeps the saved value.
     */
    @Test
    fun theUsdValueReceivedIsScaledToTheAmountActuallyReceived() =
        runBlocking<Unit> {
            val metadata = metadata().copy(quotedAmountOutFormatted = BigDecimal("0.007"))
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")))

            val scaled = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(
                0,
                BigDecimal("3.1")
                    .multiply(BigDecimal("0.0069"))
                    .divide(BigDecimal("0.007"), MathContext.DECIMAL128)
                    .compareTo(scaled.amountOutUsd)
            )

            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0070")))

            assertEquals(BigDecimal("3.1"), dataSource.checkSwapStatus(metadata, tokens).amountOutUsd)
        }

    /** A destination the provider no longer lists still resolves: the asset is built from the saved record. */
    @Test
    fun aDelistedDestinationStillResolvesFromTheSavedRecord() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")))
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, listOf(zec, eth))

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals("BTC.BTC", status.destinationAsset.assetId)
            assertNull(status.destinationAsset.usdPrice)
            assertEquals(BigDecimal("0.0069"), status.amountOutFormatted)
            requireStatusMatchesMetadata(status, metadata)
        }

    /** Without any loaded asset, as when the catalog cannot be loaded, both assets come from the saved record. */
    @Test
    fun withoutLoadedAssetsBothAssetsComeFromTheSavedRecord() =
        runBlocking<Unit> {
            givenTrack(Json.decodeFromString<SwapkitTrackResponseDto>(DEPOSIT_ONLY_RESPONSE))
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, emptyList())

            assertEquals(SwapStatus.PENDING, status.status)
            assertEquals("ZEC.ZEC", status.originAsset.assetId)
            assertEquals("BTC.BTC", status.destinationAsset.assetId)
            assertEquals(BigDecimal("3.25"), status.amountInUsd)
            requireStatusMatchesMetadata(status, metadata)
        }

    /** A sell asset `/track` names that the catalog does not hold resolves to the saved origin. */
    @Test
    fun aTrackedSellAssetOutsideTheCatalogResolvesToTheSavedOrigin() =
        runBlocking<Unit> {
            givenTrack(completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")).copy(fromAsset = "ZEC.UNLISTED"))
            val metadata = metadata()

            val status = dataSource.checkSwapStatus(metadata, tokens)

            assertEquals(SwapStatus.SUCCESS, status.status)
            assertEquals(zec, status.originAsset)
            requireStatusMatchesMetadata(status, metadata)
        }

    private fun completedSwapTo(assetId: String, toAmount: BigDecimal) =
        SwapkitTrackResponseDto(
            type = SwapkitTrackType.SWAP,
            status = SwapkitTrackStatus.COMPLETED,
            fromAsset = "ZEC.ZEC",
            fromAmount = BigDecimal("0.1"),
            toAsset = assetId,
            toAmount = toAmount,
            toAddress = DESTINATION,
        )

    /** A `/track` answer describing the swap to BTC with [status]. */
    private fun swapAnswer(status: SwapkitTrackStatus?) =
        completedSwapTo("BTC.BTC", toAmount = BigDecimal("0.0069")).copy(status = status)

    private fun givenTrack(response: SwapkitTrackResponseDto) {
        coEvery { swapkitApiProvider.track(SwapkitTrackRequestDto(hash = DEPOSIT_TX_ID, chainId = "zcash")) } returns
            response
    }

    private fun givenTrackFails(error: OhttpSwapkitErrorException) {
        coEvery { swapkitApiProvider.track(SwapkitTrackRequestDto(hash = DEPOSIT_TX_ID, chainId = "zcash")) } throws
            error
    }

    private fun swapkitError(code: String, status: Int = 404): OhttpSwapkitErrorException =
        OhttpSwapkitErrorException(status = status, error = SwapkitErrorDto(error = code), url = TRACK_URL)

    private fun depositLeg() =
        SwapkitTrackLegDto(
            type = SwapkitTrackType.NATIVE_SEND,
            status = SwapkitTrackStatus.COMPLETED,
            fromAsset = "ZEC.ZEC",
            fromAmount = BigDecimal("-1"),
            toAsset = "ZEC.ZEC",
            toAmount = BigDecimal("-1"),
        )

    private fun metadata() =
        TransactionSwapMetadata(
            depositAddress = MAYA_UA,
            provider = "maya",
            totalFees = Zatoshi(150_000),
            totalFeesUsd = BigDecimal("0.06"),
            lastUpdated = Instant.ofEpochSecond(1_700_000_000),
            origin = SwapAssetTestFixture.zecSimpleAsset(),
            destination = SwapAssetTestFixture.simpleAsset(),
            mode = SwapMode.EXACT_INPUT,
            status = SwapStatus.PENDING,
            amountOutFormatted = BigDecimal("0.007"),
            depositTxId = DEPOSIT_TX_ID,
            chainId = "zcash",
            swapId = "swap-id",
            slippage = BigDecimal("2"),
            deadline = Instant.ofEpochSecond(EXPIRATION),
            affiliateFee = BigDecimal("0.001"),
            amountInFormatted = BigDecimal("0.1"),
            destinationAddress = DESTINATION,
            refundAddress = "u1refund",
            amountInUsd = BigDecimal("3.25"),
            amountOutUsd = BigDecimal("3.1"),
        )

    private fun mayaAsset(
        tokenTicker: String,
        assetId: String,
        usdPrice: String,
        chainTicker: String = tokenTicker,
    ) = SwapkitSwapAsset(
        provider = SwapProvider.MAYA,
        tokenTicker = tokenTicker,
        tokenName = stringRes(tokenTicker.uppercase()),
        tokenIcon = imageRes(0),
        blockchain = SwapAssetTestFixture.blockchain(chainTicker),
        usdPrice = BigDecimal(usdPrice),
        assetId = assetId,
        decimals = 8,
    )
}

private const val TRACK_URL = "https://swapkit.zodl.com/track"

private val OUTCOMES = listOf(SwapStatus.SUCCESS, SwapStatus.REFUNDED, SwapStatus.FAILED)

private const val MAYA_UA = "u1mayavault"

private const val DESTINATION = "bc1qdestination"

private const val EXPIRATION = 1_800_000_000L

private const val DEPOSIT_TX_ID = "9ff08d0a448cc"

private const val USDC_A = "ETH.USDC-0XA0B86991C6218B36C1D19D4A2E9EB0CE3606EB48"

private const val USDC_B = "ETH.USDC-0X0000000000000000000000000000000000000BAD"

/** The shape of the real `/track` answer for a Maya deposit Maya had not observed yet. */
private val DEPOSIT_ONLY_RESPONSE =
    """
    {
      "chainId": "zcash", "hash": "$DEPOSIT_TX_ID", "block": 3518578,
      "type": "native_send", "status": "completed", "trackingStatus": "completed",
      "fromAsset": "ZEC.ZEC", "fromAmount": "-1", "fromAddress": "",
      "toAsset": "ZEC.ZEC", "toAmount": "-1", "toAddress": "",
      "finalisedAt": 1792062897,
      "meta": { "provider": "", "images": { "from": "", "to": "" } },
      "payload": { "memo": "" },
      "legs": [
        {
          "chainId": "zcash", "hash": "$DEPOSIT_TX_ID", "block": 3518578,
          "type": "native_send", "status": "completed", "trackingStatus": "completed",
          "fromAsset": "ZEC.ZEC", "fromAmount": "-1", "fromAddress": "",
          "toAsset": "ZEC.ZEC", "toAmount": "-1", "toAddress": "",
          "finalisedAt": 1792062897
        }
      ]
    }
    """.trimIndent()
