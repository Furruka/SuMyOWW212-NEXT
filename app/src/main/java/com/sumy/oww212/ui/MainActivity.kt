package com.sumy.oww212.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults.flingBehavior
import androidx.compose.foundation.pager.PagerDefaults.pageNestedScrollConnection
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.sumy.oww212.ui.component.bottombar.BottomBar
import com.sumy.oww212.ui.component.bottombar.MainPagerState
import com.sumy.oww212.ui.component.bottombar.SideRail
import com.sumy.oww212.ui.component.bottombar.rememberMainPagerState
import com.sumy.oww212.ui.component.bottombar.visibleMainDestinations
import com.sumy.oww212.ui.component.bottombar.mainPageIndex
import com.sumy.oww212.ui.component.bottombar.BottomBarDestination
import com.sumy.oww212.ui.component.bottombar.useNavigationRail
import com.sumy.oww212.ui.navigation3.LocalNavigator
import com.sumy.oww212.ui.navigation3.Navigator
import com.sumy.oww212.ui.navigation3.Route
import com.sumy.oww212.ui.navigation3.rememberNavigator
import com.sumy.oww212.root.RebootGuard
import com.sumy.oww212.root.RootStatusRepo
import com.sumy.oww212.ui.screen.about.AboutScreen
import com.sumy.oww212.ui.screen.colorpalette.ColorPaletteScreen
import com.sumy.oww212.ui.screen.home.HomePager
import com.sumy.oww212.ui.screen.permission.PermissionScreen
import com.sumy.oww212.ui.screen.superuser.SuAuthGate
import com.sumy.oww212.ui.screen.superuser.RootManagerPager
import com.sumy.oww212.ui.screen.superuser.TerminalPager
import kotlinx.coroutines.delay
import com.sumy.oww212.ui.screen.settings.SettingPager
import com.sumy.oww212.ui.theme.AppDensity
import com.sumy.oww212.ui.theme.SuMyOWW212Theme
import com.sumy.oww212.ui.theme.LocalColorMode
import com.sumy.oww212.ui.theme.LocalEnableBlur
import com.sumy.oww212.ui.theme.LocalEnableFloatingBottomBar
import com.sumy.oww212.ui.theme.LocalEnableFloatingBottomBarBlur
import com.sumy.oww212.ui.util.rememberBlurBackdrop
import com.sumy.oww212.ui.util.rememberContentReady
import com.sumy.oww212.ui.viewmodel.MainActivityViewModel
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.utils.PagerGestureNestedScrollConnection
import top.yukonga.miuix.kmp.utils.PagerInterceptionMode
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.pagerGestureOverride

class MainActivity : ComponentActivity() {

    private val intentState = MutableStateFlow(0)

    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        setContent {
            LaunchedEffect(Unit) { RebootGuard.onAppStart(applicationContext) }
            val viewModel = viewModel<MainActivityViewModel>()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val selectedMainPage by viewModel.selectedMainPage.collectAsStateWithLifecycle()
            val appSettings = uiState.appSettings
            val uiMode = uiState.uiMode
            val darkMode = appSettings.colorMode.isDark || (appSettings.colorMode.isSystem && isSystemInDarkTheme())

            DisposableEffect(darkMode) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { darkMode },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { darkMode },
                )
                window.isNavigationBarContrastEnforced = false
                onDispose { }
            }

            val navigator = rememberNavigator(Route.Main)
            SideEffect { AppDensity.multiplier = uiState.pageScale * 0.75f }
            val systemDensity = LocalDensity.current
            val density = remember(systemDensity, uiState.pageScale) {
                // Keep the settings slider semantics unchanged, but make its 100%
                // render at 75% of the previous physical size.
                Density(systemDensity.density * uiState.pageScale * 0.75f, systemDensity.fontScale)
            }

            CompositionLocalProvider(
                LocalNavigator provides navigator,
                LocalDensity provides density,
                LocalColorMode provides appSettings.colorMode.value,
                LocalEnableBlur provides (uiState.enableBlur && Build.VERSION.SDK_INT >= 33),
                LocalEnableFloatingBottomBar provides uiState.enableFloatingBottomBar,
                LocalEnableFloatingBottomBarBlur provides (uiState.enableFloatingBottomBarBlur && Build.VERSION.SDK_INT >= 33),
                LocalUiMode provides uiMode,
            ) {
                SuMyOWW212Theme(appSettings = appSettings, uiMode = uiMode) {
                    val swipeDismiss = if (uiState.enableSwipeDismiss) {
                        if (LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) {
                            NavSwipeDirection.RightToLeft
                        } else {
                            NavSwipeDirection.LeftToRight
                        }
                    } else {
                        NavSwipeDirection.None
                    }
                    val mainScreenEntry = @Composable {
                        MainScreen(
                            initialPage = selectedMainPage,
                            pagerInterceptionMode = uiState.pagerInterceptionMode,
                            onPageChanged = viewModel::setSelectedMainPage,
                        )
                    }

                    val navDisplay = @Composable {
                        NavDisplay(
                            backStack = navigator.backStack,
                            effects = NavDisplayEffects(cornerClipRadius = rememberNavSystemCornerRadius()),
                            onBack = {
                                navigator.pop()
                            },
                        ) {
                            entry<Route.Main>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                            entry<Route.About>(swipeDismiss = swipeDismiss) { AboutScreen() }
                            entry<Route.ColorPalette>(swipeDismiss = swipeDismiss) { ColorPaletteScreen() }
                            entry<Route.Permissions>(swipeDismiss = swipeDismiss) { PermissionScreen() }
                            entry<Route.Terminal>(swipeDismiss = swipeDismiss) { TerminalPager(0.dp) { navigator.pop() } }
                            entry<Route.Home>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                            entry<Route.Settings>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                        }
                    }

                    when (uiMode) {
                        UiMode.Material -> androidx.compose.material3.Scaffold { navDisplay() }
                        UiMode.Miuix -> Scaffold { navDisplay() }
                    }

                    // 全局：监听第三方应用的 root 授权请求并弹窗
                    SuAuthGate()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Increment intentState to trigger LaunchedEffect re-execution
        intentState.value += 1
    }
}

val LocalMainPagerState = staticCompositionLocalOf<MainPagerState> { error("LocalMainPagerState not provided") }

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun MainScreen(
    initialPage: Int = 0,
    pagerInterceptionMode: Int = PagerInterceptionMode.CrossAxisInterceptor.ordinal,
    onPageChanged: (Int) -> Unit = {},
) {
    val navController = LocalNavigator.current
    val enableBlur = LocalEnableBlur.current
    val enableFloatingBottomBar = LocalEnableFloatingBottomBar.current
    val enableFloatingBottomBarBlur = LocalEnableFloatingBottomBarBlur.current
    val useNavigationRail = useNavigationRail(enableFloatingBottomBar)
    // Navigation depends only on readiness, not the uptime/latency refreshed by
    // the home status card. Keep those updates from recomposing the whole pager.
    val rootNavigationState by remember {
        RootStatusRepo.state.map { it.ready to it.checking }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false to true)
    val (rootReady, rootChecking) = rootNavigationState
    val destinations = remember(rootReady) { visibleMainDestinations(rootReady) }
    val initialPagerPage = mainPageIndex(destinations, initialPage)
    // The page index is meaningful only within this destination list. Recreate the pager when
    // root readiness changes so the former Settings index cannot briefly become the Root page.
    val pagerState = key(destinations) {
        rememberPagerState(initialPage = initialPagerPage, pageCount = { destinations.size })
    }
    val mainPagerState = rememberMainPagerState(pagerState, animatePageChanges = !useNavigationRail)
    LaunchedEffect(destinations, initialPage, rootChecking) {
        val targetPage = mainPageIndex(destinations, initialPage)
        if (pagerState.settledPage != targetPage) pagerState.scrollToPage(targetPage)
        if (!rootChecking && destinations.none { it.ordinal == initialPage }) {
            onPageChanged(BottomBarDestination.Home.ordinal)
        }
    }
    val pagerMode = PagerInterceptionMode.entries.getOrElse(pagerInterceptionMode) { PagerInterceptionMode.Native }
    val interceptPagerGestures = pagerMode == PagerInterceptionMode.CrossAxisInterceptor
    val uiMode = LocalUiMode.current
    val surfaceColor = when (uiMode) {
        UiMode.Material -> MaterialTheme.colorScheme.surface // Blur is not used in Material, this is just a placeholder
        UiMode.Miuix -> MiuixTheme.colorScheme.surface
    }
    val blurBackdrop = rememberBlurBackdrop(enableBlur)

    val backdrop = rememberLayerBackdrop {
        drawRect(surfaceColor)
        drawContent()
    }

    val settledPage = mainPagerState.pagerState.settledPage
    val settledDestination = destinations.getOrNull(settledPage) ?: BottomBarDestination.Home
    val rootStatusScope = rememberCoroutineScope()
    // One lifecycle owner controls polling for both UI styles. Offscreen home
    // pages must not restart it on resume while the Root list is in front.
    val shouldPollRoot = settledDestination == BottomBarDestination.Home || !rootReady
    LifecycleResumeEffect(shouldPollRoot) {
        if (shouldPollRoot) {
            RootStatusRepo.start(rootStatusScope)
        } else {
            RootStatusRepo.stop()
        }
        onPauseOrDispose { RootStatusRepo.stop() }
    }

    LaunchedEffect(settledPage, destinations, initialPage) {
        if (destinations.none { it.ordinal == initialPage }) return@LaunchedEffect
        val destination = destinations.getOrNull(settledPage) ?: BottomBarDestination.Home
        onPageChanged(destination.ordinal)
    }

    val currentPage = mainPagerState.pagerState.currentPage
    LaunchedEffect(currentPage) {
        mainPagerState.syncPage()
    }

    MainScreenBackHandler(mainPagerState, navController)

    CompositionLocalProvider(
        LocalMainPagerState provides mainPagerState
    ) {
        val contentReady = rememberContentReady()
        val pagerContent = @Composable { bottomInnerPadding: Dp ->
            Box(modifier = if (blurBackdrop != null) Modifier.layerBackdrop(blurBackdrop) else Modifier) {
                HorizontalPager(
                    modifier = Modifier
                        .pagerGestureOverride(pagerState = mainPagerState.pagerState, mode = pagerMode)
                        .then(if (enableFloatingBottomBar && enableFloatingBottomBarBlur) Modifier.layerBackdrop(backdrop) else Modifier),
                    state = mainPagerState.pagerState,
                    // Avoid retaining another complete list/settings page on
                    // the watch; repositories retain data across page changes.
                    beyondViewportPageCount = 0,
                    overscrollEffect = null,
                    userScrollEnabled = !interceptPagerGestures,
                    pageNestedScrollConnection = if (interceptPagerGestures) {
                        PagerGestureNestedScrollConnection
                    } else {
                        pageNestedScrollConnection(
                            state = mainPagerState.pagerState,
                            orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                        )
                    },
                    flingBehavior = flingBehavior(
                        state = mainPagerState.pagerState,
                        snapAnimationSpec = PagerNavigationSpringSpec,
                    ),
                ) { page ->
                    val isCurrentPage = page == settledPage
                    when (destinations.getOrNull(page)) {
                        BottomBarDestination.Home -> if (isCurrentPage || contentReady) HomePager(navController, bottomInnerPadding, isCurrentPage)
                        BottomBarDestination.SuperUser -> if (isCurrentPage || contentReady) RootManagerPager(bottomInnerPadding, isCurrentPage)
                        BottomBarDestination.Setting -> if (isCurrentPage || contentReady) SettingPager(navController, bottomInnerPadding)
                        null -> Unit
                    }
                }
            }
        }

        if (useNavigationRail) {
            val startInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Start)
            val navBarBottomPadding = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

            when (uiMode) {
                UiMode.Material -> androidx.compose.material3.Scaffold {
                    Row {
                        SideRail()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .consumeWindowInsets(startInsets)
                        ) {
                            pagerContent(navBarBottomPadding)
                        }
                    }
                }

                UiMode.Miuix -> Scaffold { _ ->
                    Row {
                        SideRail()
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .consumeWindowInsets(startInsets)
                        ) {
                            pagerContent(navBarBottomPadding)
                        }
                    }
                }
            }
        } else {
            val bottomBar = @Composable {
                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BottomBar(
                        blurBackdrop = blurBackdrop,
                        backdrop = backdrop,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }

            when (uiMode) {
                UiMode.Material -> androidx.compose.material3.Scaffold(bottomBar = bottomBar) { innerPadding ->
                    pagerContent(innerPadding.calculateBottomPadding())
                }

                UiMode.Miuix -> Scaffold(bottomBar = bottomBar) { innerPadding ->
                    pagerContent(innerPadding.calculateBottomPadding())
                }
            }
        }
    }
}

@Composable
private fun MainScreenBackHandler(
    mainState: MainPagerState,
    navController: Navigator,
) {
    val isPagerBackHandlerEnabled by remember {
        derivedStateOf {
            navController.current() is Route.Main && navController.backStackSize() == 1 && mainState.selectedPage != 0
        }
    }

    val navEventState = rememberNavigationEventState(NavigationEventInfo.None)

    NavigationBackHandler(
        state = navEventState,
        isBackEnabled = isPagerBackHandlerEnabled,
        onBackCompleted = {
            mainState.animateToPage(0)
        }
    )
}
