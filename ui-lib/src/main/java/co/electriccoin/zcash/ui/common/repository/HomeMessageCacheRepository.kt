package co.electriccoin.zcash.ui.common.repository

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.common.datasource.MessageAvailabilityDataSource
import co.electriccoin.zcash.ui.common.model.SynchronizerError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

interface HomeMessageCacheRepository {
    /**
     * Last message that was shown. Null if no message has been shown yet.
     */
    var lastShownMessage: HomeMessageData?

    /**
     * Last message that was shown. Null if no message has been shown yet or if last message was null.
     */
    var lastMessage: HomeMessageData?

    fun init()

    fun reset()
}

class HomeMessageCacheRepositoryImpl(
    private val messageAvailabilityDataSource: MessageAvailabilityDataSource
) : HomeMessageCacheRepository {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    override var lastShownMessage: HomeMessageData? = null
    override var lastMessage: HomeMessageData? = null

    override fun init() {
        messageAvailabilityDataSource
            .canShowMessage
            .onEach { canShowMessage ->
                if (canShowMessage) {
                    lastShownMessage = null
                    lastMessage = null
                }
            }.launchIn(scope)
    }

    override fun reset() {
        lastShownMessage = null
        lastMessage = null
    }
}

@Suppress("MagicNumber")
sealed interface HomeMessageData {
    val priority: Int

    data class Error(
        val synchronizerError: SynchronizerError
    ) : RuntimeMessage()

    /** The wallet can't sync: [problem] says whether the phone is offline or the server doesn't answer. */
    data class Disconnected(
        val problem: ConnectionProblem
    ) : WalletStatusMessage()

    /** No server reached yet since the start; [isOverTor] picks the Tor wording once [isStillConnecting]. */
    data class Connecting(
        val isStillConnecting: Boolean,
        val isOverTor: Boolean,
    ) : WalletStatusMessage()

    /** A server was reached before and is not now, or the network has just returned. */
    data object Reconnecting : WalletStatusMessage()

    data class Restoring(
        val isSpendable: Boolean,
        val progress: Float
    ) : WalletStatusMessage()

    data class Resyncing(
        val progress: Float
    ) : WalletStatusMessage()

    data class Syncing(
        val progress: Float
    ) : WalletStatusMessage()

    data object Updating : RuntimeMessage()

    /**
     * [isShieldEnabled] is `false` while the wallet syncs: the SDK refuses to shield while the wallet is behind the
     * chain tip, so the banner stays but its Shield button waits for the sync.
     */
    data class ShieldFunds(
        val zatoshi: Zatoshi,
        val isShieldEnabled: Boolean = true,
    ) : RuntimeMessage()

    /**
     * Offers the private connection to users on Public or Manual. It has no close button and stays until the user
     * opts out or turns Private on, so it ranks below every opt-in message the user can dismiss: those get their
     * turn first, instead of being hidden behind this one for good.
     */
    data object OhttpOptIn : Prioritized {
        override val priority: Int = 1
    }

    data object CrashReport : Prioritized {
        override val priority: Int = 2
    }

    data object EnableCurrencyConversion : Prioritized {
        override val priority: Int = 3
    }

    data object EnableTor : Prioritized {
        override val priority: Int = 4
    }

    data object Backup : Prioritized {
        override val priority: Int = 6
    }

    /**
     * Nudge to participate in the active Coinholder Polling (CHP) round (MOB-1805). Ranked below
     * [Backup] but above the other opt-in flows ([EnableTor], [EnableCurrencyConversion],
     * [CrashReport]) — see [co.electriccoin.zcash.ui.common.usecase.GetHomeMessageUseCase]'s
     * `createMessage`. No dismiss affordance in the design, so unlike the other opt-in messages
     * this one has no persisted "seen"/dismissed flag — its producer
     * (`VotingHomeMessageSource.observeIsCoinholderPollingMessageVisible`) is purely data-driven:
     * it disappears on its own once the account has voted, the round ends, or voting is disabled.
     */
    data object CoinholderPolling : Prioritized {
        override val priority: Int = 5
    }

    /**
     * "New post-quantum addresses" prompt for the one-time PQ transparent migration. Optional, so like
     * [CoinholderPolling] it has no persisted flag of its own: its producer
     * (`TPQMigrationEntry.observeIsHomePromptVisible`) is data-driven, and it is dismissed for good by Not Now or a
     * completed move. It ranks last in `createHomeMessage`, as on iOS, below every other message. It still bypasses the
     * priority hysteresis like [Backup] does, so a sync message shown before it does not hide it.
     */
    data object TPQMigration : Prioritized {
        override val priority: Int = 0
    }
}

/**
 * Message which always is shown.
 */
sealed class RuntimeMessage : HomeMessageData {
    override val priority: Int = Int.MAX_VALUE
}

/**
 * The wallet's connection or sync status. It says nothing the user could have missed or dismissed, so it does not count
 * as a shown message: the [Prioritized] opt-ins behind it are neither used up nor suppressed by it.
 */
sealed class WalletStatusMessage : RuntimeMessage()

/**
 * Home-banner payload produced by the feature-migration module. A [RuntimeMessage] subclass so it
 * keeps the always-shown priority the banner had when it lived in ui-lib; abstract (and declared
 * here, in [RuntimeMessage]'s own package, per the sealed-subclassing rule) because the concrete
 * data class lives in the feature module — see MigrationContracts.kt.
 */
abstract class MigrationHomeMessage : RuntimeMessage()

/**
 * Message which always is displayed only if previous message was lower priority.
 */
sealed interface Prioritized : HomeMessageData
