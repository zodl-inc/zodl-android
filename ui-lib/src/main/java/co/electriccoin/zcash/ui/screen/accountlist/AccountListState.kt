package co.electriccoin.zcash.ui.screen.accountlist

import androidx.annotation.DrawableRes
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.component.listitem.ListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.StyledStringResource

data class AccountListState(
    val items: List<AccountListItem>?,
    val isLoading: Boolean,
    val addWalletButton: ButtonState?,
    override val back: BackNavigation,
) : ModalBottomSheetState

data class ZashiAccountListItemState(
    @field:DrawableRes val icon: Int,
    val title: StringResource,
    val subtitle: StyledStringResource,
    val isSelected: Boolean,
    val onClick: () -> Unit
)

sealed interface AccountListItem {
    data class Account(
        val state: ZashiAccountListItemState
    ) : AccountListItem

    data class Other(
        val state: ListItemState
    ) : AccountListItem
}
