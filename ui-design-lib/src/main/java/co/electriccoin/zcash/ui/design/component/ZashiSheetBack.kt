package co.electriccoin.zcash.ui.design.component

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun rememberSheetPredictiveBackState(key: Any?): SheetPredictiveBackState =
    remember(key) { SheetPredictiveBackState() }

/**
 * Installs the system back handling of a shown sheet. It must be called from inside the sheet's content, so that
 * it registers with the sheet's own dialog window.
 *
 * [BackNavigation.BackHandler] calls its back on every back press. [BackNavigation.PredictiveBack] lets the sheet
 * follow the back gesture through [predictiveBack] while the sheet rests fully open, and calls its back once the
 * sheet has left; a back while the sheet is still moving calls its back at once. [onScrimChange] receives the dim
 * fraction whenever the gesture changes it, and [onDismissedByBack] runs right before the back of a completed
 * gesture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SheetBackHandler(
    back: BackNavigation,
    sheetState: SheetState,
    predictiveBack: SheetPredictiveBackState,
    onScrimChange: (Float) -> Unit,
    onDismissedByBack: () -> Unit = {},
) {
    when (back) {
        is BackNavigation.BackHandler -> {
            BackHandler { back.onBack() }
        }

        is BackNavigation.PredictiveBack -> {
            val currentBack by rememberUpdatedState(back)
            val currentOnScrimChange by rememberUpdatedState(onScrimChange)
            val currentOnDismissedByBack by rememberUpdatedState(onDismissedByBack)
            val scope = rememberCoroutineScope()
            val isSettled = isSheetSettledOpen(sheetState.currentValue, sheetState.targetValue)
            BackHandler(enabled = !isSettled && !predictiveBack.isActive) { back.onBack() }
            PredictiveBackHandler(enabled = isSettled && !predictiveBack.isDismissed) { events ->
                predictiveBack.onGestureStart()
                try {
                    events.collect { event ->
                        predictiveBack.onGestureProgress(event.progress)
                        currentOnScrimChange(predictiveBack.scrimFraction)
                    }
                    predictiveBack.onGestureRelease { currentOnScrimChange(it) }
                    currentOnDismissedByBack()
                    currentBack.onBack()
                } catch (e: CancellationException) {
                    predictiveBack.onGestureCancel(scope) { currentOnScrimChange(it) }
                    throw e
                }
            }
        }
    }
}

/**
 * Brings back a sheet that left through a completed back gesture but is still shown for the same [sheetKey]
 * [SHEET_BACK_GRACE_MILLIS] later, because its back kept it open. The sheet slides back in and its back handling
 * works again, so it never stays as an invisible window that swallows touches and back. A null [sheetKey] means
 * the sheet is being hidden and is left alone. [onRestored] runs once the sheet is back in place.
 */
@Composable
internal fun SheetBackRecoveryEffect(
    predictiveBack: SheetPredictiveBackState,
    sheetKey: Any?,
    onScrimChange: (Float) -> Unit,
    onRestored: () -> Unit = {},
) {
    val currentOnScrimChange by rememberUpdatedState(onScrimChange)
    val currentOnRestored by rememberUpdatedState(onRestored)
    LaunchedEffect(predictiveBack.isDismissed, sheetKey) {
        if (isSheetStuckAfterBack(isDismissed = predictiveBack.isDismissed, isShown = sheetKey != null)) {
            delay(SHEET_BACK_GRACE_MILLIS)
            predictiveBack.restore { currentOnScrimChange(it) }
            currentOnRestored()
        }
    }
}

/**
 * The predictive back of one shown sheet. While the back gesture runs, the sheet follows the finger down and the
 * dim behind it fades by the same share; on release the sheet finishes sliding out before the sheet's back is
 * invoked, on cancel it slides back up. Once the sheet has left this way it stays off screen, so a later hide of
 * the sheet state or a window exit animation shows nothing.
 */
@Stable
internal class SheetPredictiveBackState {
    private val progressAnimatable = Animatable(0f)

    /**
     * True from the start of a back gesture until the gesture is cancelled, and for good once the sheet left
     * through it.
     */
    var isActive by mutableStateOf(false)
        private set

    /**
     * True once the sheet left through a completed back gesture and its back was invoked.
     */
    var isDismissed by mutableStateOf(false)
        private set

    /**
     * How much of the sheet is on screen, as last reported by [SheetOpenFractionTracker]. It is frozen while a
     * back gesture runs, because the gesture moves the sheet itself and accounts for that in [scrimFraction].
     */
    var openFraction by mutableFloatStateOf(0f)
        private set

    /**
     * The fraction the sheet's dim should follow.
     */
    val scrimFraction: Float
        get() = sheetPredictiveBackScrimFraction(openFraction, progressAnimatable.value)

    /**
     * Moves the sheet down with the back gesture; it is applied to the whole sheet surface, drag handle included.
     */
    val modifier: Modifier =
        Modifier.graphicsLayer {
            translationY = sheetPredictiveBackTranslation(progressAnimatable.value, size.height)
        }

    fun onOpenFraction(fraction: Float) {
        if (!isActive) {
            openFraction = fraction
        }
    }

    /**
     * Puts a sheet that left through a back gesture back in place, for a sheet shown again with new state.
     */
    suspend fun reset() {
        progressAnimatable.snapTo(0f)
        isDismissed = false
        isActive = false
    }

    /**
     * Starts following a back gesture.
     */
    fun onGestureStart() {
        isActive = true
    }

    /**
     * Moves the sheet to the back gesture's [progress].
     */
    suspend fun onGestureProgress(progress: Float) {
        progressAnimatable.snapTo(progress)
    }

    /**
     * Finishes sliding the sheet out after the back gesture was released; the sheet is then dismissed.
     */
    suspend fun onGestureRelease(onScrimChange: (Float) -> Unit) {
        progressAnimatable.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = RELEASE_DURATION_MILLIS)
        ) {
            onScrimChange(scrimFraction)
        }
        isDismissed = true
    }

    /**
     * Slides the sheet back up in [scope] after the back gesture was cancelled.
     */
    fun onGestureCancel(
        scope: CoroutineScope,
        onScrimChange: (Float) -> Unit
    ) {
        scope.launch { slideBackIn(onScrimChange) }
    }

    /**
     * Slides a sheet that left through a completed back gesture back in, for a sheet whose back kept it open.
     */
    suspend fun restore(onScrimChange: (Float) -> Unit) {
        if (isDismissed) {
            slideBackIn(onScrimChange)
            isDismissed = false
        }
    }

    private suspend fun slideBackIn(onScrimChange: (Float) -> Unit) {
        progressAnimatable.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = CANCEL_DURATION_MILLIS)
        ) {
            onScrimChange(scrimFraction)
        }
        isActive = false
    }
}

/**
 * Whether a sheet rests open, neither opening, closing nor being dragged towards another anchor.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun isSheetSettledOpen(
    currentValue: SheetValue,
    targetValue: SheetValue
): Boolean = currentValue != SheetValue.Hidden && currentValue == targetValue

/**
 * How far down a sheet of [sheetHeight] is moved at back gesture [progress]: not at all at 0, fully off screen
 * at 1.
 */
internal fun sheetPredictiveBackTranslation(
    progress: Float,
    sheetHeight: Float
): Float = progress.coerceIn(0f, 1f) * sheetHeight

/**
 * The dim fraction of a sheet that is [openFraction] open at back gesture [progress]: the dim fades with the
 * gesture and is gone once the sheet has left.
 */
internal fun sheetPredictiveBackScrimFraction(
    openFraction: Float,
    progress: Float
): Float = openFraction * (1f - progress.coerceIn(0f, 1f))

/**
 * Whether a sheet that [isDismissed] through a completed back gesture is stuck: it is still [isShown], so its back
 * did not dismiss it.
 */
internal fun isSheetStuckAfterBack(
    isDismissed: Boolean,
    isShown: Boolean
): Boolean = isDismissed && isShown

internal const val SHEET_BACK_GRACE_MILLIS = 500L
private const val RELEASE_DURATION_MILLIS = 180
private const val CANCEL_DURATION_MILLIS = 200
