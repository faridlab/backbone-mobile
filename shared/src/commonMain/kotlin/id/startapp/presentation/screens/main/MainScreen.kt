package id.startapp.presentation.screens.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.stack.animation.slide
import com.arkivanov.decompose.extensions.compose.stack.animation.stackAnimation
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import id.startapp.presentation.navigation.backGestureAnimation
import id.startapp.presentation.screens.account.AccountScreen
import id.startapp.presentation.screens.auth.AuthScreen
import id.startapp.presentation.screens.home.HomeScreen
import id.startapp.presentation.screens.inbox.InboxScreen
import id.startapp.presentation.shell.Brand
import id.startapp.presentation.shell.LocalBrand
import id.startapp.presentation.ui.components.feedback.LoadingScreen
import id.startapp.presentation.ui.layout.WindowWidthClass
import id.startapp.presentation.words.LocalWords

internal class TabItem(
    val config: MainComponent.Config,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val count: Long = 0,
    /** The words that read [count] out. */
    val countKey: String = "tabs.badge_count",
)

/** Keeps a message clear of the bottom bar. */
private val NOTICE_ABOVE_BAR = 80.dp

/** Above this the badge says only that there are more. */
private const val BADGE_MAX = 99

/**
 * @param badges what the product's tabs count, by tab id
 * @param unread the inbox's badge; null leaves the inbox out
 */
private fun tabItems(state: MainState, brand: Brand, badges: Map<String, Int>, unread: Long?): List<TabItem> =
    buildList {
        val home = brand.homeIcon
        add(TabItem(MainComponent.Config.Home, "home.title", home.icon, home.selected))
        state.tabs.forEach {
            val count = badges[it.id]?.toLong() ?: 0
            add(TabItem(MainComponent.Config.Product(it.id), it.label, it.icon, it.selectedIcon, count))
        }
        if (unread != null) {
            val icons = brand.inboxIcon
            val inbox = MainComponent.Config.Inbox
            add(TabItem(inbox, "inbox.title", icons.icon, icons.selected, unread, "inbox.unread_count"))
        }
        val account = brand.accountIcon
        add(TabItem(MainComponent.Config.Account, "account.title", account.icon, account.selected))
    }

/** The tabs stay on screen also over an opened record, which its tab keeps while another shows. */
@Composable
fun MainScreen(component: MainComponent) {
    val state by component.viewModel.state.collectAsState()
    val stack by component.stack.subscribeAsState()
    val isOnline by component.isOnline.collectAsState(initial = true)

    // Also before any tab: screens ask for the grants while they compose.
    if (state.isLoading) {
        LoadingScreen()
        return
    }
    val unread = component.inbox?.takeUnless { state.isGuest }?.let { inbox ->
        val inboxState by inbox.state.collectAsState()
        inboxState.unreadCount
    }
    val badges by component.badges.collectAsState()
    val items = tabItems(state, LocalBrand.current, badges, unread)
    val selected = stack.active.configuration
    val covers by component.covers.subscribeAsState()
    val isCovered = covers.active.configuration != MainComponent.Cover.None
    Box(Modifier.fillMaxSize()) {
        // Screen readers must not reach what a full screen hides.
        val hidden = if (isCovered) Modifier.clearAndSetSemantics {} else Modifier
        Tabs(component, items, selected, isOnline, hidden)
        Covers(component, isOnline)
        Notice(component, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Notice(component: MainComponent, modifier: Modifier) {
    val notice by component.notice.message.collectAsState()
    val host = remember { SnackbarHostState() }
    val words = LocalWords.current
    LaunchedEffect(notice) {
        notice?.let {
            host.showSnackbar(words(it))
            component.notice.shown()
        }
    }
    SnackbarHost(host, modifier.safeDrawingPadding().padding(bottom = NOTICE_ABOVE_BAR))
}

@Composable
private fun Tabs(
    component: MainComponent,
    items: List<TabItem>,
    selected: MainComponent.Config,
    isOnline: Boolean,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        // A window wider than a phone held upright has the tabs as a rail at the side.
        if (WindowWidthClass.of(maxWidth) != WindowWidthClass.Compact) {
            Row(Modifier.fillMaxSize()) {
                Rail(items, selected, component::select)
                val railSide = WindowInsets.safeDrawing.only(WindowInsetsSides.Start)
                Tab(component, isOnline, Modifier.weight(1f).consumeWindowInsets(railSide))
            }
        } else {
            Scaffold(
                bottomBar = { BottomBar(items, selected, component::select) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { padding ->
                Tab(component, isOnline, Modifier.padding(padding).consumeWindowInsets(padding))
            }
        }
    }
}

@Composable
private fun Tab(component: MainComponent, isOnline: Boolean, modifier: Modifier) {
    BelowOfflineBanner(isOnline, modifier) {
        Children(stack = component.stack) { created ->
            when (val child = created.instance) {
                is MainComponent.Child.Home -> HomeScreen(child.component)
                is MainComponent.Child.ProductHome -> child.content.Content()
                is MainComponent.Child.Product -> child.content.Content()
                is MainComponent.Child.Inbox -> InboxScreen(child.viewModel)
                is MainComponent.Child.Account -> AccountScreen(child.component, isOnline)
                MainComponent.Child.Removed -> Unit
            }
        }
    }
}

/** The full screens above the tabs; empty while there is none, which lets touches through. */
@Composable
private fun Covers(component: MainComponent, isOnline: Boolean) {
    Children(
        stack = component.covers,
        modifier = Modifier.fillMaxSize(),
        animation = backGestureAnimation(component.coverBackHandler, component::closeCover, stackAnimation(slide())),
    ) { created ->
        when (val child = created.instance) {
            MainComponent.CoverChild.None -> Unit
            is MainComponent.CoverChild.SignIn -> Surface(Modifier.fillMaxSize()) {
                AuthScreen(child.component)
            }
            is MainComponent.CoverChild.Screen -> Surface(Modifier.fillMaxSize()) {
                BelowOfflineBanner(isOnline) { child.content.Content() }
            }
        }
    }
}

@Composable
private fun BelowOfflineBanner(isOnline: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize()) {
        if (!isOnline) OfflineBanner()
        // The banner already keeps clear of the status bar.
        val below = if (isOnline) Modifier else Modifier.consumeWindowInsets(WindowInsets.statusBars)
        Box(Modifier.weight(1f).then(below)) { content() }
    }
}

@Composable
private fun OfflineBanner() {
    Text(
        text = LocalWords.current("main.offline"),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}
