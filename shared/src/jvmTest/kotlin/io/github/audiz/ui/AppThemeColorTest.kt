package io.github.audiz.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AppThemeColorTest {

    @Test
    fun legacyNoneAndEmptyKeysResolveToMulticolor() {
        assertEquals(AppAccentColor.MULTICOLOR, AppAccentColor.fromKey(""))
        assertEquals(AppAccentColor.MULTICOLOR, AppAccentColor.fromKey("none"))
        assertEquals(AppAccentColor.MULTICOLOR, AppAccentColor.fromKey("off"))
        assertEquals(AppAccentColor.MULTICOLOR, AppAccentColor.fromKey("disabled"))
        assertEquals(AppAccentColor.MULTICOLOR, AppAccentColor.fromKey("multicolor"))
        assertEquals(AppAccentColor.CRIMSON, AppAccentColor.fromKey("crimson"))
        assertEquals(AppAccentColor.CORAL, AppAccentColor.fromKey("ruby"))
    }

    @Test
    fun selectableSwatchesExcludeMulticolorDefault() {
        assertFalse(AppAccentColor.MULTICOLOR in AppAccentColor.selectableSwatches)
        assertTrue(AppAccentColor.CRIMSON in AppAccentColor.selectableSwatches)
    }

    @Test
    fun multicolorPaletteProvidesDistinctSemanticAccentsWhileSingleAccentUnifiesThem() {
        val multi = buildLiquidAccentPalette(isDark = true, accent = AppAccentColor.MULTICOLOR)
        assertTrue(multi.isMulticolor)
        assertNotEquals(multi.favoriteAccent, multi.offlineAccent)
        assertNotEquals(multi.offlineAccent, multi.libraryAccent)
        assertNotEquals(multi.libraryAccent, multi.historyAccent)
        assertNotEquals(multi.historyAccent, multi.syncAccent)

        val emerald = buildLiquidAccentPalette(isDark = true, accent = AppAccentColor.EMERALD)
        assertFalse(emerald.isMulticolor)
        assertEquals(emerald.primary, emerald.favoriteAccent)
        assertEquals(emerald.primary, emerald.offlineAccent)
        assertEquals(emerald.primary, emerald.libraryAccent)
        assertEquals(emerald.primary, emerald.historyAccent)
        assertEquals(emerald.primary, emerald.syncAccent)
    }
}
