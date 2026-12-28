package co.electriccoin.zcash.ui.common.usecase

import android.os.Looper
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import cash.z.ecc.android.sdk.MigrationState
import cash.z.ecc.android.sdk.OrchardMigrationSdk
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.PercentDecimal
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.MessageAvailabilityDataSource
import co.electriccoin.zcash.ui.common.datasource.WalletSnapshotDataSource
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.WalletSnapshot
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.toStorageKeyId
import co.electriccoin.zcash.ui.common.provider.HasSeenMigrationCompleteStorageProvider
import co.electriccoin.zcash.ui.common.provider.MigrationUpgradeNoticeStorageProvider
import co.electriccoin.zcash.ui.common.provider.NetworkState
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.HomeMessageCacheRepository
import co.electriccoin.zcash.ui.common.repository.HomeMessageData
import co.electriccoin.zcash.ui.common.repository.MigrationHomeMessage
import co.electriccoin.zcash.ui.common.repository.MigrationLiveReadout
import co.electriccoin.zcash.ui.common.repository.SaplingLeftoverHomeMessageData
import co.electriccoin.zcash.ui.common.repository.SaplingMigrationHomeMessageData
import co.electriccoin.zcash.ui.common.repository.WalletConnectionStatus
import co.electriccoin.zcash.ui.common.repository.walletConnectionStatusFlow
import co.electriccoin.zcash.ui.common.wallet.ExchangeRateState
import co.electriccoin.zcash.ui.design.theme.ZcashTheme
import co.electriccoin.zcash.ui.design.util.getString
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.home.migration.MigrationMessage
import co.electriccoin.zcash.ui.screen.home.migration.MigrationMessageState
import co.electriccoin.zcash.ui.screen.migration.saplingleftover.SaplingLeftoverArgs
import co.electriccoin.zcash.ui.screen.migration.setup.MigrationSetupArgs
import co.electriccoin.zcash.ui.screen.migration.setup.SaplingMigrationSetupArgs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import co.electriccoin.zcash.ui.design.R as DesignR

/**
 * The Home migration banner and its taps while the wallet catches up with new blocks: the real Home message use case,
 * migration banner source, Sapling guard, pending-migration reader and banner composable, over synthetic wallet state.
 * No wallet, no network.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Suppress("LargeClass")
class HomeSaplingBannerFlickerRegressionTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    // The Sapling offer and the Orchard one render the same copy, so a banner is told apart by its source message.
    private val saplingTitle = "Sapling offer"
    private val leftoverTitle = "Sapling leftover"
    private val orchardTitle = "Orchard banner"
    private val saplingOffers = mutableSetOf<MigrationMessageState>()
    private val saplingLeftovers = mutableSetOf<MigrationMessageState>()

    private val sdkAccount = sdkAccount(seed = 0)
    private val keyId = sdkAccount.accountUuid.toStorageKeyId()

    private val selected = MutableStateFlow<WalletAccount?>(null)
    private val accounts = MutableStateFlow<List<WalletAccount>?>(null)
    private val orchardBalance = MutableStateFlow<Zatoshi?>(null)
    private val migrationState = MutableStateFlow<MigrationState>(MigrationState.NotStarted)
    private val pending = MutableStateFlow(false)
    private val isReadoutFailing = MutableStateFlow(false)
    private val snapshot = MutableStateFlow<WalletSnapshot?>(snapshot(Synchronizer.Status.SYNCED))

    /** Every banner Home emitted, built when it was emitted as HomeVM does; null is no migration banner. */
    private val banners = mutableListOf<MigrationMessageState?>()
    private val destinations = mutableListOf<Any>()
    private lateinit var guard: SaplingMigrationGuard

    @Test
    fun routineNewBlockSyncKeepsTheSaplingBanner() =
        runTest {
            start()
            repeat(3) { routineBlockSync() }

            assertOnlyTitleOnceShown(saplingTitle)
        }

    @Test
    fun subSecondBlockSyncKeepsTheSaplingBanner() =
        runTest {
            start()
            catchUp(millis = 500L)
            synced()

            assertOnlyTitleOnceShown(saplingTitle)
        }

    @Test
    fun slowEngineReadoutOnReopenDoesNotFirstOfferOrchard() =
        runTest {
            start(readoutDelayMillis = 4_000L)
            step(5_000L)

            assertOnlyTitleOnceShown(saplingTitle)
        }

    @Test
    fun tappingTheSaplingBannerDuringCatchUpDoesNotNavigateAndWorksAgainOnceSynced() =
        runTest {
            start()

            catchUp()
            assertEquals(saplingTitle, titles().last())
            moreButton(banners.last()).assertIsNotEnabled()
            assertEquals(emptyList(), tap(banners.last()))

            synced()
            moreButton(banners.last()).assertIsEnabled()
            assertOpensSaplingSetup(banners.last())
        }

    @Test
    fun aTapCapturedBeforeCatchUpDoesNotNavigateDuringIt() =
        runTest {
            start()
            val stale = banners.last()

            catchUp()

            assertEquals(emptyList(), tap(stale))
        }

    @Test
    fun aStaleSaplingTapIsRefusedOnceAnOrchardRunIsActive() =
        assertStaleSaplingTapRefused { migrationState.value = MigrationState.SplitPendingConfirmation }

    @Test
    fun aStaleSaplingTapIsRefusedOnceAMigrationIsPending() = assertStaleSaplingTapRefused { pending.value = true }

    @Test
    fun aStaleSaplingTapIsRefusedOnceTheSaplingBalanceIsBelowTheMinimum() =
        assertStaleSaplingTapRefused { select(sdkAccount, sapling = BELOW_MINIMUM) }

    @Test
    fun aStaleSaplingTapIsRefusedOnceAnotherAccountIsSelected() =
        assertStaleSaplingTapRefused { select(sdkAccount(seed = 1), sapling = 0L) }

    @Test
    fun aStaleSaplingTapIsRefusedAfterSteppingAside() =
        assertStaleSaplingTapRefused { guard.stepAside(keyId, SAPLING) }

    @Test
    fun aStaleOrchardStartTapIsRefusedOnceSaplingRanksAhead() =
        runTest {
            start(sapling = BELOW_MINIMUM)
            val stale = banners.last()
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(stale).distinct())

            select(sdkAccount, sapling = SAPLING)
            step(SETTLE_MILLIS)

            assertEquals(saplingTitle, titles().last())
            assertEquals(emptyList(), tap(stale))
        }

    @Test
    fun coldStartSyncWithBothPoolsEligibleNeverOffersOrchard() =
        runTest {
            start(status = Synchronizer.Status.SYNCING)

            assertTrue(orchardTitle !in titles(), "Banner titles during cold start sync: ${titles()}")
            assertEquals(emptyList(), tap(banners.lastOrNull()))

            synced()
            assertEquals(saplingTitle, titles().last())
            assertTrue(orchardTitle !in titles(), "Banner titles: ${titles()}")
            assertOpensSaplingSetup(banners.last())
        }

    @Test
    fun anOrchardOnlyWalletKeepsItsBannerAndTapThroughSync() =
        runTest {
            start(sapling = BELOW_MINIMUM, status = Synchronizer.Status.SYNCING)
            assertNoBannerYet()

            synced()
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(banners.last()).distinct())
            routineBlockSync()
            catchUp()

            assertOnlyTitleOnceShown(orchardTitle)
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(banners.last()).distinct())
        }

    @Test
    fun anOrchardRunStartingDuringCatchUpDropsTheSaplingBanner() =
        assertSaplingBannerDroppedDuringCatchUp {
            migrationState.value = MigrationState.SplitPendingConfirmation
        }

    @Test
    fun aMigrationBecomingPendingDuringCatchUpDropsTheSaplingBanner() =
        assertSaplingBannerDroppedDuringCatchUp { pending.value = true }

    @Test
    fun switchingAccountDuringCatchUpDoesNotCarryTheSaplingBannerOver() =
        assertSaplingBannerDroppedDuringCatchUp { select(sdkAccount(seed = 1), sapling = 0L) }

    @Test
    fun aSteppedAsideWalletKeepsTheOrchardBannerThroughSync() =
        runTest {
            start()
            guard.stepAside(keyId, SAPLING)
            step(SETTLE_MILLIS)
            assertEquals(orchardTitle, titles().last())
            val steppedAsideFrom = banners.size - 1

            routineBlockSync()

            assertEquals(listOf<String?>(orchardTitle), titles().drop(steppedAsideFrom).distinct())
        }

    @Test
    fun anActiveSplitRunWithBothPoolsEligibleKeepsTheOrchardBannerAndTap() =
        runTest {
            migrationState.value = MigrationState.SplitPendingConfirmation
            start(status = Synchronizer.Status.SYNCING)
            assertNoBannerYet()

            synced()
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(banners.last()).distinct())
            routineBlockSync()
            catchUp()
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(banners.last()).distinct())

            synced()
            pending.value = true
            step(SETTLE_MILLIS)

            assertOnlyTitleOnceShown(orchardTitle)
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(banners.last()).distinct())
        }

    @Test
    fun aStaleSplitRunTapIsRefusedOnceTheRunEndsAndSaplingRanksAhead() =
        runTest {
            migrationState.value = MigrationState.SplitPendingConfirmation
            start()
            val stale = banners.last()

            migrationState.value = MigrationState.NotStarted
            step(SETTLE_MILLIS)

            assertEquals(saplingTitle, titles().last())
            assertEquals(emptyList(), tap(stale))
            assertOpensSaplingSetup(banners.last())
        }

    @Test
    fun steppingAsideDuringCatchUpOpensOrchardUntilTheSaplingBalanceChanges() =
        runTest {
            start()
            catchUp(millis = 500L)

            guard.stepAside(keyId, SAPLING)
            step(WITHIN_CATCH_UP_MILLIS)

            val steppedAside = banners.last()
            assertEquals(orchardTitle, titles().last())
            assertEquals(listOf<Any>(MigrationSetupArgs), tap(steppedAside).distinct())

            synced()
            select(sdkAccount, sapling = SAPLING + 1)
            step(SETTLE_MILLIS)

            assertEquals(saplingTitle, titles().last())
            assertEquals(emptyList(), tap(steppedAside))
            assertOpensSaplingSetup(banners.last())
        }

    @Test
    fun aFailedReadoutWithBothPoolsEligibleOffersNeitherPool() =
        runTest {
            isReadoutFailing.value = true
            start()

            assertTrue(titles().all { it == null }, "Banner titles: ${titles()}")

            isReadoutFailing.value = false
            step(SETTLE_MILLIS)

            assertOnlyTitleOnceShown(saplingTitle)
            assertOpensSaplingSetup(banners.last())
        }

    @Test
    fun aLongResumeWithSaplingHeldAsValuePendingNeverOffersOrchard() =
        assertNoWrongPoolOfferWhileSaplingIsPending(valuePending = SAPLING)

    @Test
    fun aLongResumeWithSaplingHeldAsChangePendingNeverOffersOrchard() =
        assertNoWrongPoolOfferWhileSaplingIsPending(changePending = SAPLING)

    @Test
    fun reopeningWithSaplingHeldAsPendingNeverOffersOrchard() =
        runTest {
            start(sapling = 0L, status = Synchronizer.Status.SYNCING, valuePending = SAPLING)
            step(LONG_GAP_MILLIS)

            assertTrue(orchardTitle !in titles(), "Banner titles while catching up: ${titles()}")
            assertEquals(emptyList(), tap(banners.lastOrNull()))

            select(sdkAccount, sapling = SAPLING)
            synced()

            assertOnlyTitleOnceShown(saplingTitle)
            assertOpensSaplingSetup(banners.last())
        }

    @Test
    fun routineSyncsKeepTheLeftoverBannerWithoutOfferingOrchard() =
        runTest {
            start(sapling = LEFTOVER, ironwood = IRONWOOD)
            repeat(3) { routineBlockSync() }

            assertOnlyTitleOnceShown(leftoverTitle)
        }

    @Test
    fun aLeftoverIsShownFirstAfterAColdStartSync() =
        runTest {
            start(sapling = LEFTOVER, ironwood = IRONWOOD, status = Synchronizer.Status.SYNCING)
            synced()

            assertOnlyTitleOnceShown(leftoverTitle)
        }

    @Test
    fun theLeftoverBannerOpensItsScreenOnlyWhileSynced() =
        runTest {
            start(sapling = LEFTOVER, ironwood = IRONWOOD)
            assertEquals(listOf<Any>(SaplingLeftoverArgs(keyId)), tap(banners.last()).distinct())
            val stale = banners.last()

            catchUp()
            moreButton(banners.last()).assertIsNotEnabled()
            assertEquals(emptyList(), tap(banners.last()))
            assertEquals(emptyList(), tap(stale))

            synced()
            assertEquals(listOf<Any>(SaplingLeftoverArgs(keyId)), tap(banners.last()).distinct())
        }

    @Test
    fun aStaleLeftoverTapIsRefusedOnceItGrewIntoAnOffer() =
        assertStaleLeftoverTapRefused { select(sdkAccount, sapling = SAPLING, ironwood = IRONWOOD) }

    @Test
    fun aStaleLeftoverTapIsRefusedOnceAnotherAccountIsSelected() =
        assertStaleLeftoverTapRefused { select(sdkAccount(seed = 1), sapling = LEFTOVER, ironwood = IRONWOOD) }

    @Test
    fun aStaleLeftoverTapIsRefusedOnceAMigrationIsPending() = assertStaleLeftoverTapRefused { pending.value = true }

    @Test
    fun aStaleLeftoverTapIsRefusedOnceAnOrchardRunIsActive() =
        assertStaleLeftoverTapRefused { migrationState.value = MigrationState.SplitPendingConfirmation }

    @Test
    fun aStaleLeftoverTapIsRefusedOnceLocked() = assertStaleLeftoverTapRefused { guard.stepAside(keyId, LEFTOVER) }

    @Test
    fun aSmallSaplingAmountStillConfirmingNeverHidesTheOrchardBanner() =
        runTest {
            start(sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            repeat(3) {
                catchUp()
                assertEquals(orchardTitle, titles().last())
                assertEquals(listOf<Any>(MigrationSetupArgs), tap(banners.last()).distinct())
                synced()
            }

            assertOnlyTitleOnceShown(orchardTitle)
        }

    @Test
    fun aNoteStillConfirmingAfterALockNeverHidesTheOrchardBanner() =
        runTest {
            start(sapling = LEFTOVER, ironwood = IRONWOOD)
            guard.stepAside(keyId, LEFTOVER)
            select(sdkAccount, sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            step(SETTLE_MILLIS)
            assertEquals(orchardTitle, titles().last())
            val lockedFrom = banners.size - 1

            repeat(3) { assertOrchardStaysThroughCatchUp() }

            assertEquals(listOf<String?>(orchardTitle), titles().drop(lockedFrom).distinct())
        }

    @Test
    fun aDepositDuringASyncHoldsOrchardBackAgain() =
        runTest {
            start(sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            assertOrchardStaysThroughCatchUp()
            val stale = banners.last()
            catchUp(millis = 500L)

            select(sdkAccount, sapling = 0L, valuePending = LEFTOVER + 1, ironwood = IRONWOOD)
            step(WITHIN_CATCH_UP_MILLIS)

            assertEquals(null, titles().last())
            assertEquals(emptyList(), tap(stale))
        }

    @Test
    fun aVerdictIsNotReusedForAnotherAccount() =
        runTest {
            start(sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            assertOrchardStaysThroughCatchUp()
            val stale = banners.last()
            catchUp(millis = 500L)

            select(sdkAccount(seed = 1), sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            step(WITHIN_CATCH_UP_MILLIS)

            assertEquals(null, titles().last())
            assertEquals(emptyList(), tap(stale))
        }

    @Test
    fun pendingFundsThatReachTheOfferStillHoldOrchardBackDuringASync() =
        runTest {
            start(sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            assertOrchardStaysThroughCatchUp()
            select(sdkAccount, sapling = 0L, valuePending = SAPLING, ironwood = IRONWOOD)
            step(SETTLE_MILLIS)
            assertEquals(orchardTitle, titles().last())
            val stale = banners.last()

            catchUp()

            assertEquals(null, titles().last())
            assertEquals(emptyList(), tap(stale))
        }

    @Test
    fun aLeftoverThatConfirmsDuringASyncReplacesTheOrchardBanner() =
        runTest {
            start(sapling = 0L, valuePending = LEFTOVER, ironwood = IRONWOOD)
            val stale = banners.last()
            catchUp(millis = 500L)

            select(sdkAccount, sapling = LEFTOVER, ironwood = IRONWOOD)
            step(WITHIN_CATCH_UP_MILLIS)

            assertEquals(leftoverTitle, titles().last())
            assertEquals(emptyList(), tap(stale))
        }

    /** Home hides every migration banner once a sync runs long, so only a brief catch-up can tell the pools apart. */
    private fun TestScope.assertOrchardStaysThroughCatchUp() {
        catchUp()
        assertEquals(orchardTitle, titles().last())
        synced()
    }

    /** A leftover tap captured while it was shown, then invoked after [change] has settled. */
    private fun assertStaleLeftoverTapRefused(change: () -> Unit) =
        runTest {
            start(sapling = LEFTOVER, ironwood = IRONWOOD)
            val stale = banners.last()

            change()
            step(SETTLE_MILLIS)

            assertNotEquals(leftoverTitle, titles().last().takeIf { selected.value?.sdkAccount == sdkAccount })
            assertEquals(emptyList(), tap(stale))
        }

    /** After a larger gap the SDK may report nothing available until scanning catches up. */
    private fun assertNoWrongPoolOfferWhileSaplingIsPending(
        changePending: Long = 0L,
        valuePending: Long = 0L,
    ) =
        runTest {
            start()
            val stale = banners.last()

            catchUp(millis = 500L)
            select(sdkAccount, sapling = 0L, changePending = changePending, valuePending = valuePending)
            step(LONG_GAP_MILLIS)

            assertTrue(orchardTitle !in titles(), "Banner titles while catching up: ${titles()}")
            assertEquals(emptyList(), tap(stale))
            assertEquals(emptyList(), tap(banners.last()))

            select(sdkAccount, sapling = SAPLING)
            synced()

            assertEquals(saplingTitle, titles().last())
            assertTrue(orchardTitle !in titles(), "Banner titles: ${titles()}")
            assertOpensSaplingSetup(banners.last())
        }

    /** A Sapling tap captured while eligible, then invoked after [change] has settled on a synced wallet. */
    private fun assertStaleSaplingTapRefused(change: () -> Unit) =
        runTest {
            start()
            val stale = banners.last()
            assertOpensSaplingSetup(stale)

            change()
            step(SETTLE_MILLIS)

            val opened = tap(stale)
            assertTrue(opened.none { it is SaplingMigrationSetupArgs }, "Stale Sapling tap opened $opened")
        }

    private fun assertSaplingBannerDroppedDuringCatchUp(change: () -> Unit) =
        runTest {
            start()
            val stale = banners.last()
            catchUp(millis = 500L)

            change()
            step(WITHIN_CATCH_UP_MILLIS)

            assertNotEquals(saplingTitle, titles().last())
            assertTrue(tap(stale).none { it is SaplingMigrationSetupArgs })
        }

    private fun TestScope.step(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    /** One block behind, as after every new block. */
    private fun TestScope.catchUp(millis: Long = SYNC_MILLIS) {
        snapshot.value = snapshot(Synchronizer.Status.SYNCING)
        step(millis)
    }

    /** A wallet that starts behind shows its own status first: the migration waits until it is synced (MOB-2338). */
    private fun assertNoBannerYet() = assertTrue(titles().all { it == null }, "Banner titles: ${titles()}")

    private fun TestScope.synced() {
        snapshot.value = snapshot(Synchronizer.Status.SYNCED)
        step(SETTLE_MILLIS)
    }

    private fun TestScope.routineBlockSync() {
        catchUp()
        synced()
    }

    /** Where tapping [banner] (card and button) navigates to, including work the tap posts or launches. */
    private fun TestScope.tap(banner: MigrationMessageState?): List<Any> {
        destinations.clear()
        banner?.onClick?.invoke()
        banner?.onButtonClick?.invoke()
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
        return destinations.toList()
    }

    private fun TestScope.assertOpensSaplingSetup(banner: MigrationMessageState?) =
        assertEquals(listOf<Any>(SaplingMigrationSetupArgs(keyId)), tap(banner).distinct())

    /** The banner must neither change its title nor disappear after it first showed up. */
    private fun assertOnlyTitleOnceShown(expected: String) {
        val titles = titles()
        assertEquals(listOf<String?>(expected), titles.dropWhile { it == null }.distinct(), "Banner titles: $titles")
    }

    private val rendered = mutableStateOf<MigrationMessageState?>(null)
    private var isContentSet = false

    private fun render(banner: MigrationMessageState?) {
        if (!isContentSet) {
            compose.setContent {
                val state by rendered
                ZcashTheme { state?.let { MigrationMessage(PaddingValues(), it) } }
            }
            isContentSet = true
        }
        rendered.value = banner
        compose.waitForIdle()
    }

    /** The pool of each emitted banner, null when none renders the expected title. */
    private fun titles(): List<String?> =
        banners.map { banner ->
            render(banner)
            val (name, expected) =
                when (banner) {
                    in saplingOffers -> {
                        saplingTitle to stringRes(DesignR.string.saplingMigrationHome_title)
                    }

                    in saplingLeftovers -> {
                        leftoverTitle to
                            stringRes(DesignR.string.saplingLeftoverHome_title, stringRes(Zatoshi(LEFTOVER)))
                    }

                    else -> {
                        orchardTitle to stringRes(DesignR.string.migrationHome_requiredTitle)
                    }
                }
            val isRendered =
                banner != null &&
                    runCatching { compose.onNodeWithText(expected.getString(context)).assertExists() }.isSuccess
            name.takeIf { isRendered }
        }

    private fun moreButton(banner: MigrationMessageState?): SemanticsNodeInteraction {
        render(banner)
        return compose.onNodeWithText(context.getString(DesignR.string.general_more))
    }

    private fun select(
        sdkAccount: Account,
        sapling: Long,
        changePending: Long = 0L,
        valuePending: Long = 0L,
        ironwood: Long = 0L,
    ) {
        val account =
            ZodlAccount(
                sdkAccount = sdkAccount,
                unifiedAddress = "u",
                transparentAddress = "t",
                saplingAddress = "s",
                orchardBalance = balance(ORCHARD),
                saplingBalance = balance(sapling, changePending, valuePending),
                ironwoodBalance = balance(ironwood),
                transparentBalance = Zatoshi(0L),
                isSelected = true,
                tpqBalance = TPQBalance.ZERO,
            )
        accounts.value = listOf(account)
        selected.value = account
        orchardBalance.value = Zatoshi(ORCHARD)
    }

    private fun TestScope.start(
        sapling: Long = SAPLING,
        status: Synchronizer.Status = Synchronizer.Status.SYNCED,
        readoutDelayMillis: Long = 0L,
        valuePending: Long = 0L,
        ironwood: Long = 0L,
    ) {
        select(sdkAccount, sapling, valuePending = valuePending, ironwood = ironwood)
        snapshot.value = snapshot(status)
        val accountDataSource =
            mockk<AccountDataSource> {
                every { selectedAccount } returns selected
                every { allAccounts } returns accounts
            }
        val walletSnapshot =
            mockk<WalletSnapshotDataSource> {
                every { observe() } returns snapshot
            }
        val sdk =
            mockk<OrchardMigrationSdk> {
                coEvery { getMigrationTransferStates() } returns null
                coEvery { estimatedChainTip() } returns 100L
                coEvery { estimatedSecondsPerBlock() } returns 75L
                coEvery { getMigrationStateUnreconciled() } answers { migrationState.value }
                coEvery { migrationDustThresholdZatoshi() } returns 10_000L
                coEvery { migratableOrchardTotal() } returns ORCHARD
                every { nu7ActivationHeight } returns 0L
            }
        val getSdk =
            mockk<GetOrchardMigrationSdkUseCase> {
                coEvery { this@mockk() } returns sdk
                coEvery { this@mockk(any<String>()) } returns sdk
            }
        val observePending =
            ObservePendingMigrationUseCase(
                mockk<SynchronizerProvider> {
                    val wallet =
                        mockk<Synchronizer> {
                            every { hasPendingMigration(any()) } answers {
                                if (firstArg<AccountUuid>() == sdkAccount.accountUuid) {
                                    pending
                                } else {
                                    MutableStateFlow(false)
                                }
                            }
                        }
                    every { synchronizer } returns MutableStateFlow(wallet)
                    coEvery { getSynchronizerOrNull() } returns wallet
                }
            )
        val hasSeen =
            mockk<HasSeenMigrationCompleteStorageProvider> {
                every { observe() } returns flowOf(false)
                coEvery { get() } returns false
            }
        val notice =
            mockk<MigrationUpgradeNoticeStorageProvider> {
                every { observePendingForSelected() } returns flowOf(false)
            }
        guard = SaplingMigrationGuard(accountDataSource, walletSnapshot, getSdk, hasSeen, notice, observePending)
        val source =
            MigrationHomeMessageSourceImpl(
                context = context,
                accountDataSource = accountDataSource,
                getOrchardMigrationSdk = getSdk,
                observeMigrationLiveReadout =
                    mockk<ObserveMigrationLiveReadoutUseCase> {
                        // Mirrors the real use case on a driver cache miss: a delayed fresh read holds the first
                        // value back, and a failed one emits null.
                        every { this@mockk(any()) } answers {
                            flow {
                                delay(readoutDelayMillis)
                                emitAll(
                                    combine(migrationState, isReadoutFailing) { state, isFailing ->
                                        readout(state).takeUnless { isFailing }
                                    }
                                )
                            }
                        }
                    },
                getOrchardBalance =
                    mockk<GetOrchardBalanceUseCase> {
                        every { observe() } returns orchardBalance
                    },
                walletSnapshotDataSource = walletSnapshot,
                hasSeenMigrationCompleteStorageProvider = hasSeen,
                isBackgroundExecutionAvailableProvider = mockk(relaxed = true),
                navigationRouter =
                    mockk<NavigationRouter>(relaxed = true) {
                        every { forward(*anyVararg()) } answers {
                            destinations.addAll(firstArg<Array<Any>>().toList())
                        }
                    },
                migrationUpgradeNoticeStorageProvider = notice,
                saplingMigrationGuard = guard,
                observePendingMigration = observePending,
            )
        val connectionStatus = MutableStateFlow<WalletConnectionStatus>(WalletConnectionStatus.Pending)
        backgroundScope.launch {
            walletConnectionStatusFlow(
                snapshots = snapshot,
                networkState = flowOf(NetworkState.ONLINE),
                isTorEnabled = flowOf(false),
                isInForeground = flowOf(true),
                timeSource = testTimeSource
            ).collect { next -> connectionStatus.update { next } }
        }
        val useCase =
            GetHomeMessageUseCase(
                walletBackupMessageUseCase =
                    mockk { every { observe() } returns flowOf(WalletBackupData.Unavailable) },
                crashReportingStorageProvider = mockk { every { observe() } returns flowOf(false) },
                walletSnapshotDataSource = walletSnapshot,
                walletConnectionStatusRepository =
                    mockk { every { this@mockk.status } returns connectionStatus },
                getIsWalletSyncing = mockk(),
                exchangeRateRepository =
                    mockk {
                        every { state } returns MutableStateFlow<ExchangeRateState>(mockk<ExchangeRateState.Data>())
                    },
                accountDataSource = accountDataSource,
                messageAvailabilityDataSource = mockk<MessageAvailabilityDataSource>(relaxed = true),
                cache = FakeCache(),
                migrationHomeMessageSource = source,
                votingHomeMessageSource =
                    mockk { every { observeIsCoinholderPollingMessageVisible() } returns flowOf(false) },
                observeOhttpOptInVisible = mockk { every { this@mockk() } returns flowOf(false) },
                isTorEnabledStorageProvider = mockk { every { observe() } returns flowOf(false) },
                tpqMigrationEntry = mockk { every { observeIsHomePromptVisible() } returns flowOf(false) },
            )
        backgroundScope.launch {
            useCase.observe().collect { message ->
                banners +=
                    (message as? MigrationHomeMessage)?.let {
                        val state = source.createMessageState(it) as MigrationMessageState
                        if (it is SaplingMigrationHomeMessageData) saplingOffers += state
                        if (it is SaplingLeftoverHomeMessageData) saplingLeftovers += state
                        state
                    }
            }
        }
        step(SETTLE_MILLIS)
    }

    private class FakeCache : HomeMessageCacheRepository {
        override var lastShownMessage: HomeMessageData? = null
        override var lastMessage: HomeMessageData? = null

        override fun init() = Unit

        override fun reset() = Unit
    }

    private fun sdkAccount(seed: Int) = Account.new(AccountUuid.new(ByteArray(16) { (it + seed).toByte() }))

    private fun readout(state: MigrationState) =
        MigrationLiveReadout(
            states = null,
            estimatedTip = 0,
            estimatedSecondsPerBlock = 0,
            migrationState = state,
            hasOverdueTransfers = false,
        )

    private fun snapshot(status: Synchronizer.Status) =
        WalletSnapshot(
            status = status,
            progress = PercentDecimal(if (status == Synchronizer.Status.SYNCED) 1f else 0.99f),
            synchronizerError = null,
            isSpendable = true,
            restoringState = WalletRestoringState.SYNCING,
            isChainTipFresh = true,
        )

    private fun balance(
        available: Long,
        changePending: Long = 0L,
        valuePending: Long = 0L,
    ) =
        WalletBalance(
            available = Zatoshi(available),
            changePending = Zatoshi(changePending),
            valuePending = Zatoshi(valuePending),
            locked = Zatoshi(0L),
        )
}

private const val SAPLING = 2_000_000L
private const val BELOW_MINIMUM = SAPLING_MIGRATION_MIN_ZATOSHI - 1
private const val LEFTOVER = 500_000L
private const val IRONWOOD = 100_000_000L
private const val ORCHARD = 100_000_000L
private const val SYNC_MILLIS = 3_000L
private const val LONG_GAP_MILLIS = 60_000L
private const val SETTLE_MILLIS = 5_000L

/** Long enough for a change to show, and short enough for a 500 ms old catch-up not to read as a sync yet. */
private const val WITHIN_CATCH_UP_MILLIS = 2_500L
