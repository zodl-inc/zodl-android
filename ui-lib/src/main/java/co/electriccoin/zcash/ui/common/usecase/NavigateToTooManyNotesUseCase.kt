package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteArgs
import co.electriccoin.zcash.ui.screen.toomanynotes.TooManyNotesArgs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription

/** How the user left the too-many-notes destination. */
enum class TooManyNotesOutcome {
    /** OK: the caller clears its amount and focuses the amount field. */
    OK,

    /** Back, scrim or drag: the caller leaves its form as it is. */
    DISMISSED
}

/**
 * Shows the too-many-notes sheet as a destination and returns how the user left it to the caller, which owns the
 * form underneath (keyed pipeline, like [NavigateToSlippageUseCase]). Only the caller that opened the destination
 * receives the outcome, so a form deeper in the back stack is never touched.
 */
class NavigateToTooManyNotesUseCase(
    private val navigationRouter: NavigationRouter
) {
    private val pipeline = MutableSharedFlow<TooManyNotesPipelineResult>(extraBufferCapacity = 1)

    private val swapFormRequestFlow = MutableSharedFlow<TooManyNotesArgs>(extraBufferCapacity = 1)

    /**
     * The requests of [requestOnSwapForm], collected by the swap form, which then shows the destination itself through
     * [replacingQuote] and handles its outcome. A request made while no swap form collects is dropped. Every request
     * carries its own args, so a second collector sends an identical command, which the router drops.
     */
    val swapFormRequests: Flow<TooManyNotesArgs> = swapFormRequestFlow.asSharedFlow()

    /**
     * Asks the swap form to show the destination, for a caller that is closing and so cannot wait for the outcome
     * (the quote screen after a provider switch whose deposit has too many notes).
     */
    fun requestOnSwapForm() {
        swapFormRequestFlow.tryEmit(TooManyNotesArgs())
    }

    suspend operator fun invoke(): TooManyNotesOutcome = show(TooManyNotesArgs()) { forward(it) }

    /**
     * Shows the destination in place of the open quote screen, in one navigation command, so the quote screen
     * closing and the destination opening can never be split by a dropped command.
     */
    suspend fun replacingQuote(args: TooManyNotesArgs = TooManyNotesArgs()): TooManyNotesOutcome =
        show(args) { replaceFrom(SwapQuoteArgs::class, it) }

    fun onOk(args: TooManyNotesArgs) = answer(TooManyNotesOutcome.OK, args)

    fun onDismissed(args: TooManyNotesArgs) = answer(TooManyNotesOutcome.DISMISSED, args)

    /** The destination went away without an answer (process-level back, scope cleared): the caller must not hang. */
    fun onAbandoned(args: TooManyNotesArgs) {
        pipeline.tryEmit(TooManyNotesPipelineResult(TooManyNotesOutcome.DISMISSED, args))
    }

    /** Subscribes before navigating, so an outcome emitted as soon as the screen appears can never be dropped. */
    private suspend fun show(
        args: TooManyNotesArgs,
        navigate: NavigationRouter.(TooManyNotesArgs) -> Unit
    ): TooManyNotesOutcome =
        pipeline
            .onSubscription { navigationRouter.navigate(args) }
            .first { it.args.requestId == args.requestId }
            .outcome

    private fun answer(outcome: TooManyNotesOutcome, args: TooManyNotesArgs) {
        pipeline.tryEmit(TooManyNotesPipelineResult(outcome, args))
        navigationRouter.back()
    }
}

private data class TooManyNotesPipelineResult(
    val outcome: TooManyNotesOutcome,
    val args: TooManyNotesArgs
)
