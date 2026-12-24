package id.startapp.presentation.screens.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import id.startapp.presentation.ui.components.button.PrimaryButtonFullWidth
import id.startapp.presentation.ui.components.button.TertiaryButton
import id.startapp.presentation.words.LocalWords

/** What a guest sees on Account in place of the profile. */
@Composable
internal fun SignInCard(onSignIn: () -> Unit) {
    val words = LocalWords.current
    Card(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(words("account.guest_title"), style = MaterialTheme.typography.titleMedium)
            Text(words("account.guest_body"), style = MaterialTheme.typography.bodyMedium)
            PrimaryButtonFullWidth(text = words("login.title"), onClick = onSignIn)
        }
    }
}

@Composable
internal fun SignOutButton(enabled: Boolean, onSignOut: () -> Unit) {
    TertiaryButton(
        text = LocalWords.current("account.sign_out"),
        onClick = onSignOut,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    )
}
