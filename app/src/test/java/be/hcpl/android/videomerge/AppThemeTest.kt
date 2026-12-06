package be.hcpl.android.videomerge

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemeTest {
    @Test
    fun darkThemeHasReadableForegrounds() {
        fun contrast(first: Color, second: Color): Float {
            val firstLuminance = first.luminance()
            val secondLuminance = second.luminance()
            return (maxOf(firstLuminance, secondLuminance) + 0.05f) /
                (minOf(firstLuminance, secondLuminance) + 0.05f)
        }

        assertTrue(contrast(darkAppColorScheme.onSurface, darkAppColorScheme.surface) >= 4.5f)
        assertTrue(contrast(darkAppColorScheme.onSurfaceVariant, darkAppColorScheme.surfaceVariant) >= 4.5f)
        assertTrue(contrast(darkAppColorScheme.onPrimary, darkAppColorScheme.primary) >= 4.5f)
        assertTrue(contrast(darkAppColorScheme.onPrimaryContainer, darkAppColorScheme.primaryContainer) >= 4.5f)
        assertTrue(contrast(darkAppColorScheme.onSecondary, darkAppColorScheme.secondary) >= 4.5f)
    }

    @Test
    fun palettesUseAppropriateSurfaceBrightness() {
        assertTrue(darkAppColorScheme.surface.luminance() < lightAppColorScheme.surface.luminance())
    }
}
