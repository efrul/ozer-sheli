package io.github.efrul.ozersheli.designsystem.component

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The wave of [WavyProgress] travels only for running work, and never when motion is reduced. A wave that never
 * stopped kept the appearance screen from ever going idle on an emulator with animations off, so UI automation could
 * not go past it. The rule is tested here directly; ListCardMotionTest in the app checks the drawn result.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class WavyProgressTest {
    @Test
    fun `running work travels at the default speed`() {
        val speed = waveSpeed(moving = true, reducedMotion = false)

        assertEquals(WavyProgressIndicatorDefaults.LinearDeterminateWavelength, speed)
    }

    @Test
    fun `reduced motion stops the wave`() {
        assertEquals(0.dp, waveSpeed(moving = true, reducedMotion = true))
    }

    @Test
    fun `a stored value never moves`() {
        assertEquals(0.dp, waveSpeed(moving = false, reducedMotion = false))
        assertEquals(0.dp, waveSpeed(moving = false, reducedMotion = true))
    }
}
