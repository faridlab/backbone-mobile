package id.startapp.core.auth

/**
 * Whether the granted permissions cover [required], written `resource:action`.
 *
 * This only decides what the app shows. The backend checks every request itself.
 *
 * - [granted] is null: the service sent no list, so nothing is hidden.
 * - [granted] is empty: the service says the caller may do nothing that is gated.
 *
 * A grant may be wildcarded the way the backend issues them: `*` or `*:*` covers everything,
 * `resource:*` every action on one resource, `*:action` one action on every resource.
 */
fun hasPermission(granted: List<String>?, required: String): Boolean {
    if (granted == null || required in granted) return true
    val wanted = required.split(":")
    return granted.any { grant -> covers(grant, wanted[0], wanted.getOrNull(1)) }
}

private fun covers(grant: String, resource: String, action: String?): Boolean {
    if (grant == "*" || grant == "*:*") return true
    val parts = grant.split(":")
    val grantedAction = parts.getOrNull(1)
    return (parts[0] == "*" || parts[0] == resource) && (grantedAction == "*" || grantedAction == action)
}
