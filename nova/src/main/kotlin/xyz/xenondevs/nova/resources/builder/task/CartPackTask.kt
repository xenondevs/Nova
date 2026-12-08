@file:OptIn(InternalResourcePackDTO::class)

package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.LOGGER
import net.kyori.adventure.key.Key
import org.joml.Vector3d
import org.joml.Vector4d
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.world.vehicle.cart.CartGeometry
import xyz.xenondevs.nova.world.vehicle.cart.CartRegistry
import xyz.xenondevs.nova.world.vehicle.vessel.VesselGeometry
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
 * Everything the pack holds for the minecarts the engine draws ([Carts]), as [xyz.xenondevs.nova.world.vehicle.vessel.VesselPackTask]
 * does for boats:
 *
 *  1. every look's texture (the custom types' and the vanilla minecart's own) is copied into the block atlas
 *     ([CartRegistry.texture]), where item models can use it;
 *  2. the body model ([CartGeometry]) of every look as an item model, with an item definition ([CartRegistry.itemModel]);
 *  3. the vanilla `entity/minecart/minecart` texture is replaced by a transparent image of the same size. The vanilla entity is
 *     still drawn and keeps what is not texture (its shadow, the block a variant carries).
 */
internal class CartPackTask(private val builder: ResourcePackBuilder) : PackTask {

    override val runsAfter: Set<KClass<out PackTask>> = setOf(ModelContent.LoadCustom::class)
    override val runsBefore: Set<KClass<out PackTask>> = setOf(ModelContent.Write::class, ItemModelContent.Write::class)

    private val modelContent by builder.getBuildDataLazily<ModelContent>()
    private val itemContent by builder.getBuildDataLazily<ItemModelContent>()

    override suspend fun run() {
        if (CartRegistry.isEmpty()) return
        var written = 0
        for ([look, source] in CartRegistry.looks()) {
            if (!copyTexture(look, source)) continue
            writeModel(look)
            written++
        }
        hideVanilla()
        builder.logger.info("Minecarts: $written look(s) written, ${CartRegistry.all().size} custom type(s)")
    }

    private fun find(texture: Key): Path? =
        builder.findOrNull(ResourcePath(ResourceType.Texture, texture.namespace(), texture.value()))
            ?: if (texture.namespace() == "minecraft") builder.resolveVanilla("assets/minecraft/textures/${texture.value()}.png").takeIf { Files.isRegularFile(it) } else null

    private fun copyTexture(look: Key, source: Key): Boolean {
        val from = find(source)
        if (from == null) {
            builder.logger.warn("Minecarts: texture ${source.asString()} of ${look.asString()} not found, that look is not drawn")
            return false
        }
        val image = Files.newInputStream(from).use { ImageIO.read(it) }
        if (image == null) {
            builder.logger.warn("Minecarts: ${source.asString()} is not a readable PNG, ${look.asString()} is not drawn")
            return false
        }
        if (image.width * CartGeometry.TEX_HEIGHT != image.height * CartGeometry.TEX_WIDTH) {
            builder.logger.warn(
                "Minecarts: ${source.asString()} is ${image.width}x${image.height}, a minecart texture is " +
                    "${CartGeometry.TEX_WIDTH}x${CartGeometry.TEX_HEIGHT} (or a multiple); it will look stretched"
            )
        }
        val target = CartRegistry.texture(look)
        val to = builder.resolve(ResourcePath(ResourceType.Texture, target.namespace(), target.value()))
        to.createParentDirectories()
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
        return true
    }

    private fun writeModel(look: Key) {
        val sprite = CartRegistry.texture(look).asString()
        val model = Model(
            parent = null,
            textures = mapOf("skin" to Model.Texture(sprite, false), "particle" to Model.Texture(sprite, false)),
            elements = CartGeometry.body().map { element ->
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
        val modelKey = CartRegistry.model(look)
        val path = ResourcePath(ResourceType.Model, modelKey.namespace(), modelKey.value())
        modelContent[path] = model
        modelContent.rememberUsage(path)
        val item = CartRegistry.itemModel(look)
        itemContent[ResourcePath(ResourceType.ItemModelDefinition, item.namespace(), item.value())] =
            ItemModelDefinition(ItemModel.Default(path))
    }

    /** The vanilla minecart texture, made transparent at its own size. */
    private fun hideVanilla() {
        val texture = CartRegistry.VANILLA_TEXTURE
        val size = find(texture)?.let { path -> Files.newInputStream(path).use { ImageIO.read(it) } }
        val image = BufferedImage(size?.width ?: CartGeometry.TEX_WIDTH, size?.height ?: CartGeometry.TEX_HEIGHT, BufferedImage.TYPE_INT_ARGB)
        builder.writeImage(ResourcePath(ResourceType.Texture, texture.namespace(), texture.value()), image)
    }
}
