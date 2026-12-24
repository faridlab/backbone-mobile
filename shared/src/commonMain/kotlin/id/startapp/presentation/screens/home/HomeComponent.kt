package id.startapp.presentation.screens.home

import com.arkivanov.decompose.ComponentContext
import com.arkivanov.decompose.router.slot.ChildSlot
import com.arkivanov.decompose.router.slot.SlotNavigation
import com.arkivanov.decompose.router.slot.activate
import com.arkivanov.decompose.router.slot.childSlot
import com.arkivanov.decompose.router.slot.dismiss
import com.arkivanov.decompose.value.Value
import id.startapp.presentation.navigation.AppNavigator
import id.startapp.presentation.screens.main.MainViewModel
import kotlinx.serialization.builtins.serializer

/** Home and, on top of it, the resource that is open. */
class HomeComponent(
    componentContext: ComponentContext,
    val viewModel: MainViewModel,
    private val resources: HomeResources,
    private val navigator: AppNavigator,
) : ComponentContext by componentContext {

    private val navigation = SlotNavigation<String>()

    /** Empty while the list is showing. The configuration is the resource id. */
    val openResource: Value<ChildSlot<String, ScreenContent>> = childSlot(
        source = navigation,
        serializer = String.serializer(),
        handleBackButton = true,
    ) { resourceId, childContext ->
        checkNotNull(resources.opener).open(
            componentContext = childContext,
            id = resourceId,
            permissions = { viewModel.currentState.permissions },
            onClose = ::close,
            navigator = navigator,
        )
    }

    fun open(resourceId: String) {
        if (resources.opener != null) navigation.activate(resourceId)
    }

    fun close() {
        navigation.dismiss()
    }
}
