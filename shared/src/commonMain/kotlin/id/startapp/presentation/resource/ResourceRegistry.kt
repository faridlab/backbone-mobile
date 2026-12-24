package id.startapp.presentation.resource

/** The resources an app offers, in the order they were registered. */
class ResourceRegistry {
    private val byName = LinkedHashMap<String, Resource<*, *>>()

    val all: List<Resource<*, *>> get() = byName.values.toList()

    fun register(resource: Resource<*, *>) {
        require(resource.name !in byName) { "Resource '${resource.name}' is already registered" }
        byName[resource.name] = resource
    }

    fun find(name: String): Resource<*, *>? = byName[name]
}
