package id.startapp.presentation.resource

import id.startapp.core.service.BaseCrudService
import id.startapp.core.viewmodel.ResourceForm

/** A record as one row of a list. A [status] that is a key of the words table is translated. */
data class ListLine(val title: String, val subtitle: String? = null, val status: String? = null)

/**
 * One labelled value of a record's detail screen.
 *
 * @property label a key of the words table, or the text itself
 * @property isWord the [value] is a key of the words table too, not the record's own data
 */
data class DetailRow(val label: String, val value: String, val isWord: Boolean = false)

/**
 * Everything the list, detail and form screens need to know about one kind of record.
 *
 * @property name unique among registered resources
 * @property title shown in the list's top bar: a key of the words table, or the text itself
 * @property service also holds the use cases the list and detail read through
 * @property form null for a record that cannot be created or edited in the app
 * @property permission the resource part of its `resource:action` permissions
 * @property searchFilter the filter a search text is sent as, such as `name[contain]`; null for no search
 */
data class Resource<E : Any, F : Any>(
    val name: String,
    val title: String,
    val service: BaseCrudService<E, *, F>,
    val id: (E) -> String,
    val line: (E) -> ListLine,
    val rows: (E) -> List<DetailRow>,
    val form: ResourceForm<E, F>? = null,
    val permission: String = name,
    val searchFilter: String? = null,
) {
    /** The permission string for [action]: `read`, `create`, `update` or `delete`. */
    fun permissionFor(action: String): String = "$permission:$action"
}
