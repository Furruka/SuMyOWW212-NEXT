package com.sumy.oww212.ui.component.bottombar

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FlexibleBottomAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.sumy.oww212.R
import com.sumy.oww212.root.RootStatusRepo
import com.sumy.oww212.ui.LocalMainPagerState

private data class BottomItem(
    @StringRes val label: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

@Composable
fun BottomBarMaterial() {
    val mainPagerState = LocalMainPagerState.current
    val rootReady by remember {
        RootStatusRepo.state.map { it.ready }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val destinations = remember(rootReady) { visibleMainDestinations(rootReady) }
    val items = destinations.map { destination ->
        when (destination) {
            BottomBarDestination.Home -> BottomItem(R.string.home, Icons.Filled.Home, Icons.Outlined.Home)
            BottomBarDestination.SuperUser -> BottomItem(
                R.string.superuser, Icons.Filled.AdminPanelSettings, Icons.Outlined.AdminPanelSettings
            )
            BottomBarDestination.Setting -> BottomItem(R.string.settings, Icons.Filled.Settings, Icons.Outlined.Settings)
        }
    }

    FlexibleBottomAppBar(
        windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(
            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
        )
    ) {
        items.forEachIndexed { index, item ->
            val selected = mainPagerState.selectedPage == index
            NavigationBarItem(
                selected = selected,
                onClick = {
                    if (!selected) mainPagerState.animateToPage(index)
                },
                icon = {
                    Icon(
                        if (selected) item.selectedIcon else item.unselectedIcon,
                        stringResource(item.label)
                    )
                },
                label = {
                    Text(
                        stringResource(item.label),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}
