package id.startapp.presentation.resource

import androidx.compose.runtime.Composable
import id.startapp.core.auth.hasPermission
import id.startapp.presentation.screens.home.HomeEntry
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ResourceContent as OpenedContent

/** Lists every registered resource on Home and opens its list, detail and form screens. */
fun ResourceRegistry.toHomeResources(): HomeResources = HomeResources(
    entries = all.map { HomeEntry(id = it.name, title = it.title, permission = it.permissionFor("read")) },
    opener = { componentContext, resourceId, permissions, onClose ->
        val component = ResourceComponent(
            componentContext = componentContext,
            resource = checkNotNull(find(resourceId)) { "No resource is registered as '$resourceId'" },
            can = { hasPermission(permissions(), it) },
            onClose = onClose,
        )
        object : OpenedContent {
            @Composable
            override fun Content() = ResourceContent(component)
        }
    },
)
