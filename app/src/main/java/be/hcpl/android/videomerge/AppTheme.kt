package be.hcpl.android.videomerge

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal val lightAppColorScheme = lightColorScheme(
    primary = Color(0xFF176B58),
    secondary = Color(0xFF49655D),
)

internal val darkAppColorScheme = darkColorScheme(
    primary = Color(0xFF91D8BD),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF00513F),
    onPrimaryContainer = Color(0xFFAEEFD4),
    secondary = Color(0xFFB0CCC0),
    onSecondary = Color(0xFF1C352C),
    secondaryContainer = Color(0xFF334B41),
    onSecondaryContainer = Color(0xFFCCE9DC),
)

@Composable
internal fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkAppColorScheme else lightAppColorScheme,
        content = content,
    )
}
