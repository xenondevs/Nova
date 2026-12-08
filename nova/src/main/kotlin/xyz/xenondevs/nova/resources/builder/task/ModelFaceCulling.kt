package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.config.OptimizeConfig
import xyz.xenondevs.nova.LOGGER
import org.joml.Vector3dc
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.builder.model.Model
import xyz.xenondevs.nova.resources.builder.model.Model.Direction
import xyz.xenondevs.nova.resources.builder.model.Model.Element
import java.nio.file.Files
import kotlin.io.path.readBytes
import kotlin.reflect.KClass
import kotlin.math.abs

/**
 * Pack-side face culling: removes faces from model files that can **never** be
 * seen, so the client neither downloads, bakes nor draws them.
 *
 * Runs inside Nova's own pack build as a [PackTask] on the `nova:core` pack
 * (after every task that creates a custom model, before [ModelContent.Write]).
 * It therefore covers Nova's block models, item models and the models of all
 * addons as well.
 *
 * Three provable rules only; anything uncertain keeps the face:
 *
 *  1. **Zero-area face** - the element has no extent along one of the face's two spanning axes.
 *  2. **Exact duplicate** - same plane, same rectangle, same texture, uv,
 *     rotation and tint (they would z-fight).
 *  3. **Buried face** - fully inside another element whose outward face and four
 *     side faces all use fully opaque textures ([PngAlpha]).
 *
 * Conservative guards:
 *  - rotated elements take part in neither rule 2 nor rule 3 (not axis aligned);
 *  - rule 2 also compares `uv`;
 *  - [PngAlpha] treats a colour-key `tRNS` on gray/RGB PNGs and the low byte of
 *    16-bit alpha as potential transparency.
 *
 * Switch: `optimize.models.face_culling` in `configs/nova/host_engine.yml`.
 */
object ModelFaceCulling {

    class Stats {
        var models = 0
        var modelsChanged = 0
        var degenerate = 0
        var duplicates = 0
        var buried = 0
        var unknownTextures = 0
        val facesRemoved get() = degenerate + duplicates + buried

        override fun toString() =
            "face culling: $models model(s) scanned, $modelsChanged changed, $facesRemoved face(s) removed " +
                "($degenerate zero-area, $duplicates duplicate, $buried buried)" +
                if (unknownTextures > 0) ", $unknownTextures texture(s) unreadable (faces kept)" else ""

        fun toComponent(): net.kyori.adventure.text.Component =
            if (unknownTextures > 0) {
                net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.optimize.face_culling.stats_unknown",
                    net.kyori.adventure.text.format.NamedTextColor.GRAY,
                    net.kyori.adventure.text.Component.text(models, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(modelsChanged, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(facesRemoved, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(degenerate, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(duplicates, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(buried, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(unknownTextures, net.kyori.adventure.text.format.NamedTextColor.YELLOW)
                )
            } else {
                net.kyori.adventure.text.Component.translatable(
                    "command.nova.host_blocks.optimize.face_culling.stats",
                    net.kyori.adventure.text.format.NamedTextColor.GRAY,
                    net.kyori.adventure.text.Component.text(models, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(modelsChanged, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(facesRemoved, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(degenerate, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(duplicates, net.kyori.adventure.text.format.NamedTextColor.AQUA),
                    net.kyori.adventure.text.Component.text(buried, net.kyori.adventure.text.format.NamedTextColor.AQUA)
                )
            }
    }

    private const val EPS = 1.0E-6

    /** Pure geometry/opacity step; [opacity] resolves a *resolved* texture id. */
    fun cull(model: Model, stats: Stats, opacity: (String) -> PngAlpha.Verdict): Model? {
        val source = model.elements ?: return null
        if (source.isEmpty()) return null
        val faces = source.map { LinkedHashMap(it.faces) }
        var changed = false

        // 1) zero-area faces
        for ([i, element] in source.withIndex()) {
            val iterator = faces[i].keys.iterator()
            while (iterator.hasNext()) {
                if (degenerate(element, iterator.next())) {
                    iterator.remove(); stats.degenerate++; changed = true
                }
            }
        }

        // 2) exact duplicates (axis aligned elements only)
        for (i in source.indices) for (j in i + 1 until source.size) {
            if (source[i].rotation != null || source[j].rotation != null) continue
            for (direction in Direction.entries) {
                val a = faces[i][direction] ?: continue
                val b = faces[j][direction] ?: continue
                if (!samePlaneAndRect(source[i], source[j], direction)) continue
                if (!sameFace(a, b, model.textures)) continue
                faces[i].remove(direction); stats.duplicates++; changed = true
                break
            }
        }

        // 3) buried faces
        for ([i, element] in source.withIndex()) {
            if (element.rotation != null) continue
            for (direction in ArrayList(faces[i].keys)) {
                val coverIndex = coveringBox(i, source, direction)
                if (coverIndex < 0) continue
                if (isSealed(faces[coverIndex], direction, model.textures, opacity, stats)) {
                    faces[i].remove(direction); stats.buried++; changed = true
                }
            }
        }

        if (!changed) return null
        val elements = source.mapIndexed { i, element -> element.copy(faces = faces[i]) }
        return model.copy(elements = elements)
    }

    private fun axisOf(direction: Direction) = when (direction) {
        Direction.UP, Direction.DOWN -> 1
        Direction.NORTH, Direction.SOUTH -> 2
        else -> 0
    }

    private fun positive(direction: Direction) =
        direction == Direction.UP || direction == Direction.SOUTH || direction == Direction.EAST

    private fun Vector3dc.at(axis: Int) = when (axis) { 0 -> x(); 1 -> y(); else -> z() }

    /**
     * A face is empty when the element has no extent along one of the two axes
     * that span it (an UP/DOWN face spans X and Z; NORTH/SOUTH span X and Y; etc.).
     */
    private fun degenerate(element: Element, direction: Direction): Boolean {
        val axis = axisOf(direction)
        val a = (axis + 1) % 3
        val b = (axis + 2) % 3
        return abs(element.to.at(a) - element.from.at(a)) < EPS ||
            abs(element.to.at(b) - element.from.at(b)) < EPS
    }

    /** Plane coordinate plus the two spans of a face, for exact comparison. */
    private fun planeRect(element: Element, direction: Direction): DoubleArray {
        val f = element.from
        val t = element.to
        return when (direction) {
            Direction.UP -> doubleArrayOf(t.y(), f.x(), f.z(), t.x(), t.z())
            Direction.DOWN -> doubleArrayOf(f.y(), f.x(), f.z(), t.x(), t.z())
            Direction.SOUTH -> doubleArrayOf(t.z(), f.x(), f.y(), t.x(), t.y())
            Direction.NORTH -> doubleArrayOf(f.z(), f.x(), f.y(), t.x(), t.y())
            Direction.EAST -> doubleArrayOf(t.x(), f.z(), f.y(), t.z(), t.y())
            Direction.WEST -> doubleArrayOf(f.x(), f.z(), f.y(), t.z(), t.y())
        }
    }

    private fun samePlaneAndRect(a: Element, b: Element, direction: Direction): Boolean {
        val first = planeRect(a, direction)
        val second = planeRect(b, direction)
        return first.indices.all { abs(first[it] - second[it]) <= EPS }
    }

    private fun sameFace(a: Element.Face, b: Element.Face, textures: Map<String, Model.Texture>): Boolean {
        val ta = textureId(a, textures) ?: return false
        val tb = textureId(b, textures) ?: return false
        if (ta != tb || a.rotation != b.rotation || a.tintIndex != b.tintIndex) return false
        return a.uv == b.uv
    }

    /**
     * Index of the first *other* axis-aligned element that encloses the face
     * strictly (extends past its plane) and covers its rectangle on both spans.
     * Mere adjacency does not count: that case is only ever handled by rule 2.
     */
    private fun coveringBox(index: Int, elements: List<Element>, direction: Direction): Int {
        val box = elements[index]
        val axis = axisOf(direction)
        val positive = positive(direction)
        val plane = if (positive) box.to.at(axis) else box.from.at(axis)
        val axisA = (axis + 1) % 3
        val axisB = (axis + 2) % 3
        for ([i, candidate] in elements.withIndex()) {
            if (i == index || candidate.rotation != null) continue
            val coversPlane = if (positive)
                candidate.from.at(axis) <= plane + EPS && candidate.to.at(axis) >= plane + EPS
            else
                candidate.to.at(axis) >= plane - EPS && candidate.from.at(axis) <= plane - EPS
            if (!coversPlane) continue
            if (candidate.from.at(axisA) > box.from.at(axisA) + EPS || candidate.to.at(axisA) < box.to.at(axisA) - EPS) continue
            if (candidate.from.at(axisB) > box.from.at(axisB) + EPS || candidate.to.at(axisB) < box.to.at(axisB) - EPS) continue
            return i
        }
        return -1
    }

    private fun opposite(direction: Direction) = when (direction) {
        Direction.UP -> Direction.DOWN
        Direction.DOWN -> Direction.UP
        Direction.NORTH -> Direction.SOUTH
        Direction.SOUTH -> Direction.NORTH
        Direction.EAST -> Direction.WEST
        Direction.WEST -> Direction.EAST
    }

    /**
     * The outward face and the four side faces of the cover must exist and be
     * fully opaque. The inward face is optional: seen from inside it is a back
     * face, which the client does not draw.
     */
    private fun isSealed(
        coverFaces: Map<Direction, Element.Face>,
        outward: Direction,
        textures: Map<String, Model.Texture>,
        opacity: (String) -> PngAlpha.Verdict,
        stats: Stats
    ): Boolean {
        for (direction in Direction.entries) {
            val face = coverFaces[direction]
            if (face == null) {
                if (direction == opposite(outward)) continue
                return false
            }
            val texture = textureId(face, textures) ?: return false
            val verdict = opacity(texture)
            if (verdict == PngAlpha.Verdict.UNKNOWN) stats.unknownTextures++
            if (verdict != PngAlpha.Verdict.OPAQUE) return false
        }
        return true
    }

    /** `#slot` -> `namespace:path`; `null` if it cannot be resolved with certainty. */
    private fun textureId(face: Element.Face, textures: Map<String, Model.Texture>): String? {
        val ref = face.texture
        if (!ref.startsWith("#")) return ref
        val resolved = textures[ref.substring(1)]?.sprite ?: return null
        return if (resolved.startsWith("#")) null else resolved
    }

    // -- Nova pack-build integration ------------------------------------------

    internal class Task(
        private val content: ModelContent,
        private val builder: ResourcePackBuilder
    ) : PackTask {

        override val runsAfter: Set<KClass<out PackTask>> = setOf(
            ModelContent.LoadCustom::class,
            ItemModelContent.GenerateItemDefinitions::class,
            BlockModelTask::class,
            VanillaBlockModelOverrideTask::class,
            ExtractTask::class
        )
        override val runsBefore: Set<KClass<out PackTask>> = setOf(ModelContent.Write::class)

        override suspend fun run() {
            if (!OptimizeConfig.modelFaceCulling.get()) {
                builder.logger.info("face culling: disabled (optimize.models.face_culling)")
                return
            }

            val stats = Stats()
            val textureCache = HashMap<String, PngAlpha.Verdict>()
            val opacity: (String) -> PngAlpha.Verdict = { id ->
                textureCache.getOrPut(id) { readVerdict(id) }
            }

            val entries = content.map { it.key to it.value }
            for ([path, model] in entries) {
                if (model.elements.isNullOrEmpty()) continue
                stats.models++
                try {
                    val culled = cull(model, stats, opacity) ?: continue
                    content[path] = culled
                    stats.modelsChanged++
                } catch (failure: Throwable) {
                    // one broken model must never take the whole pack down
                    LOGGER.warn("face culling skipped ${path.asString()}: ${failure.message}")
                }
            }
            builder.logger.info(stats.toString())
            lastStats = stats
        }

        private fun readVerdict(id: String): PngAlpha.Verdict = try {
            val colon = id.indexOf(':')
            val namespace = if (colon < 0) "minecraft" else id.substring(0, colon)
            val path = if (colon < 0) id else id.substring(colon + 1)
            val file = builder.findOrNull(ResourcePath(ResourceType.Texture, namespace, path))
            if (file != null && Files.isReadable(file)) PngAlpha.verdict(file.readBytes()) else PngAlpha.Verdict.UNKNOWN
        } catch (failure: Exception) {
            PngAlpha.Verdict.UNKNOWN
        }
    }

    /** Result of the latest pack build, for `/nova debug hostBlocks performance`. */
    @Volatile
    var lastStats: Stats? = null
        private set
}
