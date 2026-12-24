package id.startapp.presentation.shell

import androidx.compose.material3.Shapes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class BrandTest {

    @Test
    fun `a brand that sets nothing leaves the skeleton's look`() {
        val brand = Brand()

        assertFalse(brand.lightOnly)
        assertNull(brand.lightColors)
        assertNull(brand.darkColors)
        assertNull(brand.lightAction)
        assertNull(brand.darkAction)
        assertNull(brand.buttonShape)
        assertEquals(Shapes(), brand.shapes)
    }
}
