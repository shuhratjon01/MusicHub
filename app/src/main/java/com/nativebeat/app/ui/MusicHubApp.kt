package com.nativebeat.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.nativebeat.app.data.LibraryStore
import com.nativebeat.app.vm.HomeViewModel
import com.nativebeat.app.vm.LibraryViewModel
import com.nativebeat.app.vm.PlayerViewModel
import com.nativebeat.app.vm.SearchViewModel

private const val PLAYER = "player"

private fun tabIndex(route: String?): Int = when {
    route == null || route == "home" -> 0
    route == "catalog" -> 1
    route.startsWith("library") -> 2
    else -> 0
}

@Composable
fun MusicHubApp() {
    // ViewModel'и привязаны к Activity: мини-плеер и состояние не пересоздаются при смене вкладок
    val playerVm: PlayerViewModel = viewModel()
    val libVm: LibraryViewModel = viewModel()
    val homeVm: HomeViewModel = viewModel()
    val searchVm: SearchViewModel = viewModel()

    val ui by playerVm.state.collectAsStateWithLifecycle()
    val dl by playerVm.downloads.collectAsStateWithLifecycle()
    val fav by playerVm.favoriteIds.collectAsStateWithLifecycle()
    val online by playerVm.online.collectAsStateWithLifecycle()
    val home by homeVm.state.collectAsStateWithLifecycle()
    val search by searchVm.state.collectAsStateWithLifecycle()
    val query by searchVm.query.collectAsStateWithLifecycle()
    val downloads by LibraryStore.downloads.collectAsStateWithLifecycle()
    val local by LibraryStore.localTracks.collectAsStateWithLifecycle()
    val favorites by LibraryStore.favorites.collectAsStateWithLifecycle()
    val history by LibraryStore.history.collectAsStateWithLifecycle()
    val message by libVm.message.collectAsStateWithLifecycle()
    val libBusy by libVm.busy.collectAsStateWithLifecycle()

    val nav = rememberNavController()
    val backEntry by nav.currentBackStackEntryAsState()
    val route = backEntry?.destination?.route
    var showLog by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            libVm.consumeMessage()
        }
    }

    val actions = remember(dl, fav) {
        TrackActions(
            downloads = dl,
            favoriteIds = fav,
            onDownload = playerVm::download,
            onCancelDownload = playerVm::cancelDownload,
            onDeleteDownload = playerVm::deleteDownload,
            onToggleFavorite = playerVm::toggleFavorite,
        )
    }

    val selectedTab: Tab? = when {
        route == null || route == Tab.Home.route -> Tab.Home
        route == Tab.Catalog.route -> Tab.Catalog
        route.startsWith(Tab.Library.route) -> Tab.Library
        else -> null
    }
    val inPlayer = route == PLAYER

    fun goTab(tab: Tab) {
        nav.navigate(tab.route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            AnimatedVisibility(visible = !inPlayer, enter = fadeIn(tween(200)), exit = fadeOut(tween(150))) {
                FloatingBottomBar(
                    selected = selectedTab,
                    onSelect = ::goTab,
                    miniPlayer = {
                        if (ui.current != null) MiniPlayer(ui, playerVm, onOpen = { nav.navigate(PLAYER) })
                    },
                )
            }
        },
    ) { pad: PaddingValues ->
        NavHost(
            navController = nav,
            startDestination = Tab.Home.route,
            modifier = Modifier,
            // Вкладки скользят в сторону выбранной вкладки; вложенные экраны — вправо/влево; плеер — снизу
            enterTransition = {
                val to = targetState.destination.route
                val dir = if (tabIndex(to) >= tabIndex(initialState.destination.route)) 1 else -1
                when {
                    to == PLAYER -> slideInVertically(tween(320)) { it }
                    to?.startsWith("library/") == true -> slideInHorizontally(tween(300)) { it } + fadeIn(tween(250))
                    else -> slideInHorizontally(tween(320)) { dir * it / 3 } + fadeIn(tween(280))
                }
            },
            exitTransition = {
                val to = targetState.destination.route
                val dir = if (tabIndex(to) >= tabIndex(initialState.destination.route)) 1 else -1
                when {
                    to == PLAYER -> ExitTransition.None
                    to?.startsWith("library/") == true -> slideOutHorizontally(tween(300)) { -it / 4 } + fadeOut(tween(200))
                    else -> slideOutHorizontally(tween(320)) { -dir * it / 3 } + fadeOut(tween(200))
                }
            },
            popEnterTransition = {
                if (initialState.destination.route == PLAYER) EnterTransition.None
                else slideInHorizontally(tween(300)) { -it / 4 } + fadeIn(tween(250))
            },
            popExitTransition = {
                if (initialState.destination.route == PLAYER) slideOutVertically(tween(320)) { it }
                else slideOutHorizontally(tween(300)) { it } + fadeOut(tween(200))
            },
        ) {
            composable(Tab.Home.route) {
                HomeScreen(
                    state = home, history = history, online = online,
                    currentId = ui.current?.id, isPlaying = ui.isPlaying, actions = actions,
                    contentPadding = pad,
                    onPlay = playerVm::play,
                    onRetry = homeVm::load,
                    onOpenLog = { showLog = true },
                    onOpenDownloads = { nav.navigate("library/downloads") },
                    onOpenHistory = { nav.navigate("library/history") },
                )
            }
            composable(Tab.Catalog.route) {
                CatalogScreen(
                    query = query, state = search, shelves = home.shelves,
                    currentId = ui.current?.id, isPlaying = ui.isPlaying, actions = actions,
                    contentPadding = pad,
                    onQueryChange = searchVm::onQueryChange,
                    onSubmit = { searchVm.submit(it) },
                    onLoadMore = searchVm::loadMore,
                    onPlay = playerVm::play,
                    onOpenLog = { showLog = true },
                )
            }
            composable(Tab.Library.route) {
                LibraryScreen(
                    downloads = downloads, local = local, favorites = favorites, history = history,
                    contentPadding = pad,
                    onOpen = { nav.navigate(it) },
                    onTripMusic = {
                        searchVm.submit("Музыка для дороги")
                        goTab(Tab.Catalog)
                    },
                    onOpenLog = { showLog = true },
                )
            }
            composable("library/downloads") {
                TrackListScreen(
                    title = "Скачанные",
                    subtitle = "Доступны без интернета",
                    tracks = downloads.map { it.track },
                    emptyText = "Пока нет скачанных треков. Нажмите стрелку рядом с треком, чтобы скачать.",
                    currentId = ui.current?.id, isPlaying = ui.isPlaying, actions = actions, contentPadding = pad,
                    onBack = { nav.popBackStack() },
                    onPlay = playerVm::play,
                    onExport = libVm::export,
                    busy = libBusy,
                )
            }
            composable("library/mytracks") {
                MyTracksScreen(
                    tracks = local, libVm = libVm,
                    currentId = ui.current?.id, isPlaying = ui.isPlaying, actions = actions, contentPadding = pad,
                    onBack = { nav.popBackStack() }, onPlay = playerVm::play,
                )
            }
            composable("library/favorites") {
                TrackListScreen(
                    title = "Избранное", subtitle = null, tracks = favorites,
                    emptyText = "Здесь появятся треки, отмеченные сердцем.",
                    currentId = ui.current?.id, isPlaying = ui.isPlaying, actions = actions, contentPadding = pad,
                    onBack = { nav.popBackStack() }, onPlay = playerVm::play,
                )
            }
            composable("library/history") {
                TrackListScreen(
                    title = "История прослушивания", subtitle = null, tracks = history.map { it.track },
                    emptyText = "История пока пуста.",
                    currentId = ui.current?.id, isPlaying = ui.isPlaying, actions = actions, contentPadding = pad,
                    onBack = { nav.popBackStack() }, onPlay = playerVm::play,
                )
            }
            composable(PLAYER) {
                PlayerScreen(
                    ui = ui, vm = playerVm, actions = actions,
                    onClose = { nav.popBackStack() },
                    onOpenLog = { showLog = true },
                )
            }
        }
    }

    if (showLog) LogDialog(onDismiss = { showLog = false })
}
