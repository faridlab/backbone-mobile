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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.extensions.compose.stack.Children
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import id.startapp.presentation.screens.account.AccountScreen
import id.startapp.presentation.screens.home.HomeScreen
import id.startapp.presentation.ui.components.feedback.LoadingScreen
import id.startapp.presentation.words.LocalWords

/** From this width the tabs are a rail at the side instead of a bar at the bottom. */
private val RAIL_MIN_WIDTH = 600.dp

private class TabItem(val config: MainComponent.Config, val label: String, val icon: ImageVector)

private fun tabItems(state: MainState): List<TabItem> =
    listOf(TabItem(MainComponent.Config.Home, "home.title", Icons.Default.Home)) +
        state.tabs.map { TabItem(MainComponent.Config.Product(it.id), it.label, it.icon) } +
        TabItem(MainComponent.Config.Account, "account.title", Icons.Default.Person)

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
    val items = tabItems(state)
    val selected = stack.active.configuration
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= RAIL_MIN_WIDTH) {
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
    Column(modifier.fillMaxSize()) {
        if (!isOnline) OfflineBanner()
        // The banner already keeps clear of the status bar.
        val below = if (isOnline) Modifier else Modifier.consumeWindowInsets(WindowInsets.statusBars)
        Box(Modifier.weight(1f).then(below)) {
            Children(stack = component.stack) { created ->
                when (val child = created.instance) {
                    is MainComponent.Child.Home -> HomeScreen(child.component)
                    is MainComponent.Child.Product -> child.content.Content()
                    is MainComponent.Child.Account -> AccountScreen(child.component, isOnline)
                    MainComponent.Child.Removed -> Unit
                }
            }
        }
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

// The label names each item for screen readers, so the icon carries no description of its own.
@Composable
private fun BottomBar(items: List<TabItem>, selected: MainComponent.Config, onSelect: (MainComponent.Config) -> Unit) {
    val words = LocalWords.current
    NavigationBar {
        items.forEach { item ->
            NavigationBarItem(
                selected = item.config == selected,
                onClick = { onSelect(item.config) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(words(item.label)) },
            )
        }
    }
}

@Composable
private fun Rail(items: List<TabItem>, selected: MainComponent.Config, onSelect: (MainComponent.Config) -> Unit) {
    val words = LocalWords.current
    NavigationRail {
        items.forEach { item ->
            NavigationRailItem(
                selected = item.config == selected,
                onClick = { onSelect(item.config) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(words(item.label)) },
            )
        }
    }
}
