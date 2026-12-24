package id.startapp.presentation.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.extensions.compose.subscribeAsState
import id.startapp.presentation.shell.OnboardingPage
import id.startapp.presentation.shell.buttonShape
import id.startapp.presentation.shell.mainButtonColors
import id.startapp.presentation.words.LocalWords

/** On a wide screen the text and the button stay this narrow, in the middle. */
private val CONTENT_WIDTH = 480.dp

/** The intro pages: swipe or press Next, with Skip and the buttons always in reach. */
@Composable
fun OnboardingScreen(component: OnboardingComponent) {
    val pages = component.pages
    val page by component.page.subscribeAsState()
    val pager = rememberPagerState(initialPage = page) { pages.size }
    // The component says which page shows; a swipe tells it once the pager has settled.
    LaunchedEffect(page) { if (pager.currentPage != page) pager.animateScrollToPage(page) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect(component::show) }

    val words = LocalWords.current
    val isLast = page >= pages.lastIndex
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Keeps its height on the last page, so that the pages do not move.
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) {
            if (!isLast) TextButton(onClick = component.finish) { Text(words("onboarding.skip")) }
        }
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { Page(pages[it]) }
        Dots(page, pages.size)
        Button(
            onClick = { if (isLast) component.finish() else component.show(page + 1) },
            modifier = Modifier.widthIn(max = CONTENT_WIDTH).fillMaxWidth(),
            colors = mainButtonColors(),
            shape = buttonShape(ButtonDefaults.shape),
        ) {
            Text(words(if (isLast) "onboarding.start" else "onboarding.next"))
        }
    }
}

/** Scrolls when large text or a small screen leaves it too little room. */
@Composable
private fun Page(page: OnboardingPage) {
    val words = LocalWords.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            page.picture?.invoke()
            Text(
                text = words(page.title),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = CONTENT_WIDTH).semantics { heading() },
            )
            Text(
                text = words(page.body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = CONTENT_WIDTH),
            )
        }
    }
}

/** The shown page is the longer dot; a screen reader hears its number. */
@Composable
private fun Dots(page: Int, total: Int) {
    val position = LocalWords.current("onboarding.page", mapOf("page" to page + 1, "total" to total))
    Row(
        modifier = Modifier.padding(16.dp).semantics {
            contentDescription = position
            liveRegion = LiveRegionMode.Polite
        },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(total) { index ->
            val isShown = index == page
            val color = if (isShown) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
            Box(Modifier.size(height = 8.dp, width = if (isShown) 24.dp else 8.dp).clip(CircleShape).background(color))
        }
    }
}
