package ai.driveguard.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameLightingTest {
    private fun measure(vararg levels: Int): FrameLighting {
        val width = levels.size * 4
        val pixels = IntArray(width * 4) { levels[(it % width) / 4] * 0x010101 }
        return measureLighting(pixels, width, 4)
    }

    @Test fun distinguishesLowLightFromDarkUniformFrames() {
        assertEquals(FrameLighting(Visibility.LOW_LIGHT, LightingReason.LOW_LIGHT), measure(20, 60))
        assertEquals(FrameLighting(Visibility.LIMITED, LightingReason.LOW_CONTRAST), measure(20, 21))
    }

    @Test fun recognizesMixedClippingAndOverexposure() {
        assertEquals(FrameLighting(Visibility.LIMITED, LightingReason.MIXED_CLIPPING), measure(0, 0, 255, 100))
        assertEquals(FrameLighting(Visibility.LIMITED, LightingReason.OVEREXPOSED), measure(250, 255))
        assertEquals(FrameLighting(Visibility.NORMAL, LightingReason.NONE), measure(45, 100))
    }

    @Test fun gammaMapsBlackAndWhiteToThemselves() {
        assertEquals(0.toByte(), Preprocessing.GAMMA.channel(0))
        assertEquals(255.toByte(), Preprocessing.GAMMA.channel(255))
        assertEquals(54.toByte(), Preprocessing.GAMMA.channel(28))
        assertEquals(28.toByte(), Preprocessing.RAW.channel(28))
    }
}
