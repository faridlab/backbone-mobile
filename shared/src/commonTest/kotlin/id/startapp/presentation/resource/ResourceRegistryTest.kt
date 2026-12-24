package id.startapp.presentation.resource

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ResourceRegistryTest {

    @Test
    fun `resources are listed in order and a name is taken once`() {
        val registry = ResourceRegistry()
        val notes = noteResource(NoteRepository())
        registry.register(notes)
        registry.register(notes.copy(name = "other"))

        assertEquals(listOf("note", "other"), registry.all.map { it.name })
        assertEquals("Notes", registry.find("note")?.title)
        assertEquals("note:read", notes.permissionFor("read"))
        assertFailsWith<IllegalArgumentException> { registry.register(notes) }
    }
}
