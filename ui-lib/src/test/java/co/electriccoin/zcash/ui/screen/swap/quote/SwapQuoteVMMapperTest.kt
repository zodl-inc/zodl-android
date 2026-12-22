package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.SwapDepositPayment
import co.electriccoin.zcash.ui.common.datasource.SwapTransactionProposal
import co.electriccoin.zcash.ui.common.model.DynamicSwapAddress
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.swapkit.SwapkitSwapQuote
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.selectSwapQuote
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.withStyle
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant

/**
 * The quote sheet's "Swap from" / "Pay from" row must name whichever account is selected, not a
 * hardcoded "Zodl" — a Ledger or Keystone account has to be named correctly. The row itself is
 * only shown for a cross-chain quote; a ZEC-to-ZEC on-ramp quote drops it entirely. A swap quote carries its
 * provider's logo beside the title; a CrossPay quote carries none. The comparison lists the best quote first.
 *
 * Runs under Robolectric because [SwapQuoteVMMapper] resolves `FiatCurrency.USD.symbol`, which
 * needs the real ICU currency data that a plain JVM unit test does not have.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SwapQuoteVMMapperTest {
    private val defaultUuid = AccountUuid.new(ByteArray(16) { it.toByte() })
    private val sdkAccount = Account.new(defaultUuid)
    private val mapper = SwapQuoteVMMapper()
    private val destinationAsset = SwapAssetTestFixture.asset(tokenTicker = "usdc", chainTicker = "eth")

    @Test
    fun theFromRowNamesTheSelectedZashiAccount() {
        val fromRow = createItems(account = zashi(), destinationAsset = destinationAsset).first()

        assertEquals(R.string.accounts_zashi, fromRow.title.resourceId())
    }

    @Test
    fun theFromRowNamesTheSelectedKeystoneAccount() {
        val fromRow = createItems(account = keystone(), destinationAsset = destinationAsset).first()

        assertEquals(R.string.accounts_keystone, fromRow.title.resourceId())
    }

    @Test
    fun theFromRowNamesTheSelectedLedgerAccount() {
        val fromRow = createItems(account = ledger(), destinationAsset = destinationAsset).first()

        assertEquals(R.string.accounts_ledger, fromRow.title.resourceId())
    }

    @Test
    fun theFromRowIsAbsentWhenTheDestinationAssetIsZec() {
        val items = createItems(account = zashi(), destinationAsset = SwapAssetTestFixture.zecAsset())

        assertEquals(
            emptyList(),
            items.filter { it.description.resourceId() == R.string.swapAndPay_swapFrom }
        )
    }

    @Test
    fun aSwapQuoteShowsItsProviderLogo() {
        val state = createState(account = zashi(), destinationAsset = destinationAsset, mode = SwapMode.EXACT_INPUT)

        assertEquals(ImageResource.ByDrawable(R.drawable.ic_provider_near), state.providerIcon)
    }

    @Test
    fun aCrossPayQuoteShowsNoProviderLogo() {
        val state = createState(account = zashi(), destinationAsset = destinationAsset, mode = SwapMode.EXACT_OUTPUT)

        assertNull(state.providerIcon)
    }

    @Test
    fun theComparisonListsTheBestQuoteFirstWhateverIsSelected() {
        val near = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT, amountOutFormatted = BigDecimal("99.00"))
        val maya =
            FakeSwapQuote(
                destinationAsset,
                SwapMode.EXACT_INPUT,
                provider = SwapProvider.MAYA,
                amountOutFormatted = BigDecimal("99.01")
            )

        val selectingNear = comparisonOrder(selected = near, quotes = listOf(near, maya))
        val selectingMaya = comparisonOrder(selected = maya, quotes = listOf(near, maya))

        assertEquals(listOf(SwapProvider.MAYA, SwapProvider.NEAR), selectingNear)
        assertEquals(listOf(SwapProvider.MAYA, SwapProvider.NEAR), selectingMaya)
    }

    @Test
    fun theComparisonListsNearFirstOnATie() {
        val near = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT, amountOutFormatted = BigDecimal("99.0"))
        val maya =
            FakeSwapQuote(
                destinationAsset,
                SwapMode.EXACT_INPUT,
                provider = SwapProvider.MAYA,
                amountOutFormatted = BigDecimal("99.00")
            )

        assertEquals(
            listOf(SwapProvider.NEAR, SwapProvider.MAYA),
            comparisonOrder(selected = maya, quotes = listOf(maya, near))
        )
    }

    @Test
    fun thePreselectedQuoteIsTheTopComparisonRowOnATieWhateverTheSourceOrder() {
        val near = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT, amountOutFormatted = BigDecimal("99.0"))
        val maya =
            FakeSwapQuote(
                destinationAsset,
                SwapMode.EXACT_INPUT,
                provider = SwapProvider.MAYA,
                amountOutFormatted = BigDecimal("99.00")
            )

        listOf(listOf(near, maya), listOf(maya, near)).forEach { quotes ->
            val preselected =
                assertIs<SwapQuoteData.Success>(
                    selectSwapQuote(quotes.map { SwapQuoteData.Success(it) }, selected = null)
                ).quote

            assertEquals(SwapProvider.NEAR, preselected.provider)
            assertEquals(preselected.provider, comparisonOrder(selected = preselected, quotes = quotes).first())
        }
    }

    /** Without a known ZEC price the sheet shows no USD value of the amount sold or of the total, never $0.00. */
    @Test
    fun aQuoteWithoutAZecPriceShowsNoUsdValueOfTheAmountSold() {
        val quote = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT, amountInUsd = null)

        val state = createState(account = zashi(), quote = quote)

        assertNull(state.from.fiatAmount)
        assertNull(state.amount.subtitle)
        assertNotNull(state.to.fiatAmount)
    }

    /**
     * Maya takes its fees from the swap, so its fees are the deposit's network fee plus the fees it quoted in USD,
     * converted at the quote's own ZEC rate: 2 USD at 40 USD per ZEC is 0.05 ZEC, with the 0.0001 ZEC network fee
     * 0.0501 ZEC, and 2 USD plus the network fee at 40 USD is 2.004 USD.
     */
    @Test
    fun mayaFeesAreTheNetworkFeePlusTheProviderFeesAtTheQuoteRate() =
        runBlocking {
            val quote = mayaQuote(zecUsdPrice = BigDecimal("40"))

            val state = internalState(quote, proposal = depositOf(quote))

            assertEquals(Zatoshi(5_010_000), state.totalFeesZatoshi)
            assertEquals(0, BigDecimal("2.004").compareTo(state.totalFeesUsd))
            assertEquals(stringRes(Zatoshi(5_010_000)).withStyle(), feesRow(state).title)
        }

    /**
     * A quote whose meta has no ZEC price was given the catalog's ZEC price (see `SwapkitSwapDataSourceTest`): its
     * fees convert at that price, 2 USD at 50 USD per ZEC being 0.04 ZEC.
     */
    @Test
    fun mayaFeesConvertAtTheCatalogZecPriceTheQuoteWasGiven() =
        runBlocking {
            val quote = mayaQuote(zecUsdPrice = BigDecimal("50"))

            val state = internalState(quote, proposal = depositOf(quote))

            assertEquals(Zatoshi(4_010_000), state.totalFeesZatoshi)
            assertEquals(0, BigDecimal("2.005").compareTo(state.totalFeesUsd))
        }

    /**
     * Without a deposit proposal there is no network fee yet: only the provider's fees show, as NEAR's affiliate fee
     * does on main.
     */
    @Test
    fun withoutAProposalNoNetworkFeeIsAdded() {
        val state = internalState(mayaQuote(zecUsdPrice = BigDecimal("40")), proposal = null)

        assertEquals(Zatoshi(5_000_000), state.totalFeesZatoshi)
        assertEquals(0, BigDecimal("2").compareTo(state.totalFeesUsd))
        assertFalse(state.isConfirmable)
    }

    /** One quote alone has nothing to compare: the sheet shows no comparison tabs. */
    @Test
    fun aSingleQuoteHasNoComparison() {
        val near = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT)

        assertNull(createState(account = zashi(), quote = near, successQuotes = listOf(near)).comparison)
        assertNull(createState(account = zashi(), quote = near, successQuotes = emptyList()).comparison)
    }

    /** Exactly the shown quote's row is selected, and a row's tap selects its own provider. */
    @Test
    fun theShownQuotesRowIsTheOnlySelectedOneAndARowTapSelectsItsProvider() {
        val near = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT, amountOutFormatted = BigDecimal("99"))
        val maya =
            FakeSwapQuote(
                destinationAsset,
                SwapMode.EXACT_INPUT,
                provider = SwapProvider.MAYA,
                amountOutFormatted = BigDecimal("98")
            )
        val selected = mutableListOf<SwapProvider>()

        val rows =
            assertNotNull(
                createState(
                    account = zashi(),
                    quote = maya,
                    successQuotes = listOf(near, maya),
                    onSelectProvider = { selected += it }
                ).comparison
            ).rows
        rows.forEach { it.onClick() }

        assertEquals(listOf(false, true), rows.map { it.isSelected })
        assertEquals(listOf(SwapProvider.NEAR, SwapProvider.MAYA), selected)
        assertEquals(
            listOf(
                ImageResource.ByDrawable(R.drawable.ic_provider_near),
                ImageResource.ByDrawable(R.drawable.ic_provider_maya)
            ),
            rows.map { it.icon }
        )
    }

    /** The breakdown follows the shown quote: switching to Maya shows Maya's amount, logo and selection. */
    @Test
    fun theBreakdownFollowsTheShownQuote() {
        val near = FakeSwapQuote(destinationAsset, SwapMode.EXACT_INPUT, amountOutFormatted = BigDecimal("99"))
        val maya =
            FakeSwapQuote(
                destinationAsset,
                SwapMode.EXACT_INPUT,
                provider = SwapProvider.MAYA,
                amountOutFormatted = BigDecimal("98"),
                amountOutUsd = BigDecimal("98"),
            )

        val nearState = createState(account = zashi(), quote = near, successQuotes = listOf(near, maya))
        val mayaState = createState(account = zashi(), quote = maya, successQuotes = listOf(near, maya))

        assertEquals(ImageResource.ByDrawable(R.drawable.ic_provider_near), nearState.providerIcon)
        assertEquals(ImageResource.ByDrawable(R.drawable.ic_provider_maya), mayaState.providerIcon)
        assertNotEquals(nearState.to.amount, mayaState.to.amount)
        assertNotEquals(nearState.to.fiatAmount, mayaState.to.fiatAmount)
        assertEquals(
            SwapProvider.MAYA,
            assertNotNull(mayaState.comparison)
                .rows
                .single { it.isSelected }
                .provider
        )
    }

    /** A CrossPay quote shows no provider logo even when several quotes were compared. */
    @Test
    fun aCrossPayQuoteShowsNoProviderLogoWhateverTheProvider() {
        listOf(SwapProvider.NEAR, SwapProvider.MAYA).forEach { provider ->
            val quote = FakeSwapQuote(destinationAsset, SwapMode.EXACT_OUTPUT, provider = provider)

            assertNull(createState(account = zashi(), quote = quote).providerIcon, "$provider")
        }
    }

    private fun internalState(quote: SwapQuote, proposal: SwapTransactionProposal?) =
        SwapQuoteInternalState(
            proposal = proposal,
            quote = quote,
            account = zashi(),
            isProposalBuilt = proposal != null
        )

    private fun feesRow(state: SwapQuoteInternalState): SwapQuoteInfoItem =
        mapper
            .createState(
                state = state,
                successQuotes = emptyList(),
                back = BackNavigation.PredictiveBack {},
                onSubmitQuoteClick = {},
                onNavigateToOnRampSwap = {},
                onSelectProvider = {}
            ).items
            .single { it.description.resourceId() == R.string.swapAndPay_totalFees }

    /** A Maya quote selling 1 ZEC at [zecUsdPrice] with 2 USD of provider fees. */
    private fun mayaQuote(zecUsdPrice: BigDecimal) =
        SwapkitSwapQuote(
            originUsdPrice = zecUsdPrice,
            destinationUsdPrice = BigDecimal("100000"),
            providerFeesUsd = BigDecimal("2"),
            affiliateFeeUsd = BigDecimal.ZERO,
            provider = SwapProvider.MAYA,
            originAsset = SwapAssetTestFixture.zecAsset(),
            destinationAsset = destinationAsset,
            depositAddress = DynamicSwapAddress(VAULT),
            destinationAddress = DynamicSwapAddress("0xdestination"),
            refundAddress = DynamicSwapAddress("u1refund"),
            amountInFormatted = BigDecimal.ONE,
            amountOutFormatted = BigDecimal("38"),
            slippage = BigDecimal.ONE,
            timestamp = Instant.fromEpochSeconds(0),
            deadline = Instant.fromEpochSeconds(1),
            depositMemo = "=:b:0xdestination/u1refund:200000000/3/0:_/nc:15/0",
            depositMemoAddress = DynamicSwapAddress(MAYA_UA),
            swapId = "swap-id",
            trackingChainId = "zcash",
            minAmountOutFormatted = BigDecimal("37"),
        )

    /** The two-output deposit of [quote], its proposal requiring a 0.0001 ZEC network fee. */
    private suspend fun depositOf(quote: SwapQuote) =
        ExactInputSwapTransactionProposal(
            destination = WalletAddress.Transparent.new(VAULT),
            amount = Zatoshi(100_000_000),
            memo = Memo(""),
            proposal = mockk<Proposal> { every { totalFeeRequired() } returns Zatoshi(10_000) },
            quote = quote,
            memoNote = SwapDepositPayment(address = MAYA_UA, amount = Zatoshi(0), memo = quote.depositMemo),
        )

    private fun comparisonOrder(selected: SwapQuote, quotes: List<SwapQuote>): List<SwapProvider> =
        assertNotNull(createState(account = zashi(), quote = selected, successQuotes = quotes).comparison)
            .rows
            .map { it.provider }

    private fun createItems(
        account: WalletAccount,
        destinationAsset: SwapAsset,
        mode: SwapMode = SwapMode.EXACT_INPUT
    ): List<SwapQuoteInfoItem> = createState(account, destinationAsset, mode).items

    private fun createState(
        account: WalletAccount,
        destinationAsset: SwapAsset,
        mode: SwapMode
    ): SwapQuoteState.Success =
        createState(account = account, quote = FakeSwapQuote(destinationAsset = destinationAsset, mode = mode))

    private fun createState(
        account: WalletAccount,
        quote: SwapQuote,
        successQuotes: List<SwapQuote> = emptyList(),
        onSelectProvider: (SwapProvider) -> Unit = {},
    ): SwapQuoteState.Success =
        mapper.createState(
            state =
                SwapQuoteInternalState(
                    proposal = null,
                    quote = quote,
                    account = account,
                    isProposalBuilt = false
                ),
            successQuotes = successQuotes,
            back = BackNavigation.PredictiveBack {},
            onSubmitQuoteClick = {},
            onNavigateToOnRampSwap = {},
            onSelectProvider = onSelectProvider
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
}

private const val VAULT = "t1bRYLAuvtUspdxYJmYSHtoHVYbzDNHpy6r"

private const val MAYA_UA =
    "u1fcwchlpy2u0t9hdl8wcku8dmvrhwz6lk0jwj2z56ylxhacpn9jnx5sgftx8kv7s97ay37gclcm495panxkz0pyq5479s7vn" +
        "r90a03sdppp4mupw6vmesh7sf2ym99f4gjl9utaw4eyup53vn7hthu7shms0ct79876xtjk7r8qg4p582"
