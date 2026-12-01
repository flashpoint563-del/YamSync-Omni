package io.github.audiz.ui

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FluidAccentGridTest {

    @Test
    fun injectsVividRedFocalAccentIntoPredominantlyBlueSkyGrid() {
        val skyBlue = Color(0xFF3E73B5)
        val deepBlue = Color(0xFF3464A2)
        val baseGrid = List(9) { idx -> if (idx % 2 == 0) skyBlue else deepBlue }
        val vividRed = Color(0xFFE02424)
        val baseColor = Color(0xFF0E0E13)

        val result = buildFluidMeshGrid(
            baseGrid = baseGrid,
            fluidAccents = listOf(skyBlue, vividRed),
            baseColor = baseColor,
            isDark = true
        )

        assertEquals(9, result.size)
        val redSlots = result.count { it.red > 0.70f && it.blue < 0.30f }
        val blueSlots = result.count { it.blue > 0.55f && it.red < 0.45f }

        assertEquals(2, redSlots, "Expected 2 focal red slots so red ribbons appear in fluid paint")
        assertEquals(7, blueSlots, "Expected 7 blue slots so blue remains predominant")
        assertTrue(result[4].red > 0.70f, "Expected center slot 4 to receive red accent")
        assertTrue(result[3].red > 0.70f, "Expected mid-left slot 3 to receive red accent")
    }

    @Test
    fun injectsMultipleAccentsIntoDarkBackgroundViaNeutralSlotsWithoutOverwritingSaturatedOnes() {
        val darkBg = Color(0xFF0B0D14)
        val blueTint = Color(0xFF2858B8)
        val baseGrid = listOf(
            darkBg, darkBg, darkBg,
            darkBg, blueTint, darkBg,
            darkBg, darkBg, darkBg
        )
        val neonPink = Color(0xFFE82B8A)
        val neonGreen = Color(0xFF22D366)
        val baseColor = Color(0xFF0E0E13)

        val result = buildFluidMeshGrid(
            baseGrid = baseGrid,
            fluidAccents = listOf(neonPink, neonGreen),
            baseColor = baseColor,
            isDark = true
        )

        assertEquals(9, result.size)
        assertTrue(result.any { it.red > 0.75f && it.blue > 0.40f }, "Expected pink accent injected")
        assertTrue(result.any { it.green > 0.70f && it.red < 0.30f }, "Expected green accent injected")
        assertTrue(result[4].blue > 0.50f, "Expected existing saturated blue slot 4 to be preserved")
    }

    @Test
    fun keepsGridUnchangedWhenAllAccentsAlreadyExistInGrid() {
        val skyBlue = Color(0xFF3E73B5)
        val red = Color(0xFFE02424)
        val baseGrid = listOf(
            skyBlue, skyBlue, skyBlue,
            red, red, skyBlue,
            red, skyBlue, skyBlue
        )

        val result = buildFluidMeshGrid(
            baseGrid = baseGrid,
            fluidAccents = listOf(skyBlue, red),
            baseColor = Color(0xFF0E0E13),
            isDark = true
        )

        assertEquals(baseGrid, result)
    }
}
