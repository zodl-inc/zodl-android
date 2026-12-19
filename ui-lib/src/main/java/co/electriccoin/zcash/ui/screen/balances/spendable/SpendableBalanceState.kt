package co.electriccoin.zcash.ui.screen.balances.spendable

import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource

data class SpendableBalanceState(
    val title: StringResource,
    val message: StringResource,
    val rows: List<SpendableBalanceRowState>,
    val shieldButton: SpendableBalanceShieldButtonState?,
    val positive: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState

data class SpendableBalanceRowState(
    val title: StringResource,
    val icon: ImageResource,
    val value: StringResource
)

data class SpendableBalanceShieldButtonState(
    val amount: Zatoshi,
    val onShieldClick: () -> Unit,
    /** `false` while the wallet syncs: the SDK can't shield until the wallet reaches the chain tip. */
    val isEnabled: Boolean = true,
)
