package app.aemu.neo3d

import app.aemu.ui.DecemberSnow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Neo3dFacingTest {

    @Test
    fun snowOnlyInDecember() {
        assertTrue(DecemberSnow.snowsInMonth(Calendar.DECEMBER))
        for (month in Calendar.JANUARY..Calendar.NOVEMBER) {
            assertFalse("month $month must not snow", DecemberSnow.snowsInMonth(month))
        }
    }

    @Test
    fun correctionIsPerDeviceAndPerModel() {
        var map = emptyMap<String, Neo3dFacing>()
        map = Neo3dFacings.with(map, "s3", "imported-a", Neo3dFacing(90f, 0f))
        assertEquals(90f, Neo3dFacings.of(map, "s3", "imported-a").yawDeg)
        // same model on another device is untouched
        assertEquals(Neo3dFacing(), Neo3dFacings.of(map, "s4", "imported-a"))
        // another model on the same device does not inherit the correction
        assertEquals(Neo3dFacing(), Neo3dFacings.of(map, "s3", "builtin"))
        // fixing the other device does not move the first one
        map = Neo3dFacings.with(map, "s4", "imported-a", Neo3dFacing(-90f, 10f))
        assertEquals(90f, Neo3dFacings.of(map, "s3", "imported-a").yawDeg)
        assertEquals(-90f, Neo3dFacings.of(map, "s4", "imported-a").yawDeg)
    }

    @Test
    fun cancellingADraftSavesNothing() {
        // the dialog edits a draft copy; only Save writes through Neo3dFacings.with
        val saved = Neo3dFacings.with(emptyMap(), "s3", "m", Neo3dFacing(45f, 5f))
        var draft = Neo3dFacings.of(saved, "s3", "m")
        draft = draft.copy(yawDeg = draft.yawDeg + 90f).normalized() // user drags, then cancels
        assertEquals(135f, draft.yawDeg)
        assertEquals(45f, Neo3dFacings.of(saved, "s3", "m").yawDeg)
    }

    @Test
    fun encodeDecodeRoundTripAndReset() {
        var map = Neo3dFacings.with(emptyMap(), "dev1", "model-a", Neo3dFacing(270f, 120f))
        // yaw wraps, pitch clamps
        assertEquals(Neo3dFacing(-90f, 90f), Neo3dFacings.of(map, "dev1", "model-a"))
        map = Neo3dFacings.with(map, "dev2", "model-b", Neo3dFacing(12.34f, -3.26f))
        val decoded = Neo3dFacings.decode(Neo3dFacings.encode(map))
        assertEquals(map, decoded)
        // resetting to identity removes the entry
        val reset = Neo3dFacings.with(decoded, "dev1", "model-a", Neo3dFacing())
        assertEquals(Neo3dFacing(), Neo3dFacings.of(reset, "dev1", "model-a"))
        assertEquals(1, reset.size)
        // deleting a model drops only its corrections
        val dropped = Neo3dFacings.withoutModel(decoded, "model-a")
        assertEquals(Neo3dFacing(), Neo3dFacings.of(dropped, "dev1", "model-a"))
        assertEquals(12.3f, Neo3dFacings.of(dropped, "dev2", "model-b").yawDeg)
        assertEquals(emptyMap<String, Neo3dFacing>(), Neo3dFacings.decode("not json"))
    }
}
