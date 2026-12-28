package co.electriccoin.zcash.ui.screen.tor.settings

import co.electriccoin.zcash.ui.design.util.BackNavigation

/**
 * [isOptedIn] is the saved setting, also while Tor is off only until the app is closed ([isOffForSession]). Either
 * option can be saved then: On ends the temporary off, Off turns Tor off for good.
 */
data class TorSettingsState(
    val isOptedIn: Boolean,
    val isOffForSession: Boolean,
    val onSaveClick: (optIn: Boolean) -> Unit,
    val back: BackNavigation,
) {
    fun canSave(isOptInSelected: Boolean) = isOffForSession || isOptInSelected != isOptedIn
}
