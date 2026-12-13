package com.example.littlestar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.core.design.theme.MoonlightScheme
import com.example.littlestar.core.design.theme.NightSkyScheme
import com.example.littlestar.core.design.theme.Sky
import com.example.littlestar.domain.model.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NightSkyThemeTest {
    @Test fun defaultAndExistingPreferences() {
        assertEquals(AppTheme.DARK, AppTheme.fromStored(null))
        assertEquals(AppTheme.DARK, AppTheme.fromStored("unknown"))
        AppTheme.entries.forEach { assertEquals(it, AppTheme.fromStored(it.name)) }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(context.getColor(R.color.sky_night), NightSkyScheme.background.toArgb())
        assertEquals(context.getColor(R.color.sky_gold), NightSkyScheme.tertiary.toArgb())
    }

    @Test fun readableTextAndActions() {
        fun contrast(text: Color, fill: Color) {
            val a = text.luminance()
            val b = fill.luminance()
            val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
            check(ratio >= 4.5f) { "$text on $fill has contrast $ratio" }
        }
        for (colors in listOf(NightSkyScheme, MoonlightScheme)) with(colors) {
            for (fill in listOf(background, surface, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest)) {
                for (text in listOf(onSurface, onSurfaceVariant, primary, tertiary, error)) contrast(text, fill)
            }
            contrast(onPrimary, primary)
            contrast(onPrimaryContainer, primaryContainer)
            contrast(tertiary, primaryContainer)
            contrast(onSecondaryContainer, secondaryContainer)
            contrast(onTertiaryContainer, tertiaryContainer)
            contrast(onErrorContainer, errorContainer)
            contrast(inverseOnSurface, inverseSurface)
        }
        contrast(Sky.DeepBlue, Sky.Frost)
    }
}
