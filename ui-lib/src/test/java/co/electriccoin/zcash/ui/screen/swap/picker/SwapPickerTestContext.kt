package co.electriccoin.zcash.ui.screen.swap.picker

import android.content.Context
import android.content.res.Configuration
import io.mockk.every
import io.mockk.mockk
import java.util.Locale

/** A context whose configuration names a locale, which the pickers resolve token and chain names in. */
@Suppress("DEPRECATION")
internal fun englishContext(): Context {
    val configuration = Configuration().apply { locale = Locale.US }
    return mockk(relaxed = true) { every { resources.configuration } returns configuration }
}
