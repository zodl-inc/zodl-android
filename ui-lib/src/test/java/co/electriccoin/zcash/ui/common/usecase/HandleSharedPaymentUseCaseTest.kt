package co.electriccoin.zcash.ui.common.usecase

import android.content.Context
import android.net.Uri
import androidx.navigation.NavBackStackEntry
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.BaseNavigationCommand
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.provider.SynchronizerProvider
import co.electriccoin.zcash.ui.common.repository.GiftCardLinkStore
import co.electriccoin.zcash.ui.common.usecase.Zip321ParseUriValidationUseCase.Zip321ParseUriValidation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.scan.ImageToQrCodeResult
import co.electriccoin.zcash.ui.screen.scan.ImageUriToQrCodeConverter
import co.electriccoin.zcash.ui.screen.send.Send
import co.electriccoin.zcash.ui.screen.send.model.RecipientAddressState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.zecdev.zip321.model.MemoBytes
import org.zecdev.zip321.model.NonNegativeAmount
import org.zecdev.zip321.model.Payment
import org.zecdev.zip321.model.PaymentRequest
import org.zecdev.zip321.model.RecipientAddress
import org.zecdev.zip321.parser.ParserContext
import kotlin.reflect.KClass
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import cash.z.ecc.sdk.model.AddressType as RouteAddressType

/**
 * The validators are mocked: what matters here is what of the shared content reaches them, and what each outcome
 * opens. [tried] records everything handed to the ZIP 321 parser, and a test lists what it should accept in
 * [accepted]; everything else is rejected.
 */
class HandleSharedPaymentUseCaseTest {
    private val context = mockk<Context>()
    private val image = mockk<Uri>()
    private val imageUriToQrCodeConverter = mockk<ImageUriToQrCodeConverter>()
    private val synchronizerProvider = mockk<SynchronizerProvider>()
    private val zip321 = mockk<Zip321ParseUriValidationUseCase>()
    private val resolveRecipientAddress = mockk<ResolveRecipientAddressUseCase>()
    private val rejectIfSelectedAccountCannotSpend = mockk<RejectIfSelectedAccountCannotSpendUseCase>()
    private val giftCardLinkStore = mockk<GiftCardLinkStore>(relaxed = true)
    private val router = FakeNavigationRouter()
    private val showError = mockk<ShowErrorUseCase>(relaxed = true)

    private val tried = mutableListOf<String>()
    private val accepted = mutableMapOf<String, Zip321ParseUriValidation>()
    private val addressTypes = mutableMapOf<String, AddressType>()
    private val tpqAddresses = mutableSetOf<String>()

    private val useCase =
        HandleSharedPaymentUseCase(
            context = context,
            imageUriToQrCodeConverter = imageUriToQrCodeConverter,
            synchronizerProvider = synchronizerProvider,
            zip321ParseUriValidationUseCase = zip321,
            resolveRecipientAddress = resolveRecipientAddress,
            rejectIfSelectedAccountCannotSpend = rejectIfSelectedAccountCannotSpend,
            giftCardLinkStore = giftCardLinkStore,
            navigationRouter = router,
            showError = showError
        )

    @BeforeTest
    fun setUp() {
        coEvery { synchronizerProvider.getSynchronizerOrNull() } returns mockk<Synchronizer>()
        coEvery { zip321(any()) } answers {
            val candidate = firstArg<String>()
            tried += candidate
            accepted[candidate] ?: Zip321ParseUriValidation.Invalid
        }
        coEvery { resolveRecipientAddress(any()) } answers {
            val address = firstArg<String>()
            RecipientAddressState.new(
                address = address,
                type = addressTypes[address] ?: AddressType.Invalid(),
                isTPQ = address in tpqAddresses
            )
        }
        coEvery { rejectIfSelectedAccountCannotSpend(any()) } returns false
    }

    // region whole payload

    @Test
    fun bareAddressIsTriedAsIs() =
        runTest {
            useCase(TRANSPARENT_ADDRESS)

            assertEquals(listOf(TRANSPARENT_ADDRESS), tried)
        }

    @Test
    fun zip321UriKeepsItsQuery() =
        runTest {
            useCase(ZIP321_URI_WITH_MEMO)

            assertEquals(listOf(ZIP321_URI_WITH_MEMO), tried)
        }

    @Test
    fun surroundingWhitespaceIsIgnored() =
        runTest {
            useCase("  $ZIP321_URI_WITH_MEMO\n")

            assertEquals(listOf(ZIP321_URI_WITH_MEMO), tried)
        }

    @Test
    fun punctuationAfterAUriIsKept() =
        runTest {
            useCase("$ZIP321_URI.")

            assertEquals(listOf("$ZIP321_URI."), tried)
        }

    @Test
    fun addressInsideASentenceIsNotUsed() =
        runTest {
            useCase("Please pay me at $TRANSPARENT_ADDRESS thanks")

            assertInvalidContentWithoutValidation()
        }

    @Test
    fun requestWithAnUnencodedLabelIsNotCutShort() =
        runTest {
            // Cut at the apostrophe or the space, this would still be a valid request, without the memo.
            accepted["zcash:$TRANSPARENT_ADDRESS?amount=1&label=Bob"] = zip321Valid(amount = "1", memo = null)

            useCase("zcash:$TRANSPARENT_ADDRESS?amount=1&label=Bob's shop&memo=aGVsbG8")

            assertInvalidContentWithoutValidation()
        }

    @Test
    fun requestWithNonAsciiTextIsNotUsed() =
        runTest {
            useCase("zcash:$TRANSPARENT_ADDRESS?amount=1&label=Café")

            assertInvalidContentWithoutValidation()
        }

    // endregion

    // region what is opened

    @Test
    fun zip321UriOpensSendWithItsAmountAndMemo() =
        runTest {
            accepted[ZIP321_URI_WITH_MEMO] = zip321Valid(amount = "0.0001", memo = "hello")
            addressTypes[TRANSPARENT_ADDRESS] = AddressType.Transparent

            useCase(ZIP321_URI_WITH_MEMO)

            val send =
                Send(
                    recipientAddress = TRANSPARENT_ADDRESS,
                    recipientAddressType = RouteAddressType.TRANSPARENT,
                    amount = 10_000L,
                    memo = "hello"
                )
            assertEquals(listOf<BaseNavigationCommand>(NavigationCommand.ReplaceAll(listOf(send))), router.commands)
            verify(exactly = 0) { showError(any()) }
        }

    @Test
    fun parserRejectsMultiplePaymentsWithoutAddressFallback() =
        runTest {
            accepted[ZIP321_URI] = Zip321ParseUriValidation.MultiplePayments

            useCase(ZIP321_URI)

            assertEquals(emptyList(), router.commands)
            coVerify(exactly = 0) { resolveRecipientAddress(any()) }
            verify { showError(stringRes(R.string.scan_sharedContentInvalid)) }
        }

    @Test
    fun bareAddressOpensSendOverHomeWithoutAmountOrMemo() =
        runTest {
            accepted[TRANSPARENT_ADDRESS] = Zip321ParseUriValidation.SingleAddress(TRANSPARENT_ADDRESS)
            addressTypes[TRANSPARENT_ADDRESS] = AddressType.Transparent

            useCase(TRANSPARENT_ADDRESS)

            val send = Send(recipientAddress = TRANSPARENT_ADDRESS, recipientAddressType = RouteAddressType.TRANSPARENT)
            assertEquals(listOf<BaseNavigationCommand>(NavigationCommand.ReplaceAll(listOf(send))), router.commands)
            verify(exactly = 0) { showError(any()) }
        }

    @Test
    fun addressTheParserRejectsIsStillValidatedByTheSdk() =
        runTest {
            addressTypes[TRANSPARENT_ADDRESS] = AddressType.Tex

            useCase(TRANSPARENT_ADDRESS)

            val send = Send(recipientAddress = TRANSPARENT_ADDRESS, recipientAddressType = RouteAddressType.TEX)
            assertEquals(listOf<BaseNavigationCommand>(NavigationCommand.ReplaceAll(listOf(send))), router.commands)
        }

    @Test
    fun pqOnlyUnifiedAddressOpensSendAsTpq() =
        runTest {
            addressTypes[TRANSPARENT_ADDRESS] = AddressType.Unified
            tpqAddresses += TRANSPARENT_ADDRESS

            useCase(TRANSPARENT_ADDRESS)

            val send = Send(recipientAddress = TRANSPARENT_ADDRESS, recipientAddressType = RouteAddressType.TPQ)
            assertEquals(listOf<BaseNavigationCommand>(NavigationCommand.ReplaceAll(listOf(send))), router.commands)
        }

    @Test
    fun addressTheSdkRejectsIsReportedAsInvalidContent() =
        runTest {
            accepted[TRANSPARENT_ADDRESS] = Zip321ParseUriValidation.SingleAddress(TRANSPARENT_ADDRESS)

            useCase(TRANSPARENT_ADDRESS)

            assertEquals(emptyList(), router.commands)
            verify { showError(stringRes(R.string.scan_sharedContentInvalid)) }
        }

    @Test
    fun requestForSeveralPaymentsIsRejected() =
        runTest {
            accepted[ZIP321_URI] = zip321Valid(amount = "0.0001", memo = null, payments = 2)
            addressTypes[TRANSPARENT_ADDRESS] = AddressType.Transparent

            useCase(ZIP321_URI)

            assertEquals(emptyList(), router.commands)
            verify { showError(stringRes(R.string.scan_sharedContentInvalid)) }
        }

    @Test
    fun withoutAWalletTheShareIsNotReportedAsInvalid() =
        runTest {
            coEvery { synchronizerProvider.getSynchronizerOrNull() } returns null

            useCase(TRANSPARENT_ADDRESS)

            verify(exactly = 1) { showError(stringRes(R.string.scan_sharedNoWallet)) }
            verify(exactly = 0) { showError(stringRes(R.string.scan_sharedContentInvalid)) }
            assertEquals(emptyList(), tried)
        }

    // endregion

    // region gift cards and view-only accounts

    @Test
    fun giftCardLinkOnlyOpensTheGiftCardScanner() =
        runTest {
            useCase("Here is your gift: $GIFT_CARD_LINK")

            verify(exactly = 1) { giftCardLinkStore.requestInAppScan() }
            assertEquals(emptyList(), tried)
            assertEquals(emptyList(), router.commands)
            verify(exactly = 0) { showError(any()) }
        }

    @Test
    fun giftCardQrCodeInAnImageOnlyOpensTheGiftCardScanner() =
        runTest {
            coEvery { imageUriToQrCodeConverter(context, image) } returns ImageToQrCodeResult.SingleCode(GIFT_CARD_LINK)

            useCase(image)

            verify(exactly = 1) { giftCardLinkStore.requestInAppScan() }
            assertEquals(emptyList(), tried)
            assertEquals(emptyList(), router.commands)
        }

    @Test
    fun accountThatCannotSpendDoesNotGetSend() =
        runTest {
            coEvery { rejectIfSelectedAccountCannotSpend(any()) } returns true
            accepted[TRANSPARENT_ADDRESS] = Zip321ParseUriValidation.SingleAddress(TRANSPARENT_ADDRESS)
            addressTypes[TRANSPARENT_ADDRESS] = AddressType.Transparent

            useCase(TRANSPARENT_ADDRESS)

            assertEquals(emptyList(), router.commands)
            verify(exactly = 0) { showError(any()) }
        }

    @Test
    fun accountThatCannotSpendStillHearsThatContentHoldsNoPayment() =
        runTest {
            coEvery { rejectIfSelectedAccountCannotSpend(any()) } returns true

            useCase("Hello world")

            verify(exactly = 1) { showError(stringRes(R.string.scan_sharedContentInvalid)) }
            coVerify(exactly = 0) { rejectIfSelectedAccountCannotSpend(any()) }
        }

    // endregion

    // region images

    @Test
    fun qrCodeInAnImageIsHandledAsText() =
        runTest {
            coEvery { imageUriToQrCodeConverter(context, image) } returns
                ImageToQrCodeResult.SingleCode(TRANSPARENT_ADDRESS)

            useCase(image)

            assertEquals(listOf(TRANSPARENT_ADDRESS), tried)
        }

    @Test
    fun imageWithoutAQrCodeIsReportedAsInvalidImage() =
        runTest {
            coEvery { imageUriToQrCodeConverter(context, image) } returns ImageToQrCodeResult.NoCode

            useCase(image)

            verify { showError(stringRes(R.string.scan_invalidImage)) }
            assertEquals(emptyList(), tried)
        }

    @Test
    fun imageWithSeveralQrCodesIsReported() =
        runTest {
            coEvery { imageUriToQrCodeConverter(context, image) } returns ImageToQrCodeResult.MultipleCodes

            useCase(image)

            verify { showError(stringRes(R.string.scan_severalCodesFound)) }
            assertEquals(emptyList(), tried)
        }

    // endregion

    private fun assertInvalidContentWithoutValidation() {
        assertEquals(emptyList(), tried)
        coVerify(exactly = 0) { resolveRecipientAddress(any()) }
        assertEquals(emptyList(), router.commands)
        verify { showError(stringRes(R.string.scan_sharedContentInvalid)) }
    }

    /** A real [PaymentRequest], so that the amount conversion under test is the real one. */
    private fun zip321Valid(
        amount: String?,
        memo: String?,
        payments: Int = 1
    ): Zip321ParseUriValidation.Valid =
        Zip321ParseUriValidation.Valid(
            zip321Uri = ZIP321_URI,
            payment =
                PaymentRequest(
                    List(payments) {
                        Payment(
                            recipientAddress =
                                RecipientAddress(
                                    value = TRANSPARENT_ADDRESS,
                                    network = ParserContext.TESTNET,
                                    validating = { true }
                                ),
                            nonNegativeAmount = amount?.let { NonNegativeAmount(it) },
                            memo = memo?.let { MemoBytes(it) },
                            label = null,
                            message = null,
                            otherParams = null
                        )
                    }
                )
        )

    private companion object {
        /** A real testnet transparent address, as used by the QR Scan manual test. */
        const val TRANSPARENT_ADDRESS = "tmEjY6KfCryQhJ1hKSGiA7p8EeVggpvN78r"

        const val ZIP321_URI = "zcash:$TRANSPARENT_ADDRESS?amount=1"
        const val ZIP321_URI_WITH_MEMO = "zcash:$TRANSPARENT_ADDRESS?amount=1&memo=aGVsbG8"

        const val GIFT_CARD_LINK = "https://gift.zodl.com/#v=1&key=zgift1qqqqqqqqqqqqqqqqqqqqqqqqqqqq&height=3100000"
    }

    private class FakeNavigationRouter : NavigationRouter {
        val commands = mutableListOf<BaseNavigationCommand>()

        override fun forward(vararg routes: Any) {
            commands += NavigationCommand.Forward(routes.toList())
        }

        override fun replace(vararg routes: Any) {
            commands += NavigationCommand.Replace(routes.toList())
        }

        override fun replaceAll(vararg routes: Any) {
            commands += NavigationCommand.ReplaceAll(routes.toList())
        }

        override fun replaceFrom(route: KClass<*>, vararg routes: Any) {
            commands += NavigationCommand.ReplaceFrom(route, routes.toList())
        }

        override fun back() {
            commands += NavigationCommand.Back
        }

        override fun backTo(route: KClass<*>) {
            commands += NavigationCommand.BackTo(route)
        }

        override fun custom(block: (NavBackStackEntry?) -> NavigationCommand?) = Unit

        override fun backToRoot() {
            commands += NavigationCommand.BackToRoot
        }

        override fun observePipeline(): Flow<BaseNavigationCommand> = emptyFlow()
    }
}
