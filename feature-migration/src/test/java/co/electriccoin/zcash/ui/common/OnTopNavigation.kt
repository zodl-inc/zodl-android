package co.electriccoin.zcash.ui.common

import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.serializer
import kotlin.reflect.KClass

/** The back stack entry of [route], for a fake router that runs custom commands. */
@OptIn(InternalSerializationApi::class)
internal fun entryOf(route: KClass<*>) =
    mockk<NavBackStackEntry> { every { destination.id } returns route.serializer().generateHashCode() }
