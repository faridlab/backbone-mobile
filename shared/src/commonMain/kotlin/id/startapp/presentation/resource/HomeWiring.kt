package id.startapp.presentation.resource

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import id.startapp.core.auth.hasPermission
import id.startapp.presentation.screens.home.HomeEntry
import id.startapp.presentation.screens.home.HomeResources
import id.startapp.presentation.screens.home.ScreenContent

/** Lists every registered resource on Home and opens its list, detail and form screens. */
fun ResourceRegistry.toHomeResources(): HomeResources = HomeResources(
    entries = all.map { HomeEntry(id = it.name, title = it.title, permission = it.permissionFor("read")) },
    opener = { componentContext, resourceId, permissions, onClose, _ ->
        val component = find(resourceId)?.let { resource ->
            ResourceComponent(
                componentContext = componentContext,
                resource = resource,
                can = { hasPermission(permissions(), it) },
                onClose = onClose,
            )
        }
        object : ScreenContent {
            @Composable
            override fun Content() {
                // Null when the app was restored after an update that removed the resource.
                if (component != null) ResourceContent(component) else LaunchedEffect(Unit) { onClose() }
            }
        }
    },
)
