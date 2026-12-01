package co.electriccoin.zcash.ui.util

import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import io.ktor.client.plugins.ResponseException
import io.ktor.http.HttpStatusCode

@Suppress("MagicNumber")
fun HttpStatusCode.isServiceUnavailable(): Boolean = value in (501..504)

/**
 * Whether [this] is a service-unavailable answer (see [isServiceUnavailable]) of a swap API: a Ktor
 * [ResponseException], or SwapKit's [OhttpSwapkitErrorException] from the OHTTP gateway.
 */
fun Exception?.isServiceUnavailableError(): Boolean =
    when (this) {
        is ResponseException -> response.status.isServiceUnavailable()
        is OhttpSwapkitErrorException -> HttpStatusCode.fromValue(status).isServiceUnavailable()
        else -> false
    }
