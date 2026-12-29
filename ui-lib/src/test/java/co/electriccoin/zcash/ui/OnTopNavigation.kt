package co.electriccoin.zcash.ui

import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.serializer
import kotlin.reflect.KClass

/** Collects what the router's custom commands do while the route [onTop] returns is the one on top. */
internal fun NavigationRouter.recordCustomCommands(onTop: () -> KClass<*>): List<NavigationCommand> {
    val commands = mutableListOf<NavigationCommand>()
    every { custom(any()) } answers {
        firstArg<(NavBackStackEntry?) -> NavigationCommand?>()(entryOf(onTop()))?.let { commands.add(it) }
    }
    return commands
}

@OptIn(InternalSerializationApi::class)
internal fun entryOf(route: KClass<*>) =
    mockk<NavBackStackEntry> {
        every { destination.id } returns route.serializer().generateHashCode()
        every { destination.parent } returns null
    }
