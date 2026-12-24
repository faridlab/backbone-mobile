package id.startapp.presentation.screens.home

import androidx.compose.runtime.Composable
import com.arkivanov.decompose.ComponentContext

/**
 * One line of the Home list.
 *
 * @property id Passed to [ResourceOpener.open]
 * @property title A key of the words table, or the text itself
 * @property permission What the user needs to see the entry, such as `todo:read`
 */
data class HomeEntry(val id: String, val title: String, val permission: String)

/** The screens of one opened resource. */
interface ResourceContent {
    @Composable
    fun Content()
}

/** Builds the screens of a resource the user opened from Home. */
fun interface ResourceOpener {

    /**
     * @param componentContext Lives as long as the resource is open; keeps view models across
     * configuration changes and receives the back button
     * @param permissions The user's grants, to read while composing; null when the service sends none
     * @param onClose Returns to Home
     */
    fun open(
        componentContext: ComponentContext,
        resourceId: String,
        permissions: () -> List<String>?,
        onClose: () -> Unit,
    ): ResourceContent
}

/** What Home offers. With no [opener] the entries are listed but open nothing. */
class HomeResources(
    val entries: List<HomeEntry> = emptyList(),
    val opener: ResourceOpener? = null,
)
