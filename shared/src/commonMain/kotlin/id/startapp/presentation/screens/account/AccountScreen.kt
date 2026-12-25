package id.startapp.presentation.screens.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.arkivanov.decompose.extensions.compose.stack.Children
import id.startapp.domain.auth.entity.User
import id.startapp.presentation.appearance.ThemeMode
import id.startapp.presentation.navigation.backGestureAnimation
import id.startapp.presentation.shell.AboutLink
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.util.DateFormatUtils
import id.startapp.presentation.words.Language
import id.startapp.presentation.words.LocalWords
import kotlinx.datetime.Instant

/** The widest the list gets, as on the sign-in screens. */
private val CONTENT_MAX_WIDTH = 420.dp

/** @param isOnline whether a sync can reach the server now */
@Composable
fun AccountScreen(component: AccountComponent, isOnline: Boolean) {
    val state by component.viewModel.state.collectAsState()
    Children(
        stack = component.stack,
        animation = backGestureAnimation(component.backHandler, component::close),
    ) { created ->
        when (val child = created.instance) {
            AccountComponent.Child.Overview -> Overview(component, isOnline)
            is AccountComponent.Child.Custom -> child.content.Content()
            is AccountComponent.Child.Section -> child.content.Content()
            is AccountComponent.Child.ChangePassword -> ChangePasswordScreen(child.viewModel, component::close)
            is AccountComponent.Child.TwoFactor -> TwoFactorScreen(child.viewModel, component::close)
            AccountComponent.Child.Removed -> Unit
        }
    }
    // Here, so that a product's content asks the same questions as the overview.
    state.unsentChanges?.let { UnsentChangesDialog(it, component.viewModel::onIntent) }
    if (state.isConfirmingSignOut) SignOutDialog(component.viewModel::onIntent)
    if (state.isConfirmingEverywhere) EverywhereDialog(component.viewModel::onIntent)
}

@Composable
private fun Overview(component: AccountComponent, isOnline: Boolean) {
    val main by component.main.state.collectAsState()
    val state by component.viewModel.state.collectAsState()
    val words = LocalWords.current
    val shell = component.dependencies.shell
    Scaffold(topBar = { BackboneTopBar(title = words("account.title")) }) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.widthIn(max = CONTENT_MAX_WIDTH).fillMaxWidth()) {
                if (main.isGuest) {
                    SignInCard(component::signIn)
                } else {
                    Profile(component, main.user)
                    Security(component, state)
                }
                if (shell.account.showAppearance && !shell.brand.lightOnly) AppearanceChoice(component)
                if (shell.account.showLanguage) LanguageChoice(component)
                if (!main.isGuest && shell.account.showSync) Sync(component.sync, isOnline)
                main.settings.forEach { section ->
                    Heading(words(section.title))
                    section.items.forEach { item -> Row(words(item.label), onClick = { component.open(item.id) }) }
                }
                About(shell.brand.name, component.dependencies.version, shell.account.aboutLinks)
                if (!main.isGuest) {
                    SignOutButton(enabled = !state.isSigningOut) {
                        component.viewModel.onIntent(AccountIntent.SignOut)
                    }
                }
            }
        }
    }
}

@Composable
private fun Security(component: AccountComponent, state: AccountState) {
    val words = LocalWords.current
    Heading(words("security.title"))
    Row(words("security.password.title"), onClick = component::openChangePassword)
    if (component.offersTwoFactor) Row(words("two_factor.title"), onClick = component::openTwoFactor)
    if (component.dependencies.shell.account.showSignOutEverywhere) {
        Row(
            words("security.sign_out_everywhere"),
            onClick = { component.viewModel.onIntent(AccountIntent.SignOutEverywhere) }
                .takeUnless { state.isSigningOut },
        )
    }
    if (state.everywhereFailed) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(words("security.everywhere_failed"), isProblem = true)
        }
    }
}

@Composable
private fun SignOutDialog(onIntent: (AccountIntent) -> Unit) {
    val words = LocalWords.current
    AlertDialog(
        onDismissRequest = { onIntent(AccountIntent.CancelSignOut) },
        title = { Text(words("account.sign_out_title")) },
        text = { Text(words("account.sign_out_body")) },
        confirmButton = {
            TertiaryButton(text = words("account.sign_out"), onClick = { onIntent(AccountIntent.ConfirmSignOut) })
        },
        dismissButton = {
            TertiaryButton(text = words("common.cancel"), onClick = { onIntent(AccountIntent.CancelSignOut) })
        },
    )
}

@Composable
private fun EverywhereDialog(onIntent: (AccountIntent) -> Unit) {
    val words = LocalWords.current
    AlertDialog(
        onDismissRequest = { onIntent(AccountIntent.CancelSignOut) },
        title = { Text(words("security.everywhere_title")) },
        text = { Text(words("security.everywhere_body")) },
        confirmButton = {
            TertiaryButton(
                text = words("security.sign_out_everywhere"),
                onClick = { onIntent(AccountIntent.ConfirmEverywhere) },
            )
        },
        dismissButton = {
            TertiaryButton(text = words("common.cancel"), onClick = { onIntent(AccountIntent.CancelSignOut) })
        },
    )
}

/** The service may offer no profile route; then there is nothing to say about who is signed in. */
@Composable
private fun Profile(component: AccountComponent, user: User?) {
    val words = LocalWords.current
    if (user == null) {
        Row(words("account.signed_in"), supporting = words("account.profile_unavailable"))
    } else {
        Row(user.displayName, supporting = user.email)
        component.profileRows(user).forEach { row -> Row(words(row.label), supporting = row.value) }
    }
    HorizontalDivider()
}

@Composable
private fun AppearanceChoice(component: AccountComponent) {
    val words = LocalWords.current
    val chosen by component.dependencies.appearance.choice.collectAsState()
    Heading(words("settings.appearance"))
    Column(Modifier.selectableGroup()) {
        ThemeMode.entries.forEach { mode ->
            Option(words("settings.appearance.${mode.code}"), selected = mode == chosen) {
                component.chooseAppearance(mode)
            }
        }
    }
}

@Composable
private fun LanguageChoice(component: AccountComponent) {
    val words = LocalWords.current
    val chosen by component.dependencies.words.choice.collectAsState()
    Heading(words("settings.language"))
    Column(Modifier.selectableGroup()) {
        Option(words("settings.language.system"), selected = chosen == null) { component.chooseLanguage(null) }
        Language.entries.forEach { language ->
            Option(words("settings.language.${language.code}"), selected = language == chosen) {
                component.chooseLanguage(language)
            }
        }
    }
}

@Composable
private fun Sync(viewModel: SyncViewModel, isOnline: Boolean) {
    val words = LocalWords.current
    val status by viewModel.state.collectAsState()
    Heading(words("settings.sync"))
    Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(words("settings.sync.waiting", mapOf("number" to status.waiting)))
        if (status.failed > 0) Row(words("settings.sync.failed", mapOf("number" to status.failed)), isProblem = true)
        if (status.conflicts > 0) {
            Row(words("settings.sync.conflicts", mapOf("number" to status.conflicts)), isProblem = true)
        }
        status.lastSuccessAt?.let {
            val time = DateFormatUtils.formatDateTime(Instant.fromEpochMilliseconds(it))
            Row(words("settings.sync.last", mapOf("time" to time)))
        }
        if (!isOnline) Row(words("settings.sync.offline"))
    }
    val canSync = isOnline && !status.isSyncing
    TertiaryButton(
        text = words(if (status.isSyncing) "settings.sync.running" else "settings.sync.now"),
        onClick = { viewModel.onIntent(SyncIntent.SyncNow) },
        enabled = canSync,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    if (status.failed > 0) {
        TertiaryButton(
            text = words("common.try_again"),
            onClick = { viewModel.onIntent(SyncIntent.RetryFailed) },
            enabled = canSync,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun About(appName: String, version: String, links: List<AboutLink>) {
    val words = LocalWords.current
    val uriHandler = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    Heading(words("settings.about"))
    Row(appName, supporting = words("settings.about.version", mapOf("version" to version)))
    links.forEach { link ->
        Row(
            words(link.label),
            onClick = {
                // Android refuses an address that no installed app can open.
                failed = runCatching { uriHandler.openUri(link.url) }.isFailure
            },
        )
    }
    if (failed) Row(words("settings.about.link_failed"), isProblem = true)
}

@Composable
private fun Heading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
private fun Row(text: String, supporting: String? = null, isProblem: Boolean = false, onClick: (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(text) },
        // An icon rather than red text, which is too faint on a light background. The words say
        // what is wrong, so the icon needs no description.
        leadingContent = if (isProblem) {
            { Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) }
        } else {
            null
        },
        supportingContent = supporting?.let { { Text(it) } },
        modifier = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun Option(text: String, selected: Boolean, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(text) },
        // The row is what is selected, so that a screen reader meets one control with a name.
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
    )
}

@Composable
private fun UnsentChangesDialog(count: Long, onIntent: (AccountIntent) -> Unit) {
    val words = LocalWords.current
    AlertDialog(
        onDismissRequest = { onIntent(AccountIntent.CancelSignOut) },
        title = { Text(words("account.unsent_title")) },
        text = { Text(words("account.unsent_body", mapOf("count" to count))) },
        confirmButton = {
            TertiaryButton(text = words("account.sign_out"), onClick = { onIntent(AccountIntent.ConfirmSignOut) })
        },
        dismissButton = {
            TertiaryButton(text = words("common.cancel"), onClick = { onIntent(AccountIntent.CancelSignOut) })
        },
    )
}
