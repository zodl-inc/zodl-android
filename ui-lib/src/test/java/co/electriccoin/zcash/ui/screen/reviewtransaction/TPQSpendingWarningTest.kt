package co.electriccoin.zcash.ui.screen.reviewtransaction

import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.TransactionPool
import cash.z.ecc.android.sdk.model.WalletAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.RegularTransactionProposal
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.zodlAccount
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TPQSpendingWarningTest {
    private fun proposal(
        tpq: Long,
        orchard: Long = 0L,
        sapling: Long = 0L,
        ironwood: Long = 0L,
        transparent: Long = 0L,
    ) = mockk<Proposal> {
        every { amountDrawnFrom(TransactionPool.TRANSPARENT) } returns Zatoshi(transparent + tpq)
        every { amountDrawnFrom(TransactionPool.ORCHARD) } returns Zatoshi(orchard)
        every { amountDrawnFrom(TransactionPool.SAPLING) } returns Zatoshi(sapling)
        every { amountDrawnFrom(TransactionPool.IRONWOOD) } returns Zatoshi(ironwood)
    }

    @Test
    fun aProposalWithoutTPQInputsShowsNoWarning() {
        val use = proposal(tpq = 0L, orchard = 1_000L).tpqSpendUse()

        assertNull(use)
        assertNull(tpqSpendingWarningSheetState(TPQSpendFlow.SEND, use, onContinue = {}, onCancel = {}))
    }

    @Test
    fun aTransparentDrawIsATPQDrawBecauseAPaymentNeverTakesLegacyTransparentCoins() {
        assertEquals(TPQSpendUse(usesShieldedFunds = false), proposal(tpq = 0L, transparent = 5_000L).tpqSpendUse())
        assertEquals(
            TPQSpendUse(usesShieldedFunds = true),
            proposal(tpq = 0L, transparent = 5_000L, orchard = 1_000L).tpqSpendUse()
        )
    }

    @Test
    fun tpqFundsAloneAreNotPartOfAShieldedSpend() {
        assertEquals(TPQSpendUse(usesShieldedFunds = false), proposal(tpq = 5_000L).tpqSpendUse())
    }

    @Test
    fun shieldedAndTPQFundsTogetherAreThePartOfVariant() {
        assertEquals(TPQSpendUse(usesShieldedFunds = true), proposal(tpq = 5_000L, ironwood = 1_000L).tpqSpendUse())
        assertEquals(TPQSpendUse(usesShieldedFunds = true), proposal(tpq = 5_000L, orchard = 1_000L).tpqSpendUse())
        assertEquals(TPQSpendUse(usesShieldedFunds = true), proposal(tpq = 5_000L, sapling = 1_000L).tpqSpendUse())
    }

    @Test
    fun theCopyUsesTheNounOfTheFlow() {
        val only = TPQSpendUse(usesShieldedFunds = false)
        val titles =
            TPQSpendFlow.entries.associateWith {
                assertNotNull(tpqSpendingWarningSheetState(it, only, onContinue = {}, onCancel = {})).title
            }

        assertEquals(stringRes(R.string.pqSpend_warning_title_send), titles[TPQSpendFlow.SEND])
        assertEquals(stringRes(R.string.pqSpend_warning_title_payment), titles[TPQSpendFlow.PAYMENT])
        assertEquals(stringRes(R.string.pqSpend_warning_title_swap), titles[TPQSpendFlow.SWAP])
    }

    @Test
    fun partOfAppearsInTheBodyOnlyWhenShieldedFundsAreUsedToo() {
        fun message(
            flow: TPQSpendFlow,
            shielded: Boolean
        ) = assertNotNull(
            tpqSpendingWarningSheetState(flow, TPQSpendUse(shielded), onContinue = {}, onCancel = {})
        ).message

        assertEquals(stringRes(R.string.pqSpend_warning_message_send), message(TPQSpendFlow.SEND, false))
        assertEquals(stringRes(R.string.pqSpend_warning_message_send_part), message(TPQSpendFlow.SEND, true))
        assertEquals(stringRes(R.string.pqSpend_warning_message_payment), message(TPQSpendFlow.PAYMENT, false))
        assertEquals(stringRes(R.string.pqSpend_warning_message_payment_part), message(TPQSpendFlow.PAYMENT, true))
        assertEquals(stringRes(R.string.pqSpend_warning_message_swap), message(TPQSpendFlow.SWAP, false))
        assertEquals(stringRes(R.string.pqSpend_warning_message_swap_part), message(TPQSpendFlow.SWAP, true))
    }

    @Test
    fun buttonsKeepTheOrchardWarningStylesAndCallTheirOwnCallback() {
        var continued = 0
        var cancelled = 0
        val sheet =
            assertNotNull(
                tpqSpendingWarningSheetState(
                    TPQSpendFlow.SEND,
                    TPQSpendUse(false),
                    onContinue = { continued++ },
                    onCancel = { cancelled++ }
                )
            )

        assertEquals(stringRes(R.string.pqSpend_warning_continue), sheet.primaryAction.text)
        assertEquals(ButtonStyle.DESTRUCTIVE1, sheet.primaryAction.style)
        assertEquals(stringRes(R.string.pqSpend_warning_cancel), sheet.secondaryAction?.text)
        assertEquals(ButtonStyle.PRIMARY, sheet.secondaryAction?.style)

        sheet.primaryAction.onClick()
        assertEquals(1 to 0, continued to cancelled)
        sheet.secondaryAction?.onClick()
        sheet.back.onBack()
        assertEquals(1 to 2, continued to cancelled)
    }

    @Test
    fun the_real_detection_decides_the_proposal_warning() {
        assertNull(proposal(tpq = 0L).tpqSpendUse())
        assertEquals(TPQSpendUse(usesShieldedFunds = false), proposal(tpq = 5_000L).tpqSpendUse())
    }

    @Test
    fun aPayOrSwapProposalNeverWarnsOnTheReviewScreen() =
        runTest {
            val tpq = proposal(tpq = 5_000L)
            val destination = WalletAddress.Unified.new(RECIPIENT)
            val swaps =
                listOf(
                    ExactInputSwapTransactionProposal(destination, Zatoshi(1L), Memo(""), tpq, mockk(relaxed = true)),
                    ExactOutputSwapTransactionProposal(destination, Zatoshi(1L), Memo(""), tpq, mockk(relaxed = true)),
                )

            swaps.forEach { assertNull(it.sendTPQSpendUse()) }
        }

    @Test
    fun aPlainSendStillWarnsOnTheReviewScreen() =
        runTest {
            val send =
                RegularTransactionProposal(
                    destination = WalletAddress.Unified.new(RECIPIENT),
                    amount = Zatoshi(1L),
                    memo = Memo(""),
                    proposal = proposal(tpq = 5_000L),
                )

            assertEquals(TPQSpendUse(usesShieldedFunds = false), send.sendTPQSpendUse())
        }

    @Test
    fun theInputScreenWarningStaysOffWhileCoreCannotSpendTPQFunds() {
        val account = zodl(tpq = 200_000L, isTPQSpendingEnabled = false)

        assertNull(tpqSpendUseAtInput(account, Zatoshi(10_000_000L)))
    }

    @Test
    fun onceCoreSpendsTPQFundsTheInputScreenComparesTheAmountWithTheShieldedFunds() {
        val account = zodl(tpq = 200_000L, isTPQSpendingEnabled = true)

        assertNull(tpqSpendUseAtInput(account, Zatoshi(SHIELDED)))
        assertEquals(TPQSpendUse(true), tpqSpendUseAtInput(account, Zatoshi(SHIELDED + 1L)))
        assertNull(tpqSpendUseAtInput(account, amount = null))
    }

    @Test
    fun withoutShieldedFundsTheTPQFundsAlonePay() {
        val account = zodl(tpq = 200_000L, shielded = 0L, isTPQSpendingEnabled = true)

        assertEquals(TPQSpendUse(false), tpqSpendUseAtInput(account, Zatoshi(100_000L)))
    }

    @Test
    fun withoutTPQFundsOrForAnotherAccountTypeTheInputScreenDoesNotWarn() {
        assertNull(
            tpqSpendUseAtInput(zodl(tpq = 0L, isTPQSpendingEnabled = true), Zatoshi(SHIELDED * 2))
        )
        assertNull(tpqSpendUseAtInput(mockk<WalletAccount>(), Zatoshi(SHIELDED * 2)))
    }

    private fun zodl(
        tpq: Long,
        shielded: Long = SHIELDED,
        isTPQSpendingEnabled: Boolean = false
    ) = zodlAccount(
        shielded,
        tpq = TPQBalance(spendable = Zatoshi(tpq), pending = Zatoshi(0L)),
        isTPQSpendingEnabled = isTPQSpendingEnabled
    )
}

private const val RECIPIENT = "recipient"

private const val SHIELDED = 500_000L
