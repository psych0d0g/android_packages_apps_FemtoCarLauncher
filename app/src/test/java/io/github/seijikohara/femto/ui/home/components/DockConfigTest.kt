package io.github.seijikohara.femto.ui.home.components

import io.github.seijikohara.femto.data.dock.DockNavId
import io.github.seijikohara.femto.data.dock.DockStatusId
import io.github.seijikohara.femto.data.music.MusicCardState
import io.github.seijikohara.femto.data.vehicle.MODEM_MAX_LEVEL
import io.github.seijikohara.femto.testfixtures.fakeNowPlaying
import io.github.seijikohara.femto.ui.home.HomeAction
import org.junit.Test
import kotlin.test.assertEquals

// DockConfig.visibleNav / visibleStatus is the ordered, hidden-filtered view
// HorizontalDock/VerticalDock and StatusCluster render from; these tests pin
// its default (today's fixed dock, byte-identical) and the filter behavior a
// future reorder/hide UI will drive.
class DockConfigTest {
    @Test
    fun `visibleNav is navOrder with navHidden filtered out, order preserved`() {
        val config =
            DockConfig(
                navOrder = listOf(DockNavId.SETTINGS, DockNavId.MUSIC, DockNavId.PHONE),
                navHidden = setOf(DockNavId.MUSIC),
            )
        assertEquals(listOf(DockNavId.SETTINGS, DockNavId.PHONE), config.visibleNav)
    }

    @Test
    fun `visibleStatus is statusOrder with statusHidden filtered out, order preserved`() {
        val config =
            DockConfig(
                statusOrder = listOf(DockStatusId.BATTERY, DockStatusId.GPS, DockStatusId.WIFI),
                statusHidden = setOf(DockStatusId.GPS),
            )
        assertEquals(listOf(DockStatusId.BATTERY, DockStatusId.WIFI), config.visibleStatus)
    }
}

// navSpecFor is the exhaustive DockNavId -> icon/label/action mapping the dock
// renders each visible button from; pinning it here catches a mapping typo or
// an accidental duplicate action independently of the Roborazzi goldens (which
// only catch a mapping change that also shifts pixels).
class NavSpecForTest {
    @Test
    fun `every DockNavId maps to a distinct label resource`() {
        val labels = DockNavId.entries.map { navSpecFor(it).labelRes }
        assertEquals(labels.distinct(), labels)
    }

    @Test
    fun `every DockNavId maps to a distinct action`() {
        val actions = DockNavId.entries.map { navSpecFor(it).action }
        assertEquals(actions.distinct(), actions)
    }

    @Test
    fun `PHONE and MUSIC map to their AppsBarShortcut, not a generic action`() {
        assertEquals(HomeAction.Shortcut(AppsBarShortcut.Phone), navSpecFor(DockNavId.PHONE).action)
        assertEquals(HomeAction.Shortcut(AppsBarShortcut.Music), navSpecFor(DockNavId.MUSIC).action)
    }

    // AVIN Avant 4 fork: the CD changer and restart buttons.
    @Test
    fun `CD launches the CD changer app and sits right after Music`() {
        assertEquals(HomeAction.LaunchMusicSource(CD_CHANGER_PACKAGE), navSpecFor(DockNavId.CD).action)
        assertEquals(DockNavId.MUSIC.ordinal + 1, DockNavId.CD.ordinal)
    }

    @Test
    fun `POWER opens the restart dialog`() = assertEquals(HomeAction.OpenPowerMenu, navSpecFor(DockNavId.POWER).action)

    @Test
    fun `APPS opens the drawer and SETTINGS opens settings`() {
        assertEquals(HomeAction.OpenAppDrawer, navSpecFor(DockNavId.APPS).action)
        assertEquals(HomeAction.OpenSettings, navSpecFor(DockNavId.SETTINGS).action)
    }
}

// AVIN Avant 4 fork: the CD button shows only with its app, and the playing source lights its button.
class AvantDockTest {
    @Test
    fun `CD shows only while the CD changer is installed, and stays hidden when the user hid it`() {
        val user = setOf(DockNavId.BROWSER)
        assertEquals(user, withCdChanger(user, installed = true))
        assertEquals(user + DockNavId.CD, withCdChanger(user, installed = false))
        assertEquals(setOf(DockNavId.CD), withCdChanger(setOf(DockNavId.CD), installed = true))
    }

    @Test
    fun `the playing source lights CD for the CD changer and MUSIC for any other player`() {
        assertEquals(DockNavId.CD, activeDockNav(playing(CD_CHANGER_PACKAGE, isPlaying = true)))
        assertEquals(DockNavId.MUSIC, activeDockNav(playing("com.example.player", isPlaying = true)))
    }

    @Test
    fun `nothing lights while the source is paused or absent`() {
        assertEquals(null, activeDockNav(playing(CD_CHANGER_PACKAGE, isPlaying = false)))
        assertEquals(null, activeDockNav(MusicCardState.NeedsPermission))
    }

    @Test
    fun `the stick's 0 to 5 level spans the dock's bars, empty to full`() =
        assertEquals(listOf(0, 1, 2, 2, 3, 4), (0..MODEM_MAX_LEVEL).map { modemBars(it) })

    private fun playing(
        packageName: String,
        isPlaying: Boolean,
    ) = MusicCardState.Playing(fakeNowPlaying(packageName = packageName, isPlaying = isPlaying))
}
