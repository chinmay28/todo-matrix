package io.github.chinmay28.todomatrix.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModesTest {
    private val pi = ServerOrigin("http", "pi.local", 8688)
    private val withServer = ModeState(AppMode.PHONE, ServerList.migrate("http://pi.local:8688"))

    @Test
    fun aFirstLaunchAsksAndLaterOnesGoStraightIn() {
        assertEquals(Screen.Setup(null, null), Modes.screen(ModeState()))
        assertEquals(Screen.Phone, Modes.screen(ModeState(AppMode.PHONE)))
        assertEquals(Screen.Server(pi), Modes.screen(ModeState(AppMode.SERVER, ServerList.migrate("pi.local"))))
        // A server mode whose address no longer reads: ask for it again.
        assertEquals(Screen.Setup(AppMode.SERVER, null), Modes.screen(ModeState(AppMode.SERVER, ServerList.migrate(""))))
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
        assertEquals(ModeState(AppMode.SERVER, ServerList.migrate("http://pi.local:8688")), c.state)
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

    // -- the list of servers -------------------------------------------------

    private val two = ServerList.migrate("pi.local").add("nas.local:9000", "NAS").getOrThrow()
    private val nas = ServerOrigin("http", "nas.local", 9000)

    @Test
    fun connectingToAServerAlreadyListedUsesItAndAddsNothing() {
        val s = ModeState(AppMode.PHONE, two)
        val c = Modes.connect(s, "http://nas.local:9000/some/page").getOrThrow()
        assertEquals(Screen.Server(nas), c.screen)
        assertEquals(two.use(1), c.state.servers)
        // A new one is added at the end and used.
        val d = Modes.connect(s, "https://todo.example.com").getOrThrow()
        assertEquals(3, d.state.servers.size)
        assertEquals(2, d.state.servers.activeIndex)
    }

    @Test
    fun usingAServerSwitchesToItAndChangesNothingElse() {
        val s = ModeState(AppMode.PHONE, two, legacyDone = true)
        val sw = Modes.use(s, 1)!!
        assertEquals(Screen.Server(nas), sw.screen)
        assertEquals(s.copy(mode = AppMode.SERVER, servers = two.use(1)), sw.state)
        assertNull(Modes.use(s, 5))
        // A failover is the same move: the list keeps its order.
        assertEquals(sw, Modes.failover(s, 1))
        assertEquals(two.entries, sw.state.servers.entries)
    }

    @Test
    fun theBadgeNamesTheServerInUse() {
        val s = ModeState(AppMode.SERVER, two.use(1))
        assertEquals("NAS", Modes.badge(s, AppMode.SERVER))
        assertEquals("Use the server (NAS)", Modes.switchLabel(s, AppMode.PHONE))
        assertEquals("http://nas.local:9000", s.serverAddress)
        assertEquals("", ModeState().serverAddress)
    }

    @Test
    fun theLastServerStaysWhileTheServerModeIsInUse() {
        val one = ModeState(AppMode.SERVER, ServerList.migrate("pi.local"))
        assertEquals(ServerList.LAST, Modes.remove(one, 0).exceptionOrNull()?.message)
        // On the phone it can go; switching to a server then asks for one.
        val phone = Modes.remove(one.copy(mode = AppMode.PHONE), 0).getOrThrow()
        assertTrue(phone.servers.isEmpty())
        assertEquals(Screen.Setup(AppMode.SERVER, AppMode.PHONE), Modes.switchTo(phone, AppMode.SERVER).screen)
        // With two, either can go while on a server.
        assertEquals(1, Modes.remove(ModeState(AppMode.SERVER, two), 0).getOrThrow().servers.size)
    }

    @Test
    fun backFromTheServersScreenShowsTheServerNowInUse() {
        val s = ModeState(AppMode.SERVER, two)
        val edited = Modes.edit(s, two.use(1))
        assertEquals(Screen.Server(nas), Modes.back(edited))
        assertEquals(Screen.Phone, Modes.back(edited.copy(mode = AppMode.PHONE)))
        assertEquals(s.copy(servers = two.use(1)), edited)
    }

    @Test
    fun settingsAndTheScreensItOpenGoBackWhereTheyCameFrom() {
        val s = ModeState(AppMode.SERVER, two)
        assertEquals(Screen.Settings, Modes.settings(s))
        assertEquals(Screen.Settings, Modes.settings(s.copy(mode = AppMode.PHONE)))
        // Before the first screen is answered there is nothing to set: it asks.
        assertEquals(Screen.Setup(null, null), Modes.settings(ModeState()))
        // Settings → back to the mode in use.
        assertEquals(Screen.Server(pi), Modes.backFrom(s, Screen.Settings))
        assertEquals(Screen.Phone, Modes.backFrom(s.copy(mode = AppMode.PHONE), Screen.Settings))
        // Servers… from Settings goes back to Settings; from a mode, to the mode.
        assertEquals(Screen.Servers(fromSettings = true), Modes.servers(s, fromSettings = true))
        assertEquals(Screen.Settings, Modes.backFrom(s, Screen.Servers(fromSettings = true)))
        assertEquals(Screen.Server(pi), Modes.backFrom(s, Screen.Servers()))
        // A Use on the way changes which server Back shows.
        assertEquals(Screen.Server(nas), Modes.backFrom(Modes.edit(s, two.use(1)), Screen.Servers()))
        // History goes back to the Servers screen or Settings it came from.
        assertEquals(Screen.Servers(true), Modes.backFrom(s, Screen.History(Screen.Servers(true))))
        assertEquals(Screen.Settings, Modes.backFrom(s, Screen.History(Screen.Settings)))
        assertEquals(Screen.Server(pi), Modes.backFrom(s, Screen.History(Screen.Server(nas))))
        // With no server yet on the phone, Servers… asks for one first.
        val bare = ModeState(AppMode.PHONE)
        assertEquals(Screen.Setup(AppMode.SERVER, AppMode.PHONE), Modes.servers(bare, fromSettings = true))
    }

    @Test
    fun settingsSaysWhereTheTasksAreAndSwitchesWithTheSameWords() {
        val s = ModeState(AppMode.SERVER, two.use(1))
        assertEquals("Connected to NAS (nas.local:9000)", Modes.where(s))
        assertEquals("On this phone", Modes.where(s.copy(mode = AppMode.PHONE)))
        assertEquals("Not chosen yet", Modes.where(ModeState()))
        // The switch in Settings is the one-tap switch: same label, same decision.
        assertEquals("Use this phone", Modes.switchLabel(s, AppMode.SERVER))
        val sw = Modes.switchTo(s, AppMode.PHONE)
        assertEquals(Screen.Phone, sw.screen)
        assertEquals(s.copy(mode = AppMode.PHONE), sw.state)
    }

    @Test
    fun theFallbackSettingsButtonShowsOnlyOverAPageThatOffersNoEntry() {
        // Still loading: nothing yet (a page about to announce itself must not flash it).
        assertFalse(Modes.settingsFallback(pageLoaded = false, pageAnnounced = false))
        assertFalse(Modes.settingsFallback(pageLoaded = false, pageAnnounced = true))
        // Loaded, and the page said it has App settings in its menu: nothing over it.
        assertFalse(Modes.settingsFallback(pageLoaded = true, pageAnnounced = true))
        // Loaded and silent (an older server): the app's own button.
        assertTrue(Modes.settingsFallback(pageLoaded = true, pageAnnounced = false))
        // The cannot-reach screen has its own Settings button.
        assertFalse(Modes.settingsFallback(pageLoaded = true, pageAnnounced = false, errorShown = true))
    }
}
