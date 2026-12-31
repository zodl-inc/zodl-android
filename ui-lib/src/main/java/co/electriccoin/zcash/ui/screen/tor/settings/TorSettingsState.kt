package co.electriccoin.zcash.ui.screen.tor.settings

import co.electriccoin.zcash.ui.design.util.BackNavigation

data class TorSettingsState(
    val isOptedIn: Boolean,
    val onSaveClick: (optIn: Boolean) -> Unit,
    val back: BackNavigation,
) {
    fun canSave(isOptInSelected: Boolean) = isOptInSelected != isOptedIn
}
