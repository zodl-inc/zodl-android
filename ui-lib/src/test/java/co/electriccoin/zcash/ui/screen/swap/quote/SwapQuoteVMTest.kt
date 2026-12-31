package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.TransactionProposal
import co.electriccoin.zcash.ui.common.datasource.pays
import co.electriccoin.zcash.ui.common.gift.FakeGiftResources
import co.electriccoin.zcash.ui.common.ledger.LedgerProposalPipeline
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.ApplicationStateProvider
import co.electriccoin.zcash.ui.common.repository.KeystoneProposalRepository
import co.electriccoin.zcash.ui.common.repository.SwapAggregatorRepository
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.TPQSpendWarningRepositoryImpl
import co.electriccoin.zcash.ui.common.usecase.CancelSwapQuoteUseCase
import co.electriccoin.zcash.ui.common.usecase.CancelSwapUseCase
import co.electriccoin.zcash.ui.common.usecase.CreateSwapProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.SelectSwapProviderUseCase
import co.electriccoin.zcash.ui.common.usecase.SubmitProposalUseCase
import co.electriccoin.zcash.ui.common.usecase.createSwapProposalUseCase
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * The ViewModel-level counterpart of [SwapQuoteVMMapperTest]: the "Swap from" / "Pay from" row of a
 * live quote must name whichever account is actually selected, driven through the real
 * [SwapQuoteVMMapper] rather than a mock of it.
 *
 * Runs under Robolectric for the same reason as [SwapQuoteVMMapperTest]: the mapper resolves
 * `FiatCurrency.USD.symbol`, which needs real ICU currency data.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SwapQuoteVMTest {
    private val defaultUuid = AccountUuid.new(ByteArray(16) { it.toByte() })
    private val sdkAccount = Account.new(defaultUuid)
    private val destinationAsset = SwapAssetTestFixture.asset(tokenTicker = "usdc", chainTicker = "eth")

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun theFromRowNamesTheSelectedLedgerAccount() =
        runTest {
            val vm = vm(account = ledger())
            collect(vm)

            assertEquals(R.string.accounts_ledger, fromRowTitle(vm))
        }

    @Test
    fun theFromRowNamesTheSelectedKeystoneAccount() =
        runTest {
            val vm = vm(account = keystone())
            collect(vm)

            assertEquals(R.string.accounts_keystone, fromRowTitle(vm))
        }

    @Test
    fun theFromRowNamesTheSelectedZashiAccount() =
        runTest {
            val vm = vm(account = zashi())
            collect(vm)

            assertEquals(R.string.accounts_zashi, fromRowTitle(vm))
        }

    private fun fromRowTitle(vm: SwapQuoteVM): Int {
        val state = assertNotNull(vm.state.value) as SwapQuoteState.Success
        return state.items
            .first()
            .title
            .resourceId()
    }

    /** A NEAR proposal left over from before the user picked Maya can never be confirmed under the Maya quote. */
    @Test
    fun aProposalOfAnotherProviderCannotBeConfirmed() =
        runTest {
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val nearProposal = proposal(quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"))
            val vm = vm(account = zashi(), shownQuote = mayaQuote, proposal = nearProposal)
            collect(vm)

            val button = (assertNotNull(vm.state.value) as SwapQuoteState.Success).primaryButton
            assertFalse(button.isEnabled)
            assertTrue(button.isLoading)
        }

    @Test
    fun theProposalOfTheShownQuoteCanBeConfirmed() =
        runTest {
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val vm = vm(account = zashi(), shownQuote = mayaQuote, proposal = proposal(mayaQuote))
            collect(vm)

            val button = (assertNotNull(vm.state.value) as SwapQuoteState.Success).primaryButton
            assertTrue(button.isEnabled)
            assertFalse(button.isLoading)
        }

    /** Picking another provider in the comparison rebuilds the proposal for that provider's quote. */
    @Test
    fun selectingAProviderRebuildsTheProposal() =
        runTest {
            val selectSwapProvider = mockk<SelectSwapProviderUseCase>(relaxed = true)
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = nearQuote,
                    otherQuotes = listOf(mayaQuote),
                    selectSwapProvider = selectSwapProvider
                )
            collect(vm)

            val comparison = assertNotNull((vm.state.value as SwapQuoteState.Success).comparison)
            comparison.rows.first { it.provider == SwapProvider.MAYA }.onClick()

            coVerify(exactly = 1) { selectSwapProvider(SwapProvider.MAYA) }
        }

    /** A new provider tap waits for the previous selection to stop, so two never build proposals at once. */
    @Test
    fun aNewSelectionWaitsForThePreviousOneToStop() =
        runTest {
            val events = mutableListOf<String>()
            val selectSwapProvider = mockk<SelectSwapProviderUseCase>()
            coEvery { selectSwapProvider(SwapProvider.MAYA) } coAnswers {
                events += "maya started"
                try {
                    awaitCancellation()
                } finally {
                    events += "maya stopped"
                }
            }
            coEvery { selectSwapProvider(SwapProvider.NEAR) } coAnswers { events += "near started" }
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    otherQuotes = listOf(quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")),
                    selectSwapProvider = selectSwapProvider
                )
            collect(vm)
            val rows = assertNotNull((vm.state.value as SwapQuoteState.Success).comparison).rows

            rows.first { it.provider == SwapProvider.MAYA }.onClick()
            rows.first { it.provider == SwapProvider.NEAR }.onClick()

            assertEquals(listOf("maya started", "maya stopped", "near started"), events)
        }

    /**
     * A second tap on the provider whose selection is still building its proposal is ignored: cancelling that
     * build would leave Confirm loading with no rebuild to follow.
     */
    @Test
    fun aDoubleTapWhileTheSelectionIsBuildingIsIgnored() =
        runTest {
            val events = mutableListOf<String>()
            val selectSwapProvider = mockk<SelectSwapProviderUseCase>()
            coEvery { selectSwapProvider(SwapProvider.MAYA) } coAnswers {
                events += "maya started"
                try {
                    awaitCancellation()
                } finally {
                    events += "maya stopped"
                }
            }
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    otherQuotes = listOf(quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")),
                    selectSwapProvider = selectSwapProvider
                )
            collect(vm)
            val maya =
                assertNotNull((vm.state.value as SwapQuoteState.Success).comparison)
                    .rows
                    .first { it.provider == SwapProvider.MAYA }

            maya.onClick()
            maya.onClick()

            assertEquals(listOf("maya started"), events)
            coVerify(exactly = 1) { selectSwapProvider(SwapProvider.MAYA) }
        }

    /** Once the selection finished, tapping the same provider again runs it again, so a missing build is redone. */
    @Test
    fun aTapAfterTheSelectionFinishedRunsItAgain() =
        runTest {
            val selectSwapProvider = mockk<SelectSwapProviderUseCase>(relaxed = true)
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    otherQuotes = listOf(quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")),
                    selectSwapProvider = selectSwapProvider
                )
            collect(vm)
            val maya =
                assertNotNull((vm.state.value as SwapQuoteState.Success).comparison)
                    .rows
                    .first { it.provider == SwapProvider.MAYA }

            maya.onClick()
            maya.onClick()

            coVerify(exactly = 2) { selectSwapProvider(SwapProvider.MAYA) }
        }

    /**
     * A tap chain A, B, A: B is cancelled while it waits for A, whose native build keeps running after its
     * cancellation. The second A still waits for the first one to stop, so the first one's clear on stopping can
     * never wipe the proposal the second one builds.
     */
    @Test
    fun aSelectionCancelledWhileWaitingStillWaitsForTheOlderOne() =
        runTest {
            val events = mutableListOf<String>()
            val firstMayaStops = CompletableDeferred<Unit>()
            var mayaRuns = 0
            val selectSwapProvider = mockk<SelectSwapProviderUseCase>()
            coEvery { selectSwapProvider(SwapProvider.MAYA) } coAnswers {
                val run = ++mayaRuns
                events += "maya $run started"
                if (run == 1) {
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) { firstMayaStops.await() }
                        events += "maya $run stopped"
                    }
                }
            }
            coEvery { selectSwapProvider(SwapProvider.NEAR) } coAnswers { events += "near started" }
            val vm =
                vm(
                    account = zashi(),
                    shownQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    otherQuotes = listOf(quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")),
                    selectSwapProvider = selectSwapProvider
                )
            collect(vm)
            val rows = assertNotNull((vm.state.value as SwapQuoteState.Success).comparison).rows

            rows.first { it.provider == SwapProvider.MAYA }.onClick()
            rows.first { it.provider == SwapProvider.NEAR }.onClick()
            rows.first { it.provider == SwapProvider.MAYA }.onClick()

            assertEquals(listOf("maya 1 started"), events)

            firstMayaStops.complete(Unit)

            assertEquals(listOf("maya 1 started", "maya 1 stopped", "maya 2 started"), events)
        }

    /** A Keystone proposal is emitted before its PCZT exists; Confirm stays loading until the PCZT is created. */
    @Test
    fun keystoneConfirmStaysDisabledUntilThePcztExists() =
        runTest {
            assertConfirmWaitsForThePczt(keystone())
        }

    /** A Ledger proposal is emitted before its PCZT exists; Confirm stays loading until the PCZT is created. */
    @Test
    fun ledgerConfirmStaysDisabledUntilThePcztExists() =
        runTest {
            assertConfirmWaitsForThePczt(ledger())
        }

    private suspend fun TestScope.assertConfirmWaitsForThePczt(account: WalletAccount) {
        val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
        val proposals = MutableStateFlow<TransactionProposal?>(proposal(mayaQuote))
        var pczt: Pczt? = null
        val pcztCreated = CompletableDeferred<Unit>()
        val createSwapProposal = createSwapProposal(account, proposals) { pczt }
        val submitted = mutableListOf<TransactionProposal?>()
        val submitProposal = mockk<SubmitProposalUseCase>()
        coEvery { submitProposal() } coAnswers { submitted += proposals.value }
        val selectSwapProvider = mockk<SelectSwapProviderUseCase>()
        coEvery { selectSwapProvider(SwapProvider.MAYA) } coAnswers {
            proposals.value = null
            proposals.value = proposal(mayaQuote)
            pcztCreated.await()
            pczt = mockk(relaxed = true)
        }
        val vm =
            vm(
                account = account,
                shownQuote = mayaQuote,
                otherQuotes = listOf(quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")),
                observedProposal = proposals,
                selectSwapProvider = selectSwapProvider,
                createSwapProposal = createSwapProposal,
                submitProposal = submitProposal
            )
        collect(vm)

        assertWaiting(vm)

        assertNotNull((vm.state.value as SwapQuoteState.Success).comparison)
            .rows
            .first { it.provider == SwapProvider.MAYA }
            .onClick()

        assertSteady(vm)

        confirmButton(vm).onClick()

        assertWaiting(vm)
        assertTrue(submitted.isEmpty())

        pcztCreated.complete(Unit)

        assertSteady(vm)
        assertEquals(1, submitted.size)
    }

    /** A provider switch shorter than the loading delay never shows loading: Confirm stays as it was. */
    @Test
    fun aQuickSwitchKeepsConfirmSteady() =
        runTest {
            val nearQuote = quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit")
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val switch = switchableProviders(nearQuote, mayaQuote)
            val vm = switch.vm()
            val buttons = mutableListOf<Pair<Boolean, Boolean>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.state.collect { state ->
                    (state as? SwapQuoteState.Success)?.primaryButton?.let { buttons += it.isEnabled to it.isLoading }
                }
            }
            assertSteady(vm)

            switch.select(vm, SwapProvider.MAYA)
            advanceTimeBy(CONFIRM_LOADING_DELAY_MS.milliseconds - 1.milliseconds)
            switch.build.complete(Unit)
            advanceTimeBy(CONFIRM_LOADING_DELAY_MS.milliseconds)
            runCurrent()

            assertSteady(vm)
            assertTrue(buttons.all { (isEnabled, isLoading) -> isEnabled && !isLoading }, buttons.toString())
        }

    /** A provider switch still rebuilding the proposal after the loading delay shows Confirm loading. */
    @Test
    fun aSlowSwitchShowsLoadingAfterTheDelay() =
        runTest {
            val switch =
                switchableProviders(
                    quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
                )
            val vm = switch.vm()
            collect(vm)

            switch.select(vm, SwapProvider.MAYA)
            advanceTimeBy(CONFIRM_LOADING_DELAY_MS.milliseconds - 1.milliseconds)
            runCurrent()

            assertSteady(vm)

            advanceTimeBy(1.milliseconds)
            runCurrent()

            assertWaiting(vm)

            switch.build.complete(Unit)

            assertSteady(vm)
        }

    /**
     * A Confirm tap during a switch shows loading at once, waits for the new provider's proposal and submits it
     * exactly once, however often it is tapped; the previous provider's proposal is never submitted.
     */
    @Test
    fun aTapDuringASwitchSubmitsTheNewProposalOnce() =
        runTest {
            val mayaQuote = quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
            val switch =
                switchableProviders(quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"), mayaQuote)
            val vm = switch.vm()
            collect(vm)

            switch.select(vm, SwapProvider.MAYA)
            confirmButton(vm).onClick()
            confirmButton(vm).onClick()

            assertWaiting(vm)
            assertTrue(switch.submitted.isEmpty())

            switch.build.complete(Unit)

            assertEquals(1, switch.submitted.size)
            assertTrue(assertNotNull(switch.submitted.single()).pays(mayaQuote))
            assertSteady(vm)
        }

    /** A Confirm tap during a switch whose proposal build fails submits nothing. */
    @Test
    fun aTapDuringAFailedSwitchIsDropped() =
        runTest {
            val switch =
                switchableProviders(
                    quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    quote(provider = SwapProvider.MAYA, depositAddress = "u1maya"),
                    isBuildFailing = true
                )
            val vm = switch.vm()
            collect(vm)

            switch.select(vm, SwapProvider.MAYA)
            confirmButton(vm).onClick()
            switch.build.complete(Unit)

            assertTrue(switch.submitted.isEmpty())
        }

    /** A Confirm tap during a switch is dropped once another provider is picked before the switch finished. */
    @Test
    fun aTapIsDroppedWhenAnotherProviderIsPickedMeanwhile() =
        runTest {
            val switch =
                switchableProviders(
                    quote(provider = SwapProvider.NEAR, depositAddress = "near-deposit"),
                    quote(provider = SwapProvider.MAYA, depositAddress = "u1maya")
                )
            val vm = switch.vm()
            collect(vm)

            switch.select(vm, SwapProvider.MAYA)
            confirmButton(vm).onClick()
            switch.select(vm, SwapProvider.NEAR)
            switch.build.complete(Unit)

            assertTrue(switch.submitted.isEmpty())
            assertSteady(vm)
        }

    /**
     * Two Zashi providers whose quotes [select] switches between: a selection shows the picked quote, drops the
     * proposal and builds the picked quote's once [build] completes, unless [isBuildFailing]. Every submission
     * records the proposal held at that moment in [submitted].
     */
    private inner class SwitchableProviders(
        private val initial: FakeSwapQuote,
        private val other: FakeSwapQuote,
        private val isBuildFailing: Boolean,
    ) {
        val build = CompletableDeferred<Unit>()
        val submitted = mutableListOf<SwapTransactionProposal?>()
        private val shown = MutableStateFlow<SwapQuoteData?>(SwapQuoteData.Success(quote = initial))
        private lateinit var proposals: MutableStateFlow<TransactionProposal?>

        suspend fun vm(): SwapQuoteVM {
            proposals = MutableStateFlow(proposal(initial))
            val submitProposal = mockk<SubmitProposalUseCase>()
            coEvery { submitProposal() } coAnswers { submitted += proposals.value as? SwapTransactionProposal }
            val selectSwapProvider = mockk<SelectSwapProviderUseCase>()
            coEvery { selectSwapProvider(any()) } coAnswers {
                val picked = if (firstArg<SwapProvider>() == initial.provider) initial else other
                shown.value = SwapQuoteData.Success(quote = picked)
                proposals.value = null
                build.await()
                if (!isBuildFailing) proposals.value = proposal(picked)
            }
            return vm(
                account = zashi(),
                shownQuote = initial,
                otherQuotes = listOf(other),
                shownQuoteData = shown,
                observedProposal = proposals,
                selectSwapProvider = selectSwapProvider,
                createSwapProposal =
                    mockk(relaxed = true) {
                        coEvery { isBuilt(any()) } answers {
                            (proposals.value as? SwapTransactionProposal)?.pays(firstArg()) == true
                        }
                    },
                submitProposal = submitProposal
            )
        }

        fun select(vm: SwapQuoteVM, provider: SwapProvider) =
            assertNotNull((vm.state.value as SwapQuoteState.Success).comparison)
                .rows
                .first { it.provider == provider }
                .onClick()
    }

    private fun switchableProviders(
        initial: FakeSwapQuote,
        other: FakeSwapQuote,
        isBuildFailing: Boolean = false
    ) = SwitchableProviders(initial, other, isBuildFailing)

    private fun confirmButton(vm: SwapQuoteVM) = (assertNotNull(vm.state.value) as SwapQuoteState.Success).primaryButton

    private fun assertSteady(vm: SwapQuoteVM) {
        val button = confirmButton(vm)
        assertTrue(button.isEnabled)
        assertFalse(button.isLoading)
    }

    private fun assertWaiting(vm: SwapQuoteVM) {
        val button = confirmButton(vm)
        assertFalse(button.isEnabled)
        assertTrue(button.isLoading)
    }

    /** The real readiness check over a hardware wallet's proposal holder, whose PCZT is [pczt]. */
    private fun createSwapProposal(
        account: WalletAccount,
        proposals: StateFlow<TransactionProposal?>,
        pczt: () -> Pczt?
    ) = createSwapProposalUseCase(
        keystoneProposalRepository =
            mockk<KeystoneProposalRepository>(relaxed = true) {
                every { transactionProposal } returns proposals
                every { getProposalPCZT() } answers { pczt() }
            },
        ledgerProposalPipeline =
            mockk<LedgerProposalPipeline>(relaxed = true) {
                every { transactionProposal } returns proposals
                every { getProposalPCZT() } answers { pczt() }
            },
        accountDataSource = mockk<AccountDataSource> { coEvery { getSelectedAccount() } returns account },
    )

    private fun quote(provider: SwapProvider, depositAddress: String) =
        FakeSwapQuote(
            destinationAsset = destinationAsset,
            mode = SwapMode.EXACT_INPUT,
            provider = provider,
            depositAddress = DynamicSwapAddress(depositAddress),
            amountIn = BigDecimal("150"),
        )

    private suspend fun proposal(quote: FakeSwapQuote) =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Unified.new(quote.depositAddress.address),
            amount = Zatoshi(150),
            memo = Memo(""),
            proposal = mockk<Proposal>(relaxed = true),
            quote = quote,
        )

    @Suppress("LongParameterList")
    private fun vm(
        account: WalletAccount,
        shownQuote: FakeSwapQuote = FakeSwapQuote(destinationAsset = destinationAsset, mode = SwapMode.EXACT_INPUT),
        otherQuotes: List<FakeSwapQuote> = emptyList(),
        proposal: TransactionProposal? = null,
        shownQuoteData: Flow<SwapQuoteData?> = MutableStateFlow(SwapQuoteData.Success(quote = shownQuote)),
        observedProposal: Flow<TransactionProposal?> = flowOf(proposal),
        selectSwapProvider: SelectSwapProviderUseCase = mockk(relaxed = true),
        createSwapProposal: CreateSwapProposalUseCase =
            mockk(relaxed = true) { coEvery { isBuilt(any()) } returns true },
        submitProposal: SubmitProposalUseCase = mockk<SubmitProposalUseCase>(relaxed = true),
    ) = SwapQuoteVM(
        observeProposal =
            mockk {
                every { observeNullable() } returns observedProposal
            },
        observeSelectedWalletAccount =
            mockk {
                every { require() } returns flowOf(account)
            },
        applicationStateProvider =
            mockk<ApplicationStateProvider> {
                every { observeOnForeground() } returns emptyFlow()
            },
        swapRepository =
            mockk<SwapAggregatorRepository>(relaxed = true) {
                every { quote } returns shownQuoteData
                every { quotes } returns
                    MutableStateFlow(
                        listOf(SwapQuoteData.Success(quote = shownQuote)) +
                            otherQuotes.map { SwapQuoteData.Success(quote = it) }
                    )
            },
        cancelSwapQuote = mockk<CancelSwapQuoteUseCase>(relaxed = true),
        cancelSwap = mockk<CancelSwapUseCase>(relaxed = true),
        swapQuoteSuccessMapper = SwapQuoteVMMapper(),
        submitProposal = submitProposal,
        selectSwapProvider = selectSwapProvider,
        createSwapProposal = createSwapProposal,
        navigationRouter = mockk<NavigationRouter>(relaxed = true),
        giftResources = FakeGiftResources,
        tpqSpendWarnings = TPQSpendWarningRepositoryImpl(),
    )

    private fun zashi(isSelected: Boolean = true) =
        ZodlAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            saplingAddress = "s",
            orchardBalance = null,
            saplingBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = isSelected,
            tpqBalance = TPQBalance.ZERO,
        )

    private fun keystone(isSelected: Boolean = true) =
        KeystoneAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            orchardBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = isSelected,
        )

    private fun ledger(isSelected: Boolean = true) =
        LedgerAccount(
            sdkAccount = sdkAccount,
            unifiedAddress = "u",
            transparentAddress = "t",
            orchardBalance = null,
            ironwoodBalance = null,
            transparentBalance = null,
            isSelected = isSelected,
            deviceIdentity = "tpk0-deadbeef",
            zip32AccountIndex = Zip32AccountIndex.new(0L),
        )

    private fun StringResource.resourceId(): Int = (this as StringResource.ByResource).resource

    private fun StyledStringResource.resourceId(): Int =
        (this as StyledStringResource.ByStringResource).resource.resourceId()

    private fun TestScope.collect(vm: SwapQuoteVM) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect { } }
    }
}
