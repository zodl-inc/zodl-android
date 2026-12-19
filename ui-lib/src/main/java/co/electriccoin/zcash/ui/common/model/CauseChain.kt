package co.electriccoin.zcash.ui.common.model

/**
 * This throwable followed by its chain of causes. A chain that loops back on itself ends the walk.
 */
internal fun Throwable.causeChain(): Sequence<Throwable> =
    sequence {
        val seen = mutableSetOf<Throwable>()
        var current: Throwable? = this@causeChain
        while (current != null && seen.add(current)) {
            yield(current)
            current = current.cause
        }
    }
