package co.electriccoin.zcash.ui.screen.tor.settings

import co.electriccoin.zcash.ui.design.util.BackNavigation

/** With [isOffForSession] neither option is the stored setting for good yet, so both can be saved. */
data class TorSettingsState(
    val isOptedIn: Boolean,
    val isOffForSession: Boolean,
    val onSaveClick: (optIn: Boolean) -> Unit,
    val back: BackNavigation,
) {
    fun canSave(isOptInSelected: Boolean) = isOffForSession || isOptInSelected != isOptedIn
}
