package co.electriccoin.zcash.ui.common.extension

import co.electriccoin.zcash.spackle.Twig
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The result of [block], or [fallback] when it throws an [Exception], which is only logged with [failureMessage].
 * The caller's own cancellation is rethrown. Any other cancellation, such as a timeout inside [block], is a failure.
 */
@Suppress("TooGenericExceptionCaught")
suspend inline fun <T> runOrFallback(failureMessage: String, fallback: T, block: () -> T): T =
    try {
        block()
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        Twig.error(e) { failureMessage }
        fallback
    }
