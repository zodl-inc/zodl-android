package co.electriccoin.zcash.ui.screen.crashreporting.model

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class CrashReportingOptInState(
    val isOptedIn: Boolean,
    val back: BackNavigation,
    val onSaveClicked: (enabled: Boolean) -> Unit,
) {
    companion object {
        fun new(
            isOptedIn: Boolean = true,
            back: BackNavigation = BackNavigation.PredictiveBack {},
            onSaveClicked: (enabled: Boolean) -> Unit = {}
        ) = CrashReportingOptInState(
            isOptedIn = isOptedIn,
            back = back,
            onSaveClicked = onSaveClicked
        )
    }
}
