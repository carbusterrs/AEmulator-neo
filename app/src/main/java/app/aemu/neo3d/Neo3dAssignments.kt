/* Neo 3D, 2026-12-22: per-device model assignment and firmware recognition.
 * GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.neo3d

/**
 * What the app knows about one emulated device, as stored at import time
 * (GuestImage: the display name, ro.product.brand / ro.product.model and the
 * name of the file the firmware came from). Recognition matches against these
 * fields only — there is no separate codename stored in the profile, so a
 * codename pattern hits when the firmware itself reports it as its model
 * (common for custom ROMs) or when it appears in the source file name.
 */
data class Neo3dDeviceIdentity(
    val deviceId: String,
    val name: String,
    val brand: String,
    val model: String,
    val sourceName: String = "",
)

/** Why a device shows the model it shows. */
enum class Neo3dAssignmentSource { MANUAL, RECOGNIZED, DEFAULT }

data class Neo3dResolvedModel(
    val model: Neo3dModelInfo?,
    val source: Neo3dAssignmentSource,
    /** The model recognition would pick for this device, if any. */
    val recognized: Neo3dModelInfo?,
)

/**
 * Recognition of library models for a firmware and the per-device assignment
 * rules. Pure logic (no Android types) so it is unit-testable on the JVM.
 *
 * Matching is deliberately conservative: a pattern is a sequence of whole
 * words ("galaxy s3", "gt i9300", "bullhead") that must appear contiguously in
 * the normalised device identity, an exclude pattern vetoes the match
 * ("galaxy s3 neo" is not a Galaxy S3), and exactModels only match when the
 * firmware's whole model string equals them (a first-generation Pixel reports
 * model "Pixel"/"Pixel XL", which must not claim every later Pixel).
 * When several models match, the longest (most specific) pattern wins.
 */
object Neo3dRecognition {

    /** Lowercase, every run of non-alphanumerics becomes one space. */
    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    private fun containsPhrase(haystack: String, phrase: String): Boolean {
        val p = normalize(phrase)
        if (p.isEmpty()) return false
        return " $haystack ".contains(" $p ")
    }

    /** Specificity of [model]'s best match for [device], or -1 when it does not match. */
    fun matchScore(model: Neo3dModelInfo, device: Neo3dDeviceIdentity): Int {
        val identity = normalize(
            listOf(device.brand, device.model, device.name, device.sourceName)
                .joinToString(" ")
        )
        if (model.exclude.any { containsPhrase(identity, it) }) return -1
        var best = -1
        for (pattern in model.recognize) {
            if (containsPhrase(identity, pattern)) {
                best = maxOf(best, normalize(pattern).length)
            }
        }
        val modelNorm = normalize(device.model)
        for (exact in model.exactModels) {
            // exact model strings are unambiguous, so they outrank phrases
            if (modelNorm == normalize(exact)) best = maxOf(best, 100 + modelNorm.length)
        }
        return best
    }

    fun recognize(models: List<Neo3dModelInfo>, device: Neo3dDeviceIdentity): Neo3dModelInfo? =
        models.map { it to matchScore(it, device) }
            .filter { it.second >= 0 }
            .maxByOrNull { it.second }
            ?.first
}

/**
 * Per-device assignments: deviceId -> modelId, chosen by hand. A manual choice
 * always wins over recognition and survives restarts (AppPrefs persists the
 * encoded map); clearing it returns the device to automatic recognition.
 * Assignments pointing at a model that no longer exists (deleted import) are
 * ignored on resolve, so a device never ends up model-less.
 */
object Neo3dAssignments {

    fun encode(assignments: Map<String, String>): String =
        Json.stringify(assignments.toSortedMap())

    fun decode(text: String): Map<String, String> = runCatching {
        Json.parse(text).asObj().entries
            .mapNotNull { (k, v) -> (v as? String)?.takeIf { it.isNotBlank() }?.let { k to it } }
            .toMap()
    }.getOrDefault(emptyMap())

    fun resolve(
        models: List<Neo3dModelInfo>,
        assignments: Map<String, String>,
        device: Neo3dDeviceIdentity,
        defaultModelId: String,
    ): Neo3dResolvedModel {
        val recognized = Neo3dRecognition.recognize(models, device)
        val manual = assignments[device.deviceId]
            ?.let { id -> models.firstOrNull { it.id == id } }
        if (manual != null) return Neo3dResolvedModel(manual, Neo3dAssignmentSource.MANUAL, recognized)
        if (recognized != null) {
            return Neo3dResolvedModel(recognized, Neo3dAssignmentSource.RECOGNIZED, recognized)
        }
        val fallback = models.firstOrNull { it.id == defaultModelId } ?: models.firstOrNull()
        return Neo3dResolvedModel(fallback, Neo3dAssignmentSource.DEFAULT, null)
    }

    /** Drops assignments to [modelId] (the model was deleted from the library). */
    fun withoutModel(
        assignments: Map<String, String>,
        modelId: String,
    ): Map<String, String> = assignments.filterValues { it != modelId }
}
