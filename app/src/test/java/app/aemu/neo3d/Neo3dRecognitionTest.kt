/* Neo 3D, 2026-12-22: per-device assignment and firmware recognition. GPL-3.0. */
package app.aemu.neo3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class Neo3dRecognitionTest {

    private fun builtinModels(): List<Neo3dModelInfo> {
        val dir = listOf(File("src/main/models3d"), File("app/src/main/models3d"))
            .first { it.isDirectory }
        val meta = Json.parse(File(dir, "models.json").readText()).asObj()
        return meta["models"].asArr().map { entry ->
            val o = entry.asObj()
            Neo3dModelInfo(
                id = o["id"].asStr()!!,
                name = o["name"].asStr() ?: "",
                manufacturer = o["manufacturer"].asStr() ?: "",
                builtin = true,
                file = o["file"].asStr()!!,
                preview = o["preview"].asStr(),
                recognize = o["recognize"].asStrList(),
                exclude = o["exclude"].asStrList(),
                exactModels = o["exactModels"].asStrList(),
            )
        }
    }

    private fun device(name: String, brand: String, model: String, source: String = "") =
        Neo3dDeviceIdentity("dev-$name", name, brand, model, source)

    private fun recognisedId(d: Neo3dDeviceIdentity): String? =
        Neo3dRecognition.recognize(builtinModels(), d)?.id

    @Test fun recognisesSuppliedPhones() {
        assertEquals("galaxy-s3", recognisedId(device("Samsung GT-I9300", "Samsung", "GT-I9300")))
        assertEquals("galaxy-s3", recognisedId(device("Galaxy S3", "samsung", "m0", "lineage_i9300.zip")))
        assertEquals("galaxy-s4", recognisedId(device("Samsung GT-I9505", "Samsung", "GT-I9505")))
        assertEquals("galaxy-s4", recognisedId(device("Galaxy S4", "samsung", "jfltexx")))
        assertEquals("nexus-5x", recognisedId(device("Nexus 5X", "Google", "Nexus 5X")))
        assertEquals("nexus-5x", recognisedId(device("bullhead", "LGE", "bullhead")))
        assertEquals("nexus-6p", recognisedId(device("Nexus 6P", "Huawei", "Nexus 6P")))
        assertEquals("nexus-6p", recognisedId(device("angler", "Huawei", "angler")))
        assertEquals("google-pixel", recognisedId(device("Google Pixel", "Google", "Pixel")))
        assertEquals("google-pixel", recognisedId(device("Google Pixel XL", "Google", "Pixel XL")))
        assertEquals("google-pixel", recognisedId(device("sailfish", "Google", "sailfish")))
        assertEquals("mi-8-lite", recognisedId(device("Xiaomi Mi 8 Lite", "Xiaomi", "Mi 8 Lite")))
        assertEquals("mi-8-lite", recognisedId(device("platina", "Xiaomi", "platina")))
        assertEquals("galaxy-s22-ultra", recognisedId(device("Samsung SM-S908B", "Samsung", "SM-S908B")))
        assertEquals("galaxy-s22-ultra", recognisedId(device("Galaxy S22 Ultra", "samsung", "b0q")))
        assertEquals("sony-xperia-x10", recognisedId(device("Sony Ericsson Xperia X10", "Sony Ericsson", "X10i")))
        assertEquals("sony-xperia-x10", recognisedId(device("es209ra", "Sony Ericsson", "es209ra")))
    }

    @Test fun doesNotClaimNeighbours() {
        // close relatives and later generations must not be claimed
        assertNull(recognisedId(device("Samsung GT-I9301I", "Samsung", "GT-I9301I")))
        assertNull(recognisedId(device("Galaxy S3 Neo", "Samsung", "GT-I9301I")))
        assertNull(recognisedId(device("Galaxy S4 Mini", "Samsung", "GT-I9195")))
        assertNull(recognisedId(device("Nexus 5", "Google", "Nexus 5")))
        assertNull(recognisedId(device("Nexus 6", "Google", "Nexus 6")))
        assertNull(recognisedId(device("Google Pixel 8", "Google", "Pixel 8")))
        assertNull(recognisedId(device("Google Pixel 6a", "Google", "Pixel 6a")))
        assertNull(recognisedId(device("Xiaomi Mi 8", "Xiaomi", "Mi 8")))
        assertNull(recognisedId(device("Galaxy S22", "Samsung", "SM-S901B")))
        assertNull(recognisedId(device("Galaxy S23 Ultra", "Samsung", "SM-S918B")))
        assertNull(recognisedId(device("Xperia X10 mini", "Sony Ericsson", "E10i")))
        assertNull(recognisedId(device("Xperia X10 mini pro", "Sony Ericsson", "U20i")))
        assertNull(recognisedId(device("HTC One", "HTC", "HTC One")))
    }

    @Test fun manualAssignmentWinsPerDevice() {
        val models = builtinModels()
        val s3 = device("Samsung GT-I9300", "Samsung", "GT-I9300")
        val s4 = device("Samsung GT-I9505", "Samsung", "GT-I9505")
        val assignments = mapOf(s3.deviceId to "neo-retro")

        val r3 = Neo3dAssignments.resolve(models, assignments, s3, "neo-classic")
        assertEquals("neo-retro", r3.model?.id)
        assertEquals(Neo3dAssignmentSource.MANUAL, r3.source)
        assertEquals("galaxy-s3", r3.recognized?.id)

        // the other device is untouched by the first one's assignment
        val r4 = Neo3dAssignments.resolve(models, assignments, s4, "neo-classic")
        assertEquals("galaxy-s4", r4.model?.id)
        assertEquals(Neo3dAssignmentSource.RECOGNIZED, r4.source)

        // clearing the assignment returns to recognition
        val cleared = Neo3dAssignments.resolve(models, emptyMap(), s3, "neo-classic")
        assertEquals("galaxy-s3", cleared.model?.id)
        assertEquals(Neo3dAssignmentSource.RECOGNIZED, cleared.source)
    }

    @Test fun unknownFirmwareFallsBackToDefault() {
        val models = builtinModels()
        val odd = device("HTC One", "HTC", "HTC One")
        val r = Neo3dAssignments.resolve(models, emptyMap(), odd, "neo-wide")
        assertEquals("neo-wide", r.model?.id)
        assertEquals(Neo3dAssignmentSource.DEFAULT, r.source)
        // a deleted default falls back to the first library model, never to nothing
        val r2 = Neo3dAssignments.resolve(models, emptyMap(), odd, "user-gone")
        assertEquals(models.first().id, r2.model?.id)
    }

    @Test fun danglingAssignmentIsIgnored() {
        val models = builtinModels()
        val s3 = device("Samsung GT-I9300", "Samsung", "GT-I9300")
        val r = Neo3dAssignments.resolve(
            models, mapOf(s3.deviceId to "user-deleted-model"), s3, "neo-classic",
        )
        assertEquals("galaxy-s3", r.model?.id)
        assertEquals(Neo3dAssignmentSource.RECOGNIZED, r.source)
    }

    @Test fun assignmentsRoundTrip() {
        val map = mapOf("dev-1" to "galaxy-s3", "dev-2" to "user-foo-1234abcd")
        assertEquals(map, Neo3dAssignments.decode(Neo3dAssignments.encode(map)))
        assertEquals(emptyMap<String, String>(), Neo3dAssignments.decode(""))
        assertEquals(emptyMap<String, String>(), Neo3dAssignments.decode("not json"))
        assertEquals(
            mapOf("dev-1" to "galaxy-s3"),
            Neo3dAssignments.withoutModel(map, "user-foo-1234abcd"),
        )
    }
}
