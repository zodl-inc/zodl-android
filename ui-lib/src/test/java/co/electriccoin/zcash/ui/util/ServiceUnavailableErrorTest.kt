package co.electriccoin.zcash.ui.util

import co.electriccoin.zcash.ui.common.provider.OhttpSwapkitErrorException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A SwapKit answer from the OHTTP gateway that the service is unavailable shows the "try later" copy, as the same
 * answer did over Ktor before SwapKit moved onto OHTTP.
 */
class ServiceUnavailableErrorTest {
    @Test
    fun aSwapkitServiceUnavailableAnswerIsOne() {
        listOf(501, 502, 503, 504).forEach { status ->
            assertTrue(swapkitError(status).isServiceUnavailableError(), "HTTP $status")
        }
    }

    @Test
    fun anyOtherAnswerIsNot() {
        listOf(400, 401, 403, 404, 429, 500).forEach { status ->
            assertFalse(swapkitError(status).isServiceUnavailableError(), "HTTP $status")
        }
        assertFalse(IllegalStateException("no route").isServiceUnavailableError())
        assertFalse((null as Exception?).isServiceUnavailableError())
    }

    private fun swapkitError(status: Int) =
        OhttpSwapkitErrorException(status = status, error = null, url = "https://swapkit.zodl.com/track")
}
