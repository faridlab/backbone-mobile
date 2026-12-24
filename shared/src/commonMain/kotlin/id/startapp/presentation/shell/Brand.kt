package id.startapp.presentation.shell

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import id.startapp.presentation.ui.theme.BackboneTheme
import id.startapp.presentation.ui.theme.BackboneTypography

/**
 * How an app looks. Every default is the skeleton's own look.
 *
 * @property name shown while the app starts and under About
 * @property logo drawn above the name while the app starts
 * @property lightColors replaces the skeleton's light colours
 * @property darkColors replaces the skeleton's dark colours
 * @property lightOnly keeps the app light whatever the device is set to, and takes the appearance
 * choice off Account
 * @property typography replaces the text styles. It is composable so that it can use bundled fonts
 * @property shapes replaces the corner shapes: `medium` rounds text fields and `extraLarge` sheets
 * and dialogs
 * @property buttonShape the shape of the skeleton's filled and outlined buttons; null keeps each
 * button's own
 * @property lightAction colours of the filled main buttons in the light theme; null draws them in the
 * colour scheme's primary, which also colours links and the focused field
 * @property darkAction the same in the dark theme
 */
@Suppress("LongParameterList") // Everything about the look, each with a default and passed by name.
class Brand(
    val name: String = "Backbone",
    val logo: (@Composable () -> Unit)? = null,
    val lightColors: ColorScheme? = null,
    val darkColors: ColorScheme? = null,
    val lightOnly: Boolean = false,
    val typography: @Composable () -> Typography = { BackboneTypography },
    val shapes: Shapes = Shapes(),
    val buttonShape: Shape? = null,
    val lightAction: ActionColors? = null,
    val darkAction: ActionColors? = null,
)

/** The colours of a filled main button. [content] has to read on [container]. */
data class ActionColors(val container: Color, val content: Color)

/** The brand of the running app, for the skeleton's own parts. */
internal val LocalBrand = staticCompositionLocalOf { Brand() }

/** The main buttons' colours in the theme that shows; null while the brand has none of its own. */
private val LocalAction = staticCompositionLocalOf<ActionColors?> { null }

/** The theme as [brand] has it. [dark] is what the person or the device asks for. */
@Composable
internal fun BrandTheme(brand: Brand, dark: Boolean, content: @Composable () -> Unit) {
    val isDark = dark && !brand.lightOnly
    BackboneTheme(
        darkTheme = isDark,
        lightColors = brand.lightColors,
        darkColors = brand.darkColors,
        typography = brand.typography(),
        shapes = brand.shapes,
    ) {
        CompositionLocalProvider(
            LocalBrand provides brand,
            LocalAction provides if (isDark) brand.darkAction else brand.lightAction,
            content = content,
        )
    }
}

@Composable
internal fun mainActionColors(): ActionColors =
    LocalAction.current ?: ActionColors(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)

@Composable
internal fun mainButtonColors(): ButtonColors {
    val action = mainActionColors()
    return ButtonDefaults.buttonColors(containerColor = action.container, contentColor = action.content)
}

/** The brand's button shape, or the button's own. */
@Composable
internal fun buttonShape(own: Shape): Shape = LocalBrand.current.buttonShape ?: own
