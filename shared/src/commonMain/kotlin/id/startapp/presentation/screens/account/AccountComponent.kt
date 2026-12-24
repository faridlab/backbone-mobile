package id.startapp.presentation.screens.account

import com.arkivanov.decompose.ComponentContext
import id.startapp.presentation.screens.main.MainViewModel

/**
 * The Account tab. [main] holds who is signed in. [viewModel] signs out; Main owns it, so that a
 * sign-out is finished also when the tab is no longer showing.
 */
class AccountComponent(
    componentContext: ComponentContext,
    val main: MainViewModel,
    val viewModel: AccountViewModel,
) : ComponentContext by componentContext
