package com.sumy.oww212.ui.component.bottombar

import org.junit.Assert.assertEquals
import org.junit.Test

class MainDestinationsTest {
    @Test
    fun rootPageIsAbsentUntilRootIsReady() {
        val withoutRoot = visibleMainDestinations(rootReady = false)
        val withRoot = visibleMainDestinations(rootReady = true)

        assertEquals(
            listOf(BottomBarDestination.Home, BottomBarDestination.Setting),
            withoutRoot,
        )
        assertEquals(
            listOf(BottomBarDestination.Home, BottomBarDestination.SuperUser, BottomBarDestination.Setting),
            withRoot,
        )
    }

    @Test
    fun savedLogicalPageMapsToVisiblePageIndex() {
        val withoutRoot = visibleMainDestinations(rootReady = false)
        val withRoot = visibleMainDestinations(rootReady = true)

        assertEquals(0, mainPageIndex(withoutRoot, BottomBarDestination.SuperUser.ordinal))
        assertEquals(1, mainPageIndex(withoutRoot, BottomBarDestination.Setting.ordinal))
        assertEquals(2, mainPageIndex(withRoot, BottomBarDestination.Setting.ordinal))
    }
}
