package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.screen.scan.ScanGenericAddressArgs
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import java.math.BigDecimal

class NavigateToScanGenericAddressUseCase(
    private val navigationRouter: NavigationRouter
) {
    private val pipeline = MutableSharedFlow<ScanAddressPipelineResult>(extraBufferCapacity = 1)

    suspend operator fun invoke(): ScanResult? {
        val args = ScanGenericAddressArgs()
        navigationRouter.forward(args)
        val result = pipeline.first { it.args.requestId == args.requestId }
        return when (result) {
            is ScanAddressPipelineResult.Cancelled -> null
            is ScanAddressPipelineResult.Scanned -> ScanResult(address = result.address, amount = result.amount)
        }
    }

    /**
     * Resolves the pending scan as cancelled without navigating, for a scanner that closes without a result. It
     * never suspends, so the scanner calls it from onCleared; once a result was delivered nobody waits for the
     * request any more and the cancellation is dropped.
     */
    fun onScanCancelled(args: ScanGenericAddressArgs) {
        pipeline.tryEmit(ScanAddressPipelineResult.Cancelled(args))
    }

    /**
     * Resolves the pending scan as cancelled without navigating, for a scan that opened a different flow instead
     * (e.g. a gift card link), which takes care of navigation itself.
     */
    suspend fun onScanRedirected(args: ScanGenericAddressArgs) {
        pipeline.emit(ScanAddressPipelineResult.Cancelled(args))
    }

    suspend fun onScanned(
        address: String,
        amount: BigDecimal?,
        args: ScanGenericAddressArgs
    ) {
        pipeline.emit(ScanAddressPipelineResult.Scanned(address, amount, args))
    }
}

private sealed interface ScanAddressPipelineResult {
    val args: ScanGenericAddressArgs

    data class Cancelled(
        override val args: ScanGenericAddressArgs
    ) : ScanAddressPipelineResult

    data class Scanned(
        val address: String,
        val amount: BigDecimal?,
        override val args: ScanGenericAddressArgs
    ) : ScanAddressPipelineResult
}

data class ScanResult(
    val address: String,
    val amount: BigDecimal?
)
