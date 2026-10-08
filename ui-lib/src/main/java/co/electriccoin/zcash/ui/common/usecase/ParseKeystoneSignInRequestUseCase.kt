package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.common.provider.KeystoneSDKProvider
import co.electriccoin.zcash.ui.screen.connectkeystone.connect.ConnectKeystoneArgs
import co.electriccoin.zcash.ui.screen.selectkeystoneaccount.SelectKeystoneAccount
import com.sparrowwallet.hummingbird.UR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ParseKeystoneSignInRequestUseCase(
    private val navigationRouter: NavigationRouter,
    keystoneSDKProvider: KeystoneSDKProvider,
) : BaseKeystoneScanner(keystoneSDKProvider) {
    override suspend fun onSuccess(ur: UR) {
        parseOrThrow(ur)
        navigationRouter.replaceFrom(ConnectKeystoneArgs::class, SelectKeystoneAccount(ur.toString()))
    }

    @Suppress("TooGenericExceptionCaught")
    @Throws(InvalidKeystoneSignInQRException::class)
    private suspend fun parseOrThrow(ur: UR) =
        withContext(Dispatchers.Default) {
            try {
                keystoneSDKProvider.parseZcashAccounts(ur)
            } catch (e: Exception) {
                throw InvalidKeystoneSignInQRException(e)
            }
        }
}

class InvalidKeystoneSignInQRException(
    cause: Throwable
) : Exception(cause)
