package ai.driveguard.core

import org.junit.Assert.*
import org.junit.Test

class PerceptionTest {
    private fun car(x: Float = 0.48f, top: Float = 0.65f) =
        Detection(RoadClass.CAR, 0.9f, Box(x - 0.10f, top, x + 0.10f, 0.9f))

    @Test fun boxesAreClippedAndInvalidGeometryIsRejected() {
        assertEquals(Box(0f, 0.5f, 1f, 0.8f), Box.fromModel(0.5f, -0.1f, 0.8f, 1.2f))
        assertNull(Box.fromModel(0.5f, 0.4f, 0.2f, 0.8f))
        assertNull(Box.fromModel(Float.NaN, 0f, 1f, 1f))
    }

    @Test fun idsPersistAndSameFrameDoesNotAdvanceTrackHistory() {
        val engine = Perception()
        val id = engine.process(0, listOf(car()), Visibility.NORMAL, true).tracks.single().id
        val second = engine.process(200_000, listOf(car()), Visibility.NORMAL, true).tracks.single()
        val repeat = engine.process(200_000, listOf(car()), Visibility.NORMAL, true).tracks.single()
        assertEquals(id, second.id)
        assertEquals(2, repeat.hits)
        assertNotEquals(id, engine.process(1_000_000, listOf(car()), Visibility.NORMAL, true).tracks.single().id)
    }

    @Test fun simultaneousObjectsNeverShareAnId() {
        val engine = Perception()
        engine.process(0, listOf(car()), Visibility.NORMAL, true)
        val tracks = engine.process(200_000, listOf(car(), car(0.50f)), Visibility.NORMAL, true).tracks
        assertEquals(2, tracks.map { it.id }.distinct().size)
    }

    @Test fun lateralMotionCreatesReplayCandidateOnlyWhenEnabled() {
        val engine = Perception()
        engine.process(0, listOf(car(0.22f)), Visibility.NORMAL, true)
        engine.process(250_000, listOf(car(0.26f)), Visibility.NORMAL, true)
        val detected = engine.process(500_000, listOf(car(0.30f)), Visibility.NORMAL, true)
        assertEquals(Cue.LATERAL_ENTRY, detected.candidates.single().type)
        val disabled = engine.process(500_000, listOf(car(0.30f)), Visibility.NORMAL, false)
        assertTrue(disabled.candidates.isEmpty())
        assertTrue(engine.process(500_000, listOf(car(0.30f)), Visibility.LOW_LIGHT, true).candidates.isEmpty())
    }

    @Test fun unusableFrameBreaksTrackContinuityAndNoCandidatesAreProduced() {
        val engine = Perception()
        val initial = engine.process(0, listOf(car()), Visibility.NORMAL, true).tracks.single().id
        val limited = engine.process(200_000, listOf(car()), Visibility.LIMITED, true)
        assertTrue(limited.candidates.isEmpty())
        assertNotEquals(initial, engine.process(400_000, listOf(car()), Visibility.NORMAL, true).tracks.single().id)
        assertEquals(1, engine.process(50_000, listOf(car()), Visibility.NORMAL, true).tracks.single().hits)
    }

    @Test fun visibilityFlagsOnlyImageStatistics() {
        assertEquals(Visibility.LIMITED, classifyVisibility(15.0, 2.0))
        assertEquals(Visibility.LOW_LIGHT, classifyVisibility(35.0, 12.0))
        assertEquals(Visibility.NORMAL, classifyVisibility(90.0, 35.0))
    }
}
