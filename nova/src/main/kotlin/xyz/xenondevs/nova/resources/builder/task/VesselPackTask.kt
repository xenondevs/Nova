@file:OptIn(InternalResourcePackDTO::class)

package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.LOGGER
import net.kyori.adventure.key.Key
import org.joml.Vector3d
import org.joml.Vector4d
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry
import xyz.xenondevs.nova.world.vehicle.vessel.VesselKind
import xyz.xenondevs.nova.world.vehicle.vessel.VesselRegistry
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.builder.data.InternalResourcePackDTO
import xyz.xenondevs.nova.resources.builder.data.ItemModel
import xyz.xenondevs.nova.resources.builder.data.ItemModelDefinition
import xyz.xenondevs.nova.resources.builder.model.Model
import xyz.xenondevs.nova.resources.builder.task.ItemModelContent
import xyz.xenondevs.nova.resources.builder.task.ModelContent
import xyz.xenondevs.nova.resources.builder.task.PackTask
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import javax.imageio.ImageIO
import kotlin.io.path.createParentDirectories
import kotlin.reflect.KClass

/**
 * Everything the pack holds for the boats and rafts the engine draws ([Vessels]).
 *
 *  1. **Hidden host textures**: the vanilla textures of the host types in use (`entity/boat/pale_oak`,
 *     `entity/chest_boat/pale_oak`, `entity/boat/bamboo`, `entity/chest_boat/bamboo`) are replaced by transparent
 *     images of the same size. The vanilla entity is still drawn and keeps what is not texture: its shadow and the
 *     water mask that keeps water out of a boat.
 *  2. **Textures**: every look's texture (the custom types' and the vanilla hosts' own) is copied into the block
 *     atlas ([VesselRegistry.texture]), where item models can use it.
 *  3. **Models**: for every look and model, the body and the two paddles ([VesselGeometry]) as item models, and an
 *     item definition for each ([VesselRegistry.itemModel]).
 */
internal class VesselPackTask(private val builder: ResourcePackBuilder) : PackTask {

    override val runsAfter: Set<KClass<out PackTask>> = setOf(ModelContent.LoadCustom::class)
    override val runsBefore: Set<KClass<out PackTask>> = setOf(ModelContent.Write::class, ItemModelContent.Write::class)

    private val modelContent by builder.getBuildDataLazily<ModelContent>()
    private val itemContent by builder.getBuildDataLazily<ItemModelContent>()

    override suspend fun run() {
        if (VesselRegistry.isEmpty()) return
        var written = 0
        for ([look, kind, source] in VesselRegistry.looks()) {
            if (!copyTexture(look, kind, source)) continue
            for (piece in VesselRegistry.Piece.entries) writeModel(look, kind, piece)
            written++
        }
        for (kind in VesselKind.entries) if (VesselRegistry.active(kind)) hideVanilla(kind)
        builder.logger.info("Boats: $written look(s) written, ${VesselRegistry.all().size} custom type(s)")
    }

    /** Reads a texture from the asset packs or, for a vanilla one, from the game's assets. */
    private fun find(texture: Key): Path? =
        builder.findOrNull(ResourcePath(ResourceType.Texture, texture.namespace(), texture.value()))
            ?: if (texture.namespace() == "minecraft") builder.resolveVanilla("assets/minecraft/textures/${texture.value()}.png").takeIf { Files.isRegularFile(it) } else null

    private fun copyTexture(look: Key, kind: VesselKind, source: Key): Boolean {
        val from = find(source)
        if (from == null) {
            builder.logger.warn("Boats: texture ${source.asString()} of ${look.asString()} (${kind.path}) not found, that look is not drawn")
            return false
        }
        // a pack path can be an in-memory (jimfs) path, where toFile() does not exist: ImageIO reads streams
        val image = Files.newInputStream(from).use { ImageIO.read(it) }
        if (image == null) {
            builder.logger.warn("Boats: ${source.asString()} is not a readable PNG, ${look.asString()} (${kind.path}) is not drawn")
            return false
        }
        // the model reads the texture in fractions of its size, so any multiple of the vanilla size works
        if (image.width * kind.texHeight != image.height * kind.texWidth) {
            builder.logger.warn(
                "Boats: ${source.asString()} is ${image.width}x${image.height}, " +
                    "a ${kind.path} texture is ${kind.texWidth}x${kind.texHeight} (or a multiple); it will look stretched"
            )
        }
        val target = VesselRegistry.texture(look, kind)
        val to = builder.resolve(ResourcePath(ResourceType.Texture, target.namespace(), target.value()))
        to.createParentDirectories()
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    private fun writeModel(look: Key, kind: VesselKind, piece: VesselRegistry.Piece) {
        val elements = when (piece) {
            VesselRegistry.Piece.BODY -> VesselGeometry.body(kind)
            VesselRegistry.Piece.LEFT_PADDLE -> VesselGeometry.paddle(kind, 0)
            VesselRegistry.Piece.RIGHT_PADDLE -> VesselGeometry.paddle(kind, 1)
        }
        val sprite = VesselRegistry.texture(look, kind).asString()
        val model = Model(
            parent = null,
            textures = mapOf("skin" to Model.Texture(sprite, false), "particle" to Model.Texture(sprite, false)),
            elements = elements.map { element ->
                Model.Element(
                    from = Vector3d(element.from[0], element.from[1], element.from[2]),
                    to = Vector3d(element.to[0], element.to[1], element.to[2]),
                    rotation = null,
                    faces = element.faces.entries.associate { [face, uv] ->
                        Model.Direction.valueOf(face.name) to Model.Element.Face(
                            uv = Vector4d(uv.uv[0], uv.uv[1], uv.uv[2], uv.uv[3]),
                            texture = "#skin",
                            cullface = null,
                            rotation = uv.rotation,
                            tintIndex = -1
                        )
                    },
                    shadeDirectionOverride = null,
                    lightEmission = 0
                )
            }
        )
        val modelKey = VesselRegistry.model(look, kind, piece)
        val path = ResourcePath(ResourceType.Model, modelKey.namespace(), modelKey.value())
        modelContent[path] = model
        modelContent.rememberUsage(path)
        val item = VesselRegistry.itemModel(look, kind, piece)
        itemContent[ResourcePath(ResourceType.ItemModelDefinition, item.namespace(), item.value())] =
            ItemModelDefinition(ItemModel.Default(path))
    }

    /** The vanilla texture of [kind]'s host type, made transparent at its own size. */
    private fun hideVanilla(kind: VesselKind) {
        val texture = VesselRegistry.vanillaTexture(kind)
        val size = find(texture)?.let { path -> Files.newInputStream(path).use { ImageIO.read(it) } }
        val image = BufferedImage(size?.width ?: kind.texWidth, size?.height ?: kind.texHeight, BufferedImage.TYPE_INT_ARGB)
        builder.writeImage(ResourcePath(ResourceType.Texture, texture.namespace(), texture.value()), image)
    }
}
