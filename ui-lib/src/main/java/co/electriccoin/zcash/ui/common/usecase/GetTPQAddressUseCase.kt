package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.sdk.model.AccountUuid
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlin.time.Duration.Companion.seconds

/**
 * The PQ transparent address of the selected account for Receive, the address QR and Request, asked per account rather
 * than on every balance update. Every answer names the account it was asked for, so a screen never shows one account's
 * address for another. A failure to issue the address counts as no address; cancellation is passed on.
 */
class GetTPQAddressUseCase(
    private val observeSelectedWalletAccount: ObserveSelectedWalletAccountUseCase,
    private val isTPQAvailable: GetIsTPQAvailableUseCase,
    private val tpqMigrationEntry: TPQMigrationEntry,
) {
    /**
     * Asked only while PQ is available ([GetIsTPQAvailableUseCase]) and only for a Zodl account, the one kind that
     * can hold PQ funds; any other case answers null at once. Right after the app starts the wallet may not be able to
     * issue the address yet (the first answer is null or a failure), and a screen must not wait for the user to reopen
     * it. So the address is asked again with a growing delay until it arrives, at most [TPQ_ADDRESS_MAX_ATTEMPTS]
     * times.
     * When the first answer is null, that null is emitted before the first retry, so Receive shows its other rows
     * while the address is still asked for.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<AccountTPQAddress> =
        combine(isTPQAvailable.observe(), selectedAccounts(), ::Pair)
            .flatMapLatest { (isAvailable, account) ->
                if (isAvailable && account is ZodlAccount) {
                    withRetries(account)
                } else {
                    flowOf(AccountTPQAddress(account.sdkAccount.accountUuid, null))
                }
            }

    private fun selectedAccounts(): Flow<WalletAccount> =
        observeSelectedWalletAccount.require().distinctUntilChangedBy { it.sdkAccount.accountUuid }

    private fun withRetries(account: WalletAccount): Flow<AccountTPQAddress> =
        flow {
            val accountUuid = account.sdkAccount.accountUuid
            var retryDelaySeconds = TPQ_ADDRESS_FIRST_RETRY_DELAY_SECONDS
            for (attempt in 1..TPQ_ADDRESS_MAX_ATTEMPTS) {
                val address = request(account)
                if (address != null) {
                    emit(AccountTPQAddress(accountUuid, address))
                    return@flow
                }
                if (attempt == 1) emit(AccountTPQAddress(accountUuid, null))
                if (attempt < TPQ_ADDRESS_MAX_ATTEMPTS) {
                    delay(retryDelaySeconds.seconds)
                    retryDelaySeconds = (retryDelaySeconds * 2).coerceAtMost(TPQ_ADDRESS_MAX_RETRY_DELAY_SECONDS)
                }
            }
        }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun request(account: WalletAccount): String? =
        try {
            tpqMigrationEntry.getTPQAddress(account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Twig.debug { "PQ address not available yet: ${e::class.simpleName}" }
            null
        }
}

/** The PQ address of the account [accountUuid], or null while it has none. */
data class AccountTPQAddress(
    val accountUuid: AccountUuid,
    val address: String?,
) {
    /** [address] when it belongs to [account], else null. */
    fun addressOf(account: WalletAccount): String? = address.takeIf { accountUuid == account.sdkAccount.accountUuid }
}

private const val TPQ_ADDRESS_MAX_ATTEMPTS = 8
private const val TPQ_ADDRESS_FIRST_RETRY_DELAY_SECONDS = 1L
private const val TPQ_ADDRESS_MAX_RETRY_DELAY_SECONDS = 15L
