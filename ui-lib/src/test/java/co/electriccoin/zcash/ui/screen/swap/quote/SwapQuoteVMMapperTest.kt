package co.electriccoin.zcash.ui.screen.swap.quote

import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.repository.SwapQuoteData
import co.electriccoin.zcash.ui.common.repository.selectSwapQuote
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
        successQuotes: List<SwapQuote> = emptyList()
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
            onBack = {},
            onSubmitQuoteClick = {},
            onNavigateToOnRampSwap = {},
            onSelectProvider = {}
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
