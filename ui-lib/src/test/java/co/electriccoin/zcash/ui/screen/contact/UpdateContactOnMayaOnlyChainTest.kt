package co.electriccoin.zcash.ui.screen.contact

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.gift.FakeGiftResources
import co.electriccoin.zcash.ui.common.model.AddressBookContact
import co.electriccoin.zcash.ui.common.model.SwapAssetTestFixture
import co.electriccoin.zcash.ui.common.provider.BlockchainProvider
import co.electriccoin.zcash.ui.common.repository.AddressBookRepository
import co.electriccoin.zcash.ui.common.repository.EnhancedABContact
import co.electriccoin.zcash.ui.common.usecase.ContactAddressValidationResult
import co.electriccoin.zcash.ui.common.usecase.DeleteABContactUseCase
import co.electriccoin.zcash.ui.common.usecase.GetABContactByIdUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToSelectSwapBlockchainUseCase
import co.electriccoin.zcash.ui.common.usecase.UpdateABContactUseCase
import co.electriccoin.zcash.ui.common.usecase.ValidateContactNameResult
import co.electriccoin.zcash.ui.common.usecase.ValidateGenericABContactNameUseCase
import co.electriccoin.zcash.ui.common.usecase.ValidateSwapABContactAddressUseCase
import co.electriccoin.zcash.ui.common.usecase.ValidateZashiABContactAddressUseCase
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Instant

/**
 * A contact saved on a chain the address-book picker does not offer, one only Maya serves such as Dash, keeps that
 * chain when it is edited: the screen shows it, and saving another name writes the contact back on its own chain
 * rather than dropping it or moving it to Zcash.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UpdateContactOnMayaOnlyChainTest {
    private val zcash = SwapAssetTestFixture.blockchain("zec")
    private val dash = SwapAssetTestFixture.blockchain("dash")

    private val contact =
        EnhancedABContact(
            contact =
                AddressBookContact(
                    name = "Dash friend",
                    address = DASH_ADDRESS,
                    lastUpdated = Instant.fromEpochMilliseconds(0),
                    chain = "dash"
                ),
            blockchain = dash
        )

    private val addressBookRepository = mockk<AddressBookRepository>(relaxed = true)
    private val navigationRouter = mockk<NavigationRouter>(relaxed = true)

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun aContactOnAMayaOnlyChainKeepsItsChainWhenEdited() =
        runTest {
            val vm = updateContactVM()
            backgroundScope.launch { vm.state.collect {} }
            runCurrent()

            fun state() = requireNotNull(vm.state.value)

            val chain = assertNotNull(state().chain)
            assertEquals(dash.chainName, chain.text)
            assertTrue(chain.isEnabled, "the chain stays editable")

            state().contactName.onValueChange("Dash pal")
            runCurrent()
            state().positiveButton.onClick()
            runCurrent()

            verify(exactly = 1) {
                addressBookRepository.updateContact(
                    contact = contact,
                    name = "Dash pal",
                    address = DASH_ADDRESS,
                    chain = "dash"
                )
            }
        }

    private fun updateContactVM() =
        UpdateGenericABContactVM(
            blockchainProvider = mockk<BlockchainProvider> { every { getZcashBlockchain() } returns zcash },
            args = UpdateGenericABContactArgs(address = DASH_ADDRESS, chain = "dash"),
            validateGenericABContactName =
                mockk<ValidateGenericABContactNameUseCase> {
                    coEvery { this@mockk(any(), any()) } returns ValidateContactNameResult.Valid
                },
            updateContact = UpdateABContactUseCase(addressBookRepository, navigationRouter),
            deleteContact = mockk<DeleteABContactUseCase>(relaxed = true),
            getContactByAddress =
                mockk<GetABContactByIdUseCase> { coEvery { this@mockk(DASH_ADDRESS, "dash") } returns contact },
            navigationRouter = navigationRouter,
            navigateToSelectSwapBlockchain = mockk<NavigateToSelectSwapBlockchainUseCase>(relaxed = true),
            validateZashiABContactAddress =
                mockk<ValidateZashiABContactAddressUseCase> {
                    coEvery { this@mockk(any(), any()) } returns ContactAddressValidationResult.Invalid
                },
            validateSwapABContactAddress =
                mockk<ValidateSwapABContactAddressUseCase> {
                    coEvery { this@mockk(any(), any(), any()) } returns ContactAddressValidationResult.Valid
                },
            giftResources = FakeGiftResources,
        )
}

private const val DASH_ADDRESS = "XdashAddress"
