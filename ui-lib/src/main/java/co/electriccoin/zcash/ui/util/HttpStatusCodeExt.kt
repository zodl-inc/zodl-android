package co.electriccoin.zcash.ui.util

import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import io.ktor.client.plugins.ResponseException

/**
 * Whether [this] is a service-unavailable answer (HTTP 501–504) of a swap API: a Ktor [ResponseException], or
 * SwapKit's [OhttpSwapkitErrorException] from the OHTTP gateway.
 */
fun Exception?.isServiceUnavailableError(): Boolean =
    when (this) {
        is ResponseException -> response.status.value.isServiceUnavailableStatus()
        is OhttpSwapkitErrorException -> status.isServiceUnavailableStatus()
        else -> false
    }

@Suppress("MagicNumber")
private fun Int.isServiceUnavailableStatus(): Boolean = this in 501..504
