package id.startapp.presentation.screens.account

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.startapp.domain.auth.entity.User
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.ui.components.navigation.BackboneTopBar
import id.startapp.presentation.words.LocalWords

@Composable
fun AccountScreen(component: AccountComponent) {
    val main by component.main.state.collectAsState()
    val state by component.viewModel.state.collectAsState()
    val words = LocalWords.current
    Scaffold(topBar = { BackboneTopBar(title = words("account.title")) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            main.user?.let { Profile(it) }
            // Profile rows and settings go here, above signing out.
            TertiaryButton(
                text = words("account.sign_out"),
                onClick = { component.viewModel.onIntent(AccountIntent.SignOut) },
                enabled = !state.isSigningOut,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
    }
    state.unsentChanges?.let { UnsentChangesDialog(it, component.viewModel::onIntent) }
}

@Composable
private fun Profile(user: User) {
    ListItem(headlineContent = { Text(user.displayName) }, supportingContent = { Text(user.email) })
    HorizontalDivider()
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
