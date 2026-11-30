package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModesTest {
    private val pi = ServerOrigin("http", "pi.local", 8688)
    private val withServer = ModeState(AppMode.PHONE, "http://pi.local:8688")

    @Test
    fun aFirstLaunchAsksAndLaterOnesGoStraightIn() {
        assertEquals(Screen.Setup(null, null), Modes.screen(ModeState()))
        assertEquals(Screen.Phone, Modes.screen(ModeState(AppMode.PHONE)))
        assertEquals(Screen.Server(pi), Modes.screen(ModeState(AppMode.SERVER, "pi.local")))
        // A server mode whose address no longer reads: ask for it again.
        assertEquals(Screen.Setup(AppMode.SERVER, null), Modes.screen(ModeState(AppMode.SERVER, "")))
    }

    @Test
    fun switchingKeepsTheOtherModesAddress() {
        val toServer = Modes.switchTo(withServer, AppMode.SERVER)
        assertEquals(Screen.Server(pi), toServer.screen)
        assertEquals(withServer.copy(mode = AppMode.SERVER), toServer.state)
        val back = Modes.switchTo(toServer.state, AppMode.PHONE)
        assertEquals(Screen.Phone, back.screen)
        // Back where it started: only the mode ever changed.
        assertEquals(withServer, back.state)
    }

    @Test
    fun switchingToAServerNotSetYetAsksAndChangesNothing() {
        val s = ModeState(AppMode.PHONE)
        val sw = Modes.switchTo(s, AppMode.SERVER)
        assertEquals(s, sw.state)
        val setup = sw.screen as Screen.Setup
        assertEquals(AppMode.SERVER, setup.preselect)
        assertEquals(AppMode.PHONE, setup.returnTo)
        // Back: the phone, exactly as it was.
        assertEquals(Screen.Phone, Modes.back(s, setup))
        // Continue with an address: the server, and it is remembered.
        val c = Modes.connect(s, "pi.local").getOrThrow()
        assertEquals(Screen.Server(pi), c.screen)
        assertEquals(ModeState(AppMode.SERVER, "http://pi.local:8688"), c.state)
    }

    @Test
    fun backOnAFirstLaunchLeaves() {
        assertNull(Modes.back(ModeState(), Screen.Setup(null, null)))
    }

    @Test
    fun aBadAddressIsRefusedWithAReason() {
        val r = Modes.connect(ModeState(), "ftp://x")
        assertTrue(r.isFailure)
        assertEquals("The address must start with http:// or https://.", r.exceptionOrNull()?.message)
    }

    @Test
    fun theBadgeAndTheSwitchSayWhereYouAreAndWhereYouGo() {
        assertEquals("On this phone", Modes.badge(withServer, AppMode.PHONE))
        assertEquals("pi.local:8688", Modes.badge(withServer, AppMode.SERVER))
        assertEquals("Use the server (pi.local:8688)", Modes.switchLabel(withServer, AppMode.PHONE))
        assertEquals("Use a server…", Modes.switchLabel(ModeState(AppMode.PHONE), AppMode.PHONE))
        assertEquals("Use this phone", Modes.switchLabel(withServer, AppMode.SERVER))
        assertEquals("Switch to server", Modes.shortcutLabel(AppMode.PHONE))
        assertEquals("Switch to phone", Modes.shortcutLabel(AppMode.SERVER))
    }

    @Test
    fun modeIds() {
        assertEquals(AppMode.PHONE, AppMode.of("phone"))
        assertEquals(AppMode.SERVER, AppMode.of("server"))
        assertNull(AppMode.of("Phone"))
        assertEquals(AppMode.SERVER, AppMode.PHONE.other)
    }
}
