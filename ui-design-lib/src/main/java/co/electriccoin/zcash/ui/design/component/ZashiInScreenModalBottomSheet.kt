package co.electriccoin.zcash.ui.design.component

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SheetValue.Expanded
import androidx.compose.material3.SheetValue.Hidden
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.animation.NavigationTheme
import co.electriccoin.zcash.ui.design.animation.currentNavigationTheme
import co.electriccoin.zcash.ui.design.theme.colors.Gray
import co.electriccoin.zcash.ui.design.theme.colors.ZashiColors
import co.electriccoin.zcash.ui.design.util.BackNavigation
import kotlinx.coroutines.isActive

/**
 * A bottom sheet that is part of the current screen's state: a non-null [state] shows it, null hides it with
 * the hide animation. Its [ModalBottomSheetState.back] handles system back, a tap outside and drag-to-dismiss.
 * After a completed predictive back the sheet stays off screen until it leaves the composition, so the hide that
 * follows the state turning null only resets the sheet state for the next show. A new non-null state arriving
 * instead brings the sheet back up, and so does the same state still being shown a moment later. A new non-null
 * state arriving while the sheet is still hiding shows its content at once and opens the sheet fully again.
 *
 * [isProminent] sets the sheet further apart from the screen on the light theme, with a warm charcoal dim behind a
 * white sheet. The dark themes look the same either way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T : ModalBottomSheetState> ZashiInScreenModalBottomSheet(
    state: T?,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberInScreenModalBottomSheetState(),
    shape: Shape = ZashiModalBottomSheetDefaults.SheetShape,
    dragHandle: @Composable (() -> Unit)? = { ZashiModalBottomSheetDragHandle() },
    isProminent: Boolean = false,
    content: @Composable ColumnScope.(T) -> Unit = {},
) {
    var normalizedState: T? by remember { mutableStateOf(state) }
    var isHideUnfinished by remember { mutableStateOf(false) }
    val isProminentOnLight = isProminent && currentNavigationTheme() == NavigationTheme.LIGHT
    // The window can only dim in black, so a tinted dim is the sheet's own scrim, with the window dim turned off.
    val scrimColor = if (isProminentOnLight) Gray.`950`.copy(alpha = PROMINENT_SCRIM_ALPHA) else Color.Transparent
    val scrimMaxAmount = if (isProminentOnLight) 0f else currentSheetScrimMaxAmount()
    val containerColor =
        if (isProminentOnLight) ZashiColors.Surfaces.bgPrimary else ZashiModalBottomSheetDefaults.ContainerColor
    val predictiveBack = rememberSheetPredictiveBackState(normalizedState != null)

    normalizedState?.let {
        ZashiModalBottomSheet(
            onDismissRequest = { if (!predictiveBack.isActive) it.back.onBack() },
            modifier = predictiveBack.modifier.then(modifier),
            sheetState = sheetState,
            scrimColor = scrimColor,
            shape = shape,
            properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
            dragHandle = dragHandle,
            containerColor = containerColor
        ) {
            val sheetWindow = currentDialogWindow()
            val setScrim: (Float) -> Unit = { sheetWindow?.setSheetScrim(fraction = it, maxAmount = scrimMaxAmount) }
            SideEffect { setScrim(predictiveBack.scrimFraction) }
            SheetOpenFractionTracker { fraction ->
                predictiveBack.onOpenFraction(fraction)
                setScrim(predictiveBack.scrimFraction)
            }
            SheetBackHandler(
                back = it.back,
                sheetState = sheetState,
                predictiveBack = predictiveBack,
                onScrimChange = setScrim
            )
            content(it)
            Spacer(24.dp)
            Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.systemBars))
            LaunchedEffect(Unit) {
                sheetState.show()
            }
        }
    }

    SheetBackRecoveryEffect(
        predictiveBack = predictiveBack,
        sheetKey = state,
        onScrimChange = {}
    )

    LaunchedEffect(state) {
        if (state == null) {
            isHideUnfinished = true
            sheetState.hide()
        } else if (predictiveBack.isDismissed) {
            sheetState.hide()
            predictiveBack.reset()
            sheetState.show()
        } else if (isHideUnfinished) {
            normalizedState = state
            try {
                sheetState.show()
            } finally {
                if (isActive) isHideUnfinished = false
            }
        }

        normalizedState = state
        isHideUnfinished = false
    }
}

@Composable
@ExperimentalMaterial3Api
fun rememberInScreenModalBottomSheetState(
    initialValue: SheetValue = if (LocalInspectionMode.current) Expanded else Hidden,
    skipHiddenState: Boolean = LocalInspectionMode.current,
    skipPartiallyExpanded: Boolean = true,
    confirmValueChange: (SheetValue) -> Boolean = { true },
) = rememberSheetState(
    skipPartiallyExpanded = skipPartiallyExpanded,
    confirmValueChange = confirmValueChange,
    initialValue = initialValue,
    skipHiddenState = skipHiddenState,
)

/**
 * The state of a shown sheet. [back] handles system back, a tap outside and drag-to-dismiss: a
 * [BackNavigation.PredictiveBack] sheet follows the back gesture and dismisses through its back, a
 * [BackNavigation.BackHandler] sheet calls its back on every back press, which may keep the sheet open.
 *
 * The back of a [BackNavigation.PredictiveBack] sheet must dismiss it, by turning the in-screen sheet state null
 * or by popping the sheet destination, because the sheet has already slid out when the back runs. A back that
 * may keep the sheet open, because it is guarded or does nothing, must be a [BackNavigation.BackHandler]. A
 * sheet that is still shown a moment after its back ran slides back in.
 */
interface ModalBottomSheetState {
    val back: BackNavigation
}

private const val PROMINENT_SCRIM_ALPHA = 0.64f
