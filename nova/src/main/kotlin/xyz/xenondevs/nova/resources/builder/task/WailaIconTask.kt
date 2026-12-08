package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.world.block.host.display.DisplayIds
import xyz.xenondevs.nova.world.block.host.nova.NovaCubes
import kotlinx.serialization.json.Json
import net.kyori.adventure.key.Key
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.builder.font.Font
import xyz.xenondevs.nova.resources.builder.font.provider.bitmap.BitmapProvider
import xyz.xenondevs.tessera.RenderResult
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.reflect.KClass

/**
 * Gives every registered block its WAILA icon in Nova's font-based WAILA overlay: renders models with
 * Tessera (or copies sprite textures), adds them as 24px bitmap glyphs to `nova:waila_textures_0`,
 * requests moved-font variants for bossbar lines 1..18, and persists the resulting [FontChar]s via [WailaIcons].
 */
internal class WailaIconTask(private val builder: ResourcePackBuilder) : PackTask {

    override val stage: BuildStage = BuildStage.POST_WORLD
    override val runsAfter: Set<KClass<out PackTask>> = setOf(
        xyz.xenondevs.nova.resources.builder.task.ItemModelContent.Write::class,
        ModelContent.Write::class
    )
    override val runsBefore: Set<KClass<out PackTask>> = setOf(MovedFontContent.Write::class, FontContent.Write::class)

    private val modelContent by builder.getBuildDataLazily<ModelContent>()
    private val fontContent by builder.getBuildDataLazily<FontContent>()
    private val movedFontContent by builder.getBuildDataLazily<MovedFontContent>()

    override suspend fun run() {
        val sources = WailaIcons.all()
        if (sources.isEmpty()) {
            WailaIcons.installChars(emptyMap())
            return
        }

        val pngByKey = LinkedHashMap<Key, ByteArray>()
        val modelQueue = ArrayList<Pair<Key, String>>()
        val itemQueue = ArrayList<Pair<Key, String>>()

        for ([id, source] in sources) {
            try {
                when (source) {
                    is WailaIcons.Source.Sprite -> {
                        val file = builder.findOrNull(ResourcePath(ResourceType.Texture, source.texture.namespace(), source.texture.value()))
                            ?: continue
                        pngByKey[id] = readStaticSprite(file)
                    }
                    is WailaIcons.Source.ModelPath -> {
                        val modelPath = ResourcePath(ResourceType.Model, source.model.namespace(), source.model.value())
                        if (builder.findOrNull(modelPath) != null) {
                            modelQueue += id to source.model.asString()
                        } else {
                            itemQueue += id to id.asString()
                        }
                    }
                    is WailaIcons.Source.Cube -> {
                        val path = ResourcePath(ResourceType.Model, DisplayIds.ENGINE_NAMESPACE, "waila/${id.namespace()}/${id.value()}")
                        builder.writeJson(path, NovaCubes.baseModel(source.spec) { modelContent[it] }.build(modelContent))
                        modelQueue += id to Key.key(path.namespace, path.path).asString()
                    }
                    is WailaIcons.Source.Chest -> {
                        val texKey = source.spec.chestTexture ?: Key.key("minecraft", "normal")
                        val srcFile = builder.findOrNull(ResourcePath(ResourceType.ChestTexture, texKey.namespace(), texKey.value()))
                            ?: builder.resolveVanilla("assets/${texKey.namespace()}/textures/entity/chest/${texKey.value()}.png")
                        if (!Files.exists(srcFile)) continue
                        val texPath = ResourcePath(ResourceType.Texture, DisplayIds.ENGINE_NAMESPACE, "waila_chest/${texKey.namespace()}_${texKey.value()}")
                        val outFile = builder.resolve(texPath)
                        Files.createDirectories(outFile.parent)
                        Files.write(outFile, Files.readAllBytes(srcFile))
                        val texRef = "${texPath.namespace}:${texPath.path}"
                        val modelPath = ResourcePath(ResourceType.Model, DisplayIds.ENGINE_NAMESPACE, "waila/${id.namespace()}/${id.value()}")
                        val json = """
                        {
                          "texture_size": [64, 64],
                          "textures": { "chest": "$texRef" },
                          "elements": [
                            { "from": [1, 0, 1], "to": [15, 10, 15], "faces": {
                              "north": {"uv": [3.5, 8.25, 7, 10.75], "texture": "#chest"},
                              "east":  {"uv": [0, 8.25, 3.5, 10.75], "texture": "#chest"},
                              "south": {"uv": [10.5, 8.25, 14, 10.75], "texture": "#chest"},
                              "west":  {"uv": [7, 8.25, 10.5, 10.75], "texture": "#chest"},
                              "up":    {"uv": [3.5, 4.75, 7, 8.25], "texture": "#chest"},
                              "down":  {"uv": [7, 4.75, 10.5, 8.25], "texture": "#chest"}
                            }},
                            { "from": [1, 10, 1], "to": [15, 14, 15], "faces": {
                              "north": {"uv": [3.5, 3.5, 7, 4.75], "texture": "#chest"},
                              "east":  {"uv": [0, 3.5, 3.5, 4.75], "texture": "#chest"},
                              "south": {"uv": [10.5, 3.5, 14, 4.75], "texture": "#chest"},
                              "west":  {"uv": [7, 3.5, 10.5, 4.75], "texture": "#chest"},
                              "up":    {"uv": [3.5, 0, 7, 3.5], "texture": "#chest"},
                              "down":  {"uv": [7, 0, 10.5, 3.5], "texture": "#chest"}
                            }},
                            { "from": [7, 7, 0], "to": [9, 11, 1], "faces": {
                              "north": {"uv": [0.25, 0.25, 0.75, 1.25], "texture": "#chest"},
                              "east":  {"uv": [0, 0.25, 0.25, 1.25], "texture": "#chest"},
                              "south": {"uv": [1, 0.25, 1.5, 1.25], "texture": "#chest"},
                              "west":  {"uv": [0.75, 0.25, 1, 1.25], "texture": "#chest"},
                              "up":    {"uv": [0.25, 0, 0.75, 0.25], "texture": "#chest"},
                              "down":  {"uv": [0.75, 0, 1.25, 0.25], "texture": "#chest"}
                            }}
                          ]
                        }
                        """.trimIndent()
                        val modelOut = builder.resolve(modelPath)
                        Files.createDirectories(modelOut.parent)
                        Files.writeString(modelOut, json)
                        modelQueue += id to Key.key(modelPath.namespace, modelPath.path).asString()
                    }
                    is WailaIcons.Source.Item -> {
                        itemQueue += id to source.item.asString()
                    }
                }
            } catch (failure: Exception) {
                builder.logger.warn("Host engine: WAILA icon of ${id.asString()} could not be prepared", failure)
            }
        }

        if (modelQueue.isNotEmpty() || itemQueue.isNotEmpty()) {
            try {
                val renderer = ModelIconRenderer(listOf(builder.resolve(""), ResourcePackBuilder.MCASSETS_ZIP))
                if (modelQueue.isNotEmpty()) {
                    val results = renderer.renderAll(modelQueue.map { it.second })
                    for ([entry, result] in modelQueue.zip(results)) {
                        val id = entry.first
                        when (result) {
                            is RenderResult.Png -> pngByKey[id] = result.png()
                            is RenderResult.Failure -> {
                                builder.logger.warn("Host engine: WAILA icon of ${id.asString()} failed (${result.kind}): ${result.error()}")
                                itemQueue += id to id.asString()
                            }
                            else -> Unit
                        }
                    }
                }
                if (itemQueue.isNotEmpty()) {
                    val results = renderer.renderItems(itemQueue.map { it.second })
                    for ([entry, result] in itemQueue.zip(results)) {
                        val id = entry.first
                        when (result) {
                            is RenderResult.Png -> pngByKey[id] = result.png()
                            is RenderResult.Failure -> builder.logger.warn("Host engine: WAILA item fallback of ${id.asString()} failed (${result.kind}): ${result.error()}")
                            else -> Unit
                        }
                    }
                }
            } catch (failure: Throwable) {
                builder.logger.warn("Host engine: the model renderer is unavailable, only sprite WAILA icons are written", failure)
            }
        }

        for ([id, source] in sources) {
            if (id in pngByKey || source !is WailaIcons.Source.Item) continue
            val candidates = listOfNotNull(
                ResourcePath(ResourceType.Texture, source.item.namespace(), "item/${source.item.value()}"),
                source.fallbackTexture?.let { ResourcePath(ResourceType.Texture, it.namespace(), it.value()) }
            )
            val file = candidates.firstNotNullOfOrNull { builder.findOrNull(it) } ?: continue
            pngByKey[id] = readStaticSprite(file)
        }

        if (pngByKey.isEmpty()) {
            WailaIcons.installChars(emptyMap())
            return
        }

        var fontNum = 0
        var nextCodePoint = 0xE000
        var font: Font? = null
        val rendered = LinkedHashMap<Key, FontChar>()

        for ([id, bytes] in pngByKey) {
            try {
                if (font == null || nextCodePoint > 0xF8FF) {
                    val newFont = Font(ResourcePath(ResourceType.Font, DisplayIds.ENGINE_NAMESPACE, "waila_textures_${fontNum++}"))
                    fontContent += newFont
                    movedFontContent.requestMovedFonts(newFont.id, 1..18)
                    font = newFont
                    nextCodePoint = 0xE000
                }
                val texPath = ResourcePath(
                    ResourceType.FontTexture,
                    DisplayIds.ENGINE_NAMESPACE,
                    "waila/${id.namespace()}/${id.value()}.png"
                )
                val target = builder.resolve(texPath)
                if (!target.exists()) {
                    Files.createDirectories(target.parent)
                    Files.write(target, bytes)
                }
                val cp = nextCodePoint++
                font.add(BitmapProvider.single(builder, texPath, cp, 24, -4))
                rendered[id] = FontChar(font.id, cp)
            } catch (failure: Exception) {
                builder.logger.warn("Host engine: WAILA font glyph of ${id.asString()} could not be written", failure)
            }
        }

        WailaIcons.installChars(rendered)
        builder.logger.info("Host engine: ${rendered.size} WAILA icon(s) written")
    }

    private fun readStaticSprite(file: java.nio.file.Path): ByteArray {
        val raw = Files.readAllBytes(file)
        val img = runCatching { java.io.ByteArrayInputStream(raw).use(javax.imageio.ImageIO::read) }.getOrNull() ?: return raw
        if (img.height > img.width && img.height % img.width == 0) {
            val frame = img.getSubimage(0, 0, img.width, img.width)
            val baos = java.io.ByteArrayOutputStream()
            if (javax.imageio.ImageIO.write(frame, "PNG", baos)) return baos.toByteArray()
        }
        return raw
    }
}
