package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.Memo
import cash.z.ecc.android.sdk.model.Pczt
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionSizeBound
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZecSend
import co.electriccoin.zcash.ui.common.datasource.ExactInputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ExactOutputSwapTransactionProposal
import co.electriccoin.zcash.ui.common.datasource.ProposalDataSource
import co.electriccoin.zcash.ui.common.model.SubmitResult
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapQuote
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.provider.KeystoneSDKProvider
import co.electriccoin.zcash.ui.common.provider.SignerCapabilities
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.time.Instant

/** A swap deposit is submitted with the deadline of its quote, whichever the provider; nothing else has one. */
class SwapSubmitDeadlineTest {
    private val account = mockk<ZodlAccount>(relaxed = true)
    private val sdkProposal = mockk<Proposal>()
    private val proposalDataSource =
        mockk<ProposalDataSource> {
            coEvery { submitTransaction(any<Proposal>(), any(), any(), any(), any(), any()) } returns SUCCESS
            coEvery { submitTransaction(any<Pczt>(), any<Pczt>(), any(), any()) } returns SUCCESS
            coEvery { createPcztFromProposal(any(), any(), any()) } returns mockk<Pczt>(relaxed = true)
            coEvery { addProofsToPczt(any()) } returns mockk<Pczt>(relaxed = true)
        }

    @Test
    fun aSoftwareWalletPassesTheDeadlineOfTheQuote() =
        runBlocking<Unit> {
            SwapProvider.entries.forEach { provider ->
                val deadline = DEADLINES.getValue(provider)
                val quote = givenQuote(provider)

                zashi().apply { createExactInputSwapProposal(mockk<ZecSend>(), quote) }.submit()
                zashi().apply { createExactOutputSwapProposal(mockk<ZecSend>(), quote) }.submit()
                zashi().apply { createExactInputMemoNoteSwapProposal("zcash:", quote) }.submit()

                coVerify(exactly = 3) {
                    proposalDataSource.submitTransaction(sdkProposal, any(), any(), any(), any(), deadline)
                }
            }
        }

    @Test
    fun aKeystoneWalletPassesTheDeadlineOfTheQuote() =
        runBlocking<Unit> {
            SwapProvider.entries.forEach { provider ->
                val deadline = DEADLINES.getValue(provider)
                val quote = givenQuote(provider)

                keystone().apply { createExactInputSwapProposal(mockk<ZecSend>(), quote) }.signAndSubmit()

                coVerify(exactly = 1) {
                    proposalDataSource.submitTransaction(any<Pczt>(), any<Pczt>(), any(), deadline)
                }
            }
        }

    @Test
    fun aTransactionThatIsNotASwapHasNoDeadline() =
        runBlocking<Unit> {
            zashi().apply { setMigrationSweepProposal(sdkProposal, Zatoshi(1)) }.submit()
            keystone().apply { setMigrationSweepProposal(sdkProposal, Zatoshi(1)) }.signAndSubmit()

            coVerify(exactly = 1) {
                proposalDataSource.submitTransaction(sdkProposal, any(), any(), any(), any(), null)
            }
            coVerify(exactly = 1) { proposalDataSource.submitTransaction(any<Pczt>(), any<Pczt>(), any(), null) }
        }

    private fun givenQuote(provider: SwapProvider): SwapQuote {
        val swapQuote =
            mockk<SwapQuote> {
                every { deadline } returns DEADLINES.getValue(provider)
                every { this@mockk.provider } returns provider
            }
        val exactInput = ExactInputSwapTransactionProposal(mockk(), Zatoshi(1), Memo(""), sdkProposal, swapQuote)
        val exactOutput = ExactOutputSwapTransactionProposal(mockk(), Zatoshi(1), Memo(""), sdkProposal, swapQuote)
        coEvery { proposalDataSource.createExactInputProposal(any(), any(), swapQuote) } returns exactInput
        coEvery { proposalDataSource.createExactInputMemoNoteProposal(any(), any(), swapQuote) } returns exactInput
        coEvery { proposalDataSource.createExactOutputProposal(any(), any(), swapQuote) } returns exactOutput
        return swapQuote
    }

    private fun zashi() =
        ZashiProposalRepositoryImpl(
            accountDataSource = mockk { coEvery { getSelectedAccount() } returns account },
            proposalDataSource = proposalDataSource,
            zashiSpendingKeyDataSource =
                mockk {
                    coEvery { useZashiSeed<SubmitResult>(any()) } coAnswers {
                        firstArg<suspend (FirstClassByteArray) -> SubmitResult>()
                            .invoke(FirstClassByteArray(byteArrayOf(1)))
                    }
                },
            signerCapabilitiesProvider = mockk(relaxed = true),
            tpqMigrationEntry = mockk(relaxed = true),
        )

    private val keystoneSDKProvider =
        mockk<KeystoneSDKProvider> {
            every { parsePczt(any()) } returns
                byteArrayOf(0x01) + "keystone:fw_version".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0x03, 13, 0, 1, 0x09)
        }

    private fun keystone() =
        KeystoneProposalRepositoryImpl(
            accountDataSource = mockk { coEvery { getSelectedAccount() } returns account },
            proposalDataSource = proposalDataSource,
            keystoneSDKProvider = keystoneSDKProvider,
            signerCapabilitiesProvider =
                mockk(relaxed = true) {
                    coEvery { forAccount(any()) } returns
                        SignerCapabilities(TransactionSizeBound(maxShieldedActions = 42))
                },
        )

    private suspend fun KeystoneProposalRepository.signAndSubmit() {
        createPCZTFromProposal()
        parsePCZT(mockk(relaxed = true))
        submit()
    }

    private companion object {
        val SUCCESS = SubmitResult.Success(listOf("tx"))

        /** A deadline of its own for each provider, NEAR's and SwapKit's alike. */
        val DEADLINES =
            SwapProvider.entries.associateWith {
                Instant.fromEpochSeconds(1_800_000_000L + it.ordinal)
            }
    }
}
