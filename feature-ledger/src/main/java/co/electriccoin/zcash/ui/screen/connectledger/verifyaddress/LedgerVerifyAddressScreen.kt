package co.electriccoin.zcash.ui.screen.connectledger.verifyaddress

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import co.electriccoin.zcash.ui.design.util.ScreenBack
import co.electriccoin.zcash.ui.screen.connectledger.common.LedgerBluetoothPermissionGate
import kotlinx.serialization.Serializable
import org.koin.androidx.compose.koinViewModel

@Composable
fun LedgerVerifyAddressScreen() {
    val vm = koinViewModel<LedgerVerifyAddressVM>()
    val state by vm.state.collectAsStateWithLifecycle()

    LedgerBluetoothPermissionGate(
        permissionRequestNonce = state.permissionRequestNonce,
        enableBluetoothRequestNonce = state.enableBluetoothRequestNonce,
        onPermissionsGranted = vm::onPermissionsGranted,
        onPermissionsDenied = vm::onPermissionsDenied,
        onBluetoothEnabled = vm::onBluetoothEnabled,
        onBluetoothEnableDeclined = vm::onBluetoothEnableDeclined,
    )

    ScreenBack(state.back)

    LedgerVerifyAddressView(state)
}

/**
 * The address check of a Ledger pairing (MOB-3000), between the export and the birthday screens.
 */
@Serializable
data object LedgerVerifyAddressArgs
