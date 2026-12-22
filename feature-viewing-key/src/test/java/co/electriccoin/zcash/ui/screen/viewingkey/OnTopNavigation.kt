package co.electriccoin.zcash.ui.screen.viewingkey

import androidx.navigation.NavBackStackEntry
import androidx.navigation.serialization.generateHashCode
import co.electriccoin.zcash.ui.NavigationCommand
import co.electriccoin.zcash.ui.NavigationRouter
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
private fun entryOf(route: KClass<*>) =
    mockk<NavBackStackEntry> { every { destination.id } returns route.serializer().generateHashCode() }
