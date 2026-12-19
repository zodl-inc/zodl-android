package co.electriccoin.zcash.ui.screen.viewingkey.imported

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import co.electriccoin.zcash.ui.common.compose.AccountFormHeaderState
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.viewingkey.vkAvatar
import co.electriccoin.zcash.viewingkey.R

@Immutable
internal data class ImportedVKState(
    val header: AccountFormHeaderState,
    val doneButton: ButtonState,
    val back: BackNavigation,
) {
    companion object {
        val preview: ImportedVKState = create(color = null, onDoneClick = {}, back = BackNavigation.PredictiveBack {})

        /** The success screen with the new account's avatar in [color], the default one without. */
        fun create(
            color: Color?,
            onDoneClick: () -> Unit,
            back: BackNavigation,
        ) = ImportedVKState(
            header =
                AccountFormHeaderState(
                    avatar = vkAvatar(color = color),
                    heading = stringRes(R.string.view_only_imported_heading),
                    message = stringRes(R.string.view_only_imported_message),
                ),
            doneButton =
                ButtonState(
                    text = stringRes(R.string.view_only_imported_done),
                    style = ButtonStyle.PRIMARY,
                    onClick = onDoneClick,
                ),
            back = back,
        )
    }
}

internal object ImportedVKTag {
    const val DONE_BUTTON = "view_only_imported_done_button"
}
