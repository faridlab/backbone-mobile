package id.startapp.presentation.screens.home

import androidx.compose.runtime.Composable
import com.arkivanov.decompose.ComponentContext
import id.startapp.presentation.navigation.AppNavigator

/**
 * One line of the Home list.
 *
 * @property id Passed to [ScreenOpener.open]
 * @property title A key of the words table, or the text itself
 * @property permission What the user needs to see the entry, such as `todo:read`
 */
data class HomeEntry(val id: String, val title: String, val permission: String)

/** The screens behind one Home entry or tab. */
interface ScreenContent {
    @Composable
    fun Content()
}

/** Builds the screens of a Home entry the user opened, or of a tab. */
fun interface ScreenOpener {

    /**
     * @param componentContext Lives as long as the screens are open; keeps view models across
     * configuration changes and receives the back button
     * @param id The id of the Home entry or tab being opened
     * @param permissions The user's grants, to read while composing; null when the service sends none
     * @param onClose Returns to where the screens were opened from: Home, Account for a settings item,
     * or whatever a full screen covered
     * @param navigator Opens full screens and selects tabs
     */
    fun open(
        componentContext: ComponentContext,
        id: String,
        permissions: () -> List<String>?,
        onClose: () -> Unit,
        navigator: AppNavigator,
    ): ScreenContent
}

/** What Home offers. With no [opener] the entries are listed but open nothing. */
class HomeResources(
    val entries: List<HomeEntry> = emptyList(),
    val opener: ScreenOpener? = null,
)
