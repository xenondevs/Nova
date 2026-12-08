@file:OptIn(InternalResourcePackDTO::class)

package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.LOGGER
import xyz.xenondevs.nova.world.block.host.BlockRegistry
import xyz.xenondevs.nova.world.block.host.display.DisplayIds
import xyz.xenondevs.nova.world.block.host.display.Rotations
import xyz.xenondevs.nova.world.block.host.display.Pieces
import xyz.xenondevs.nova.world.block.host.display.Wanted
import xyz.xenondevs.nova.world.block.host.model.ModelNames
import xyz.xenondevs.nova.world.block.host.model.BlockStateMap
import net.kyori.adventure.key.Key
import org.bukkit.block.BlockType
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.builder.data.BlockStateDefinition
import xyz.xenondevs.nova.resources.builder.data.InternalResourcePackDTO
import xyz.xenondevs.nova.resources.builder.data.ItemModel
import xyz.xenondevs.nova.resources.builder.data.ItemModelDefinition
import xyz.xenondevs.nova.resources.builder.model.Model
import xyz.xenondevs.nova.resources.builder.model.ModelBuilder
import java.awt.image.BufferedImage
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.reflect.KClass

/**
 * Everything the engine puts into the resource pack. The engine's own jar contains no
 * model, texture or blockstate: all of it is derived here from the game's assets and from
 * the registered blocks.
 *
 *  1. **`empty.png`** — a fully transparent 16x16 texture, written as
 *     `nova:block/empty`.
 *  2. **Hidden hosts** — for every host in use, the vanilla blockstate is rewritten so each
 *     variant points at `nova:block/host/<host>/<model>`. That model keeps the vanilla
 *     *geometry* and every texture slot (and the particle) is `empty.png`. Vanilla draws the
 *     break-stage cracks over a block's geometry, so they still show on the hidden host; no
 *     crack system of our own is needed, and break particles are invisible too.
 *  3. **Mirror definitions** — one item definition per vanilla host model, so a genuine
 *     vanilla block of a host type can be redrawn by a display.
 *  4. **Custom display definitions** — one item definition per model a registered block can
 *     show, and baked rotated copies for uv-locked parts (a display transform would rotate
 *     the texture with the model; baking keeps it world-aligned like vanilla's `uvlock`).
 *  5. The lookup file the runtime reads on boots that skip this task ([HostLookup]).
 */
internal class EnginePackTask(private val builder: ResourcePackBuilder) : PackTask {

    override val runsAfter: Set<KClass<out PackTask>> = setOf(
        ModelContent.LoadCustom::class,
        BlockStateContent.PreLoadAll::class,
        BlockModelTask::class,
        VanillaBlockModelOverrideTask::class
    )
    override val runsBefore: Set<KClass<out PackTask>> = setOf(
        ItemModelContent.GenerateItemDefinitions::class, // block items show the generated block models
        ModelContent.Write::class,
        ItemModelContent.Write::class,
        BlockStateContent.Write::class
    )

    private val modelContent by builder.getBuildDataLazily<ModelContent>()
    private val itemContent by builder.getBuildDataLazily<ItemModelContent>()
    private val stateContent by builder.getBuildDataLazily<BlockStateContent>()

    private val items = LinkedHashSet<String>()
    private val particles = LinkedHashSet<String>()
    /** Source sprite -> the darkened texture written for it, or null when it could not be read. */
    private val particleTextures = HashMap<String, ResourcePath<ResourceType.Model>?>()
    private val missing = LinkedHashSet<String>()

    override suspend fun run() {
        // visible-host shapes (a chest) keep their own look: nothing of them is hidden, mirrored or drawn,
        // so they contribute nothing to the pack but their WAILA icons
        writeChestTextures()
        writeNovaCubeParticles()
        val hosts = BlockRegistry.hiddenHostMaterials()
        if (hosts.isEmpty()) {
            builder.logger.info("Host engine: no hidden-host blocks registered")
            HostLookup.install(HostLookup.Data())
            return
        }

        writeEmptyTexture()

        val blockstates = LinkedHashMap<String, String>()
        for (host in hosts.sortedBy { it.key.asString() }) {
            val name = host.key.value()
            val file = builder.resolveVanilla("assets/minecraft/blockstates/$name.json")
            if (!file.exists()) {
                builder.logger.warn("Host engine: vanilla blockstate $name.json not found, host skipped")
                continue
            }
            blockstates[name] = file.readText()
            hideHost(name)
        }
        BlockStateMap.install(blockstates)

        val stages = LinkedHashMap<String, Int>()
        for (spec in BlockRegistry.all()) {
            if (spec.shape.visibleHost) continue // its host is the display; there is nothing to define
            val crop = spec.crop
            val stageCount = crop?.let { it.stages ?: countStages(spec) }
            if (stageCount != null) {
                stages[spec.id.asString()] = stageCount
                if (crop.stages == null && stageCount == 0)
                    missing += "${spec.id.asString()}: crop without ${spec.model.asString()}_stage_0 (a crop whose textures are generated needs crop(stages = n))"
            }
            writeCustomModels(spec, stageCount ?: 0)
        }

        writeMirror(hosts)
        writeSignGuis()

        if (missing.isNotEmpty()) {
            builder.logger.warn(buildString {
                appendLine("Host engine: ${missing.size} model(s) referenced by custom blocks are not in the pack (the block draws its base model instead):")
                missing.take(30).forEach { appendLine("  $it") }
            })
        }
        HostLookup.install(
            HostLookup.Data(
                blockstates = blockstates,
                items = items,
                stages = stages,
                hosts = blockstates.keys,
                particles = particles
            )
        )
        builder.logger.info(
            "Host engine: ${BlockRegistry.all().size} block(s), ${blockstates.size} host(s) hidden, ${items.size} display definition(s)"
        )
    }

    // -- empty.png --------------------------------------------------------------------

    private fun writeEmptyTexture() {
        val image = BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB) // all pixels 0x00000000
        builder.writeImage(
            ResourcePath(ResourceType.Texture, DisplayIds.ENGINE_NAMESPACE, "block/empty"),
            image
        )
    }

    // -- hidden hosts -----------------------------------------------------------------

    private fun hideHost(name: String) {
        val path = ResourcePath.of(ResourceType.BlockStateDefinition, "minecraft:$name")
        val original = stateContent.getVanilla(path) ?: return
        val hiddenModels = HashMap<ResourcePath<ResourceType.Model>, ResourcePath<ResourceType.Model>>()

        fun hide(model: BlockStateDefinition.Model): BlockStateDefinition.Model {
            val hidden = hiddenModels.getOrPut(model.model) { createHiddenModel(name, model.model) }
            return model.copy(model = hidden)
        }

        val variants = original.variants.mapValuesTo(LinkedHashMap()) { [unused, models] -> models.map(::hide) }
        val multipart = original.multipart.map { it.copy(apply = it.apply.map(::hide)) }
        stateContent[path] = BlockStateDefinition(variants, multipart)
    }

    private fun createHiddenModel(host: String, original: ResourcePath<ResourceType.Model>): ResourcePath<ResourceType.Model> {
        val key = Key.key(original.namespace(), original.path)
        val hidden = ResourcePath(ResourceType.Model, DisplayIds.ENGINE_NAMESPACE, DisplayIds.hostModel(host, key).value())

        val empty = Model.Texture(DisplayIds.EMPTY_TEXTURE.asString())
        val textures = LinkedHashMap<String, Model.Texture>()
        textures["particle"] = empty
        var parent: ResourcePath<ResourceType.Model>? = original
        var guard = 0
        while (parent != null && guard++ < 16) {
            val model = modelContent[parent]
            model?.textures?.keys?.forEach { textures[it] = empty }
            parent = model?.parent
        }
        modelContent[hidden] = Model(parent = original, textures = textures)
        modelContent.rememberUsage(hidden)
        return hidden
    }

    // -- vanilla mirror ---------------------------------------------------------------

    private fun writeMirror(hosts: Set<BlockType>) {
        val seen = HashSet<Key>()
        for (host in hosts) {
            for (part in BlockStateMap.allParts(host.key.value())) {
                val model = DisplayIds.vanillaModel(part)
                val modelPath = ResourcePath.of(ResourceType.Model, model.asString())
                if (seen.add(model)) {
                    val item = DisplayIds.mirrorItem(model)
                    itemContent[ResourcePath.of(ResourceType.ItemModelDefinition, item.asString())] =
                        ItemModelDefinition(ItemModel.Default(modelPath))
                    items += item.asString()
                    writeParticle(item, modelPath)
                }
                if (DisplayIds.needsBake(part)) bakeMirror(model, modelPath, part)
            }
        }
    }

    private fun bakeMirror(model: Key, path: ResourcePath<ResourceType.Model>, part: BlockStateMap.Part) {
        val x = DisplayIds.norm(part.xRot)
        val y = DisplayIds.norm(part.yRot)
        val bakedKey = DisplayIds.bakedModel(model, x, y)
        val bakedItem = DisplayIds.mirrorItem(bakedKey)
        if (bakedItem.asString() in items) return
        val bakedPath = modelPath(bakedKey)
        if (modelContent.getCustom(bakedPath) == null) {
            val base = modelContent[path] ?: return
            var builder = ModelBuilder(base)
            if (x != 0) builder = builder.rotateX(Rotations.novaX(x), true)
            if (y != 0) builder = builder.rotateY(Rotations.novaY(y), true)
            modelContent[bakedPath] = builder.build(modelContent)
        }
        itemContent[ResourcePath.of(ResourceType.ItemModelDefinition, bakedItem.asString())] =
            ItemModelDefinition(ItemModel.Default(bakedPath))
        modelContent.rememberUsage(bakedPath)
        items += bakedItem.asString()
        writeParticle(bakedItem, bakedPath)
    }

    // -- custom blocks ----------------------------------------------------------------

    private fun countStages(spec: xyz.xenondevs.nova.world.block.host.BlockSpec): Int {
        var count = 0
        while (modelContent.getCustom(modelPath(Pieces.modelKey(spec, spec.modelName, count))) != null) count++
        return count
    }

    private fun writeCustomModels(spec: xyz.xenondevs.nova.world.block.host.BlockSpec, stages: Int) {
        val wantedList = Pieces.customModelsOf(spec, stages)
        var firstWritten: ResourcePath<ResourceType.Model>? = null
        for (wanted in wantedList) {
            val path = modelPath(wanted.model)
            if (modelContent.getCustom(path) == null && spec.textures.isNotEmpty()) generate(spec, wanted, path)
            if (modelContent.getCustom(path) == null) {
                missing += "${spec.id.asString()}: ${wanted.model.asString()}"
                continue
            }
            if (firstWritten == null) firstWritten = path
            define(wanted.model, path)
            val part = wanted.part
            if (part != null && DisplayIds.needsBake(part)) bake(wanted.model, path, part)
        }
        val basePath = modelPath(spec.model)
        if (spec.textures.isNotEmpty() && modelContent[basePath] == null) {
            generateItemFallback(spec, basePath, firstWritten)
        }
    }

    private fun generateItemFallback(
        spec: xyz.xenondevs.nova.world.block.host.BlockSpec,
        target: ResourcePath<ResourceType.Model>,
        firstWritten: ResourcePath<ResourceType.Model>?
    ) {
        val parentKey = when (spec.shape) {
            xyz.xenondevs.nova.world.block.host.BlockShape.FENCE -> "minecraft:block/fence_inventory"
            xyz.xenondevs.nova.world.block.host.BlockShape.WALL -> "minecraft:block/wall_inventory"
            xyz.xenondevs.nova.world.block.host.BlockShape.BUTTON -> "minecraft:block/button_inventory"
            xyz.xenondevs.nova.world.block.host.BlockShape.PANE -> "minecraft:block/template_glass_pane_post"
            else -> firstWritten?.let { "${it.namespace}:${it.path}" } ?: return
        }
        val parentPath = ResourcePath.of(ResourceType.Model, parentKey)
        val slots = LinkedHashSet<String>()
        var cur: ResourcePath<ResourceType.Model>? = parentPath
        var guard = 0
        while (cur != null && guard++ < 16) {
            val model = modelContent[cur] ?: break
            slots += model.textures.keys
            cur = model.parent
        }
        val fallback = spec.textures["all"] ?: spec.textures["texture"] ?: spec.textures["side"] ?: spec.textures.values.first()
        val textures = LinkedHashMap<String, Model.Texture>()
        for (slot in slots) {
            val value = spec.textures[slot] ?: fallback
            textures[slot] = Model.Texture(value.replace("{stage}", "0"), spec.translucent)
        }
        modelContent[target] = Model(parent = parentPath, textures = textures)
        define(spec.model, target)
    }

    /**
     * Generates a model the addon did not author: the vanilla model of the state it stands for,
     * with the block's textures. Geometry, display transforms and uv come from vanilla through the
     * parent link, so a generated stairs block is exactly vanilla's stairs.
     *
     * A flower pot's generated `potted_*` models keep the vanilla texture of every slot the block
     * did not name: the pot gets the custom texture, the plant and the dirt stay vanilla.
     */
    private fun generate(spec: xyz.xenondevs.nova.world.block.host.BlockSpec, wanted: Wanted, target: ResourcePath<ResourceType.Model>) {
        val part = wanted.part ?: baseOf(spec, wanted.host) ?: return
        val vanilla = ResourcePath(ResourceType.Model, "minecraft", "block/${part.model}")
        val slots = LinkedHashSet<String>()
        val vanillaTextures = HashMap<String, Model.Texture>()
        var parent: ResourcePath<ResourceType.Model>? = vanilla
        var guard = 0
        while (parent != null && guard++ < 16) {
            val model = modelContent[parent] ?: break
            model.textures.forEach { [slot, texture] -> slots += slot; vanillaTextures.putIfAbsent(slot, texture) }
            parent = model.parent
        }
        if (slots.isEmpty()) return

        // Double slabs map to full-cube vanilla blocks (`warped_planks`, `stone_bricks`, ...) with only an `all` slot.
        // If the slab specifies distinct `top`/`bottom`/`side` textures without `all`, use `cube_bottom_top` instead
        // so double slabs keep seamless top/bottom/side texture continuity with half slabs.
        val isDoubleSlabWithSides = spec.shape == xyz.xenondevs.nova.world.block.host.BlockShape.SLAB &&
            "all" !in spec.textures && "texture" !in spec.textures &&
            ("top" in spec.textures || "bottom" in spec.textures) &&
            "top" !in slots && "bottom" !in slots
        if (isDoubleSlabWithSides) {
            val side = spec.textures["side"] ?: spec.textures.values.first()
            val top = spec.textures["top"] ?: side
            val bottom = spec.textures["bottom"] ?: top
            val particle = spec.textures["particle"] ?: side
            modelContent[target] = Model(
                parent = ResourcePath(ResourceType.Model, "minecraft", "block/cube_bottom_top"),
                textures = mapOf(
                    "top" to Model.Texture(top.replace("{stage}", wanted.age.toString()), spec.translucent),
                    "bottom" to Model.Texture(bottom.replace("{stage}", wanted.age.toString()), spec.translucent),
                    "side" to Model.Texture(side.replace("{stage}", wanted.age.toString()), spec.translucent),
                    "particle" to Model.Texture(particle.replace("{stage}", wanted.age.toString()), spec.translucent)
                )
            )
            return
        }

        val fallback = spec.textures["all"] ?: spec.textures["texture"] ?: spec.textures["side"] ?: spec.textures.values.first()
        val textures = LinkedHashMap<String, Model.Texture>()
        for (slot in slots) {
            val custom = spec.textures[slot]
            if (custom != null) {
                textures[slot] = Model.Texture(custom.replace("{stage}", wanted.age.toString()), spec.translucent)
            } else if (spec.shape == xyz.xenondevs.nova.world.block.host.BlockShape.FLOWER_POT && slot != "particle") {
                // the plant (and the dirt) of a potted pot stay vanilla
                vanillaTextures[slot]?.let { textures[slot] = it }
            }
            if (slot !in textures) textures[slot] = Model.Texture(fallback.replace("{stage}", wanted.age.toString()), spec.translucent)
        }
        modelContent[target] = Model(parent = vanilla, textures = textures)
    }

    /** The vanilla part whose renamed model is the block's base model (the plain, un-suffixed one). */
    private fun baseOf(spec: xyz.xenondevs.nova.world.block.host.BlockSpec, host: BlockType): BlockStateMap.Part? {
        val parts = BlockStateMap.allParts(host.key.value())
        return parts.firstOrNull { ModelNames.rename(it.model, host.key.value(), Pieces.baseName(spec, host)) == Pieces.baseName(spec, host) }
            ?: parts.firstOrNull()
    }

    private fun define(model: Key, path: ResourcePath<ResourceType.Model>) {
        val item = DisplayIds.customItem(model)
        if (!items.add(item.asString())) return
        itemContent[ResourcePath.of(ResourceType.ItemModelDefinition, item.asString())] =
            ItemModelDefinition(ItemModel.Default(path))
        modelContent.rememberUsage(path)
        writeParticle(item, path)
    }

    // -- particle items ---------------------------------------------------------------

    /**
     * The particle item of a display item. The client tints a terrain particle (`TerrainParticle`: `rCol = gCol =
     * bCol = 0.6`), while an `item` particle is drawn untinted, so the block's particle texture is written again with
     * its colour multiplied by 0.6, and an item whose model holds only that texture as `particle` gives the very
     * fragment colour of a vanilla block's particles.
     */
    private fun writeParticle(item: Key, modelPath: ResourcePath<ResourceType.Model>) {
        val sprite = particleSprite(modelPath) ?: return
        val model = particleTextures.getOrPut(sprite) { darken(sprite) } ?: return
        val particleItem = DisplayIds.particleItem(item)
        itemContent[ResourcePath.of(ResourceType.ItemModelDefinition, particleItem.asString())] =
            ItemModelDefinition(ItemModel.Default(model))
        modelContent.rememberUsage(model)
        particles += item.asString()
    }

    /** The `particle` texture of a model, through its parents and `#slot` references. */
    private fun particleSprite(path: ResourcePath<ResourceType.Model>): String? {
        val model = modelContent[path]?.flattened(modelContent) ?: return null
        var value = model.textures["particle"]?.sprite ?: return null
        var guard = 0
        while (value.startsWith("#") && guard++ < 16) value = model.textures[value.substring(1)]?.sprite ?: return null
        return value.takeUnless { it.startsWith("#") || it.isBlank() }
    }

    // -- sign editor guis -----------------------------------------------------------------

    /**
     * The sign editor draws its small sign in the *host's* gui silhouette (`gui/signs/<wood>.png`, warped's or crimson's
     * for the engine's signs). Each gui-bearing sign's silhouette is written over the host's, so the editor
     * shows the custom sign's own texture; with more than one sign on the host, the lowest id's wins.
     */
    private fun writeNovaCubeParticles() {
        for (spec in BlockRegistry.allNova()) {
            val particleKey = xyz.xenondevs.nova.world.block.host.nova.NovaCubes.particleItems[spec.id]?.key ?: continue
            val built = xyz.xenondevs.nova.world.block.host.nova.NovaCubes.baseModel(spec) { modelContent[it] }.build(modelContent)
            var sprite = built.textures["particle"]?.sprite
            var guard = 0
            while (sprite != null && sprite.startsWith("#") && guard++ < 16) sprite = built.textures[sprite.substring(1)]?.sprite
            val dark = sprite?.takeUnless { it.startsWith("#") || it.isBlank() }?.let { s ->
                particleTextures.getOrPut(s) { darken(s) }
            }
            val fallback = ResourcePath(ResourceType.Model, spec.model.namespace(), spec.model.value())
            val target = dark ?: fallback
            itemContent[ResourcePath(ResourceType.ItemModelDefinition, particleKey.namespace(), particleKey.value())] =
                ItemModelDefinition(ItemModel.Default(target))
            modelContent.rememberUsage(target)
        }
    }

    private fun writeChestTextures() {
        val chests = BlockRegistry.all()
            .filter { it.shape == xyz.xenondevs.nova.world.block.host.BlockShape.CHEST && it.chestTexture != null }
            .sortedBy { it.id.asString() }
        if (chests.isEmpty()) return

        val bySlot = LinkedHashMap<String, MutableList<xyz.xenondevs.nova.world.block.host.BlockSpec>>()
        for (spec in chests) {
            val host = spec.hostPlacedKeys.firstOrNull()?.value() ?: "chest"
            val slot = when {
                host == "chest" -> "normal"
                host.endsWith("oxidized_copper_chest") -> "copper_oxidized"
                host.endsWith("weathered_copper_chest") -> "copper_weathered"
                host.endsWith("exposed_copper_chest") -> "copper_exposed"
                host.endsWith("copper_chest") -> "copper"
                host == "trapped_chest" -> "trapped"
                else -> "normal"
            }
            bySlot.getOrPut(slot) { ArrayList() } += spec
        }

        if ("normal" in bySlot) {
            for (suffix in listOf("", "_left", "_right")) {
                val vanillaNormal = builder.resolveVanilla("assets/minecraft/textures/entity/chest/normal$suffix.png")
                if (java.nio.file.Files.exists(vanillaNormal)) {
                    val trappedOut = builder.resolve(ResourcePath(ResourceType.ChestTexture, "minecraft", "trapped$suffix"))
                    java.nio.file.Files.createDirectories(trappedOut.parent)
                    java.nio.file.Files.copy(vanillaNormal, trappedOut, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }

        for ([slot, specs] in bySlot) {
            val chosen = specs.first()
            if (specs.size > 1) {
                builder.logger.warn(
                    "Host engine: ${specs.size} chest blocks share the minecraft:$slot entity chest slot (${specs.joinToString { it.id.asString() }}); " +
                        "placed blocks show ${chosen.id.asString()}'s texture (use distinct copper chest baseBlocks to separate worlds)"
                )
            }
            val tex = chosen.chestTexture!!
            for (suffix in listOf("", "_left", "_right")) {
                val src = builder.findOrNull(ResourcePath(ResourceType.ChestTexture, tex.namespace(), "${tex.value()}$suffix")) ?: continue
                val dst = builder.resolve(ResourcePath(ResourceType.ChestTexture, "minecraft", "$slot$suffix"))
                java.nio.file.Files.createDirectories(dst.parent)
                java.nio.file.Files.write(dst, java.nio.file.Files.readAllBytes(src))
            }
        }
    }

    private fun writeSignGuis() {
        val grouped = LinkedHashMap<String, MutableList<xyz.xenondevs.nova.world.block.host.BlockSpec>>()
        for (spec in BlockRegistry.all()) {
            if (spec.shape !in xyz.xenondevs.nova.world.block.host.BlockShape.SIGNS || spec.signGui == null) continue
            val primaryHost = spec.hostPlaced.firstOrNull()?.key?.value() ?: continue
            grouped.getOrPut(primaryHost) { ArrayList() } += spec
        }
        for ([primaryHost, specs] in grouped) {
            val hanging = primaryHost.contains("hanging_sign")
            val host = primaryHost.removeSuffix("_wall_hanging_sign").removeSuffix("_hanging_sign")
                .removeSuffix("_wall_sign").removeSuffix("_sign").lowercase()
            specs.sortBy { it.id.asString() }
            val spec = specs.first()
            if (specs.size > 1)
                builder.logger.info("Host engine: ${specs.size} sign blocks on $primaryHost name a gui silhouette; the editor shows ${spec.id.asString()}'s")
            val signGui = spec.signGui ?: continue
            val source = ResourcePath.of(ResourceType.Texture, signGui.asString())
            val file = builder.findOrNull(source)
            if (file == null) {
                builder.logger.warn("Host engine: gui texture ${signGui.asString()} of ${spec.id.asString()} not found, the editor keeps the host's")
                continue
            }
            val image = java.nio.file.Files.newInputStream(file).use { javax.imageio.ImageIO.read(it) }
            val target = ResourcePath.of(
                ResourceType.Texture, "minecraft:gui/${if (hanging) "hanging_signs" else "signs"}/$host"
            )
            builder.writeImage(target, image)
            builder.logger.info("Host engine: the $host sign editor shows ${spec.id.asString()}'s own silhouette")
        }
    }

    private fun darken(sprite: String): ResourcePath<ResourceType.Model>? {
        val source = runCatching { ResourcePath.of(ResourceType.Texture, sprite) }.getOrNull() ?: return null
        if (source.namespace == DisplayIds.ENGINE_NAMESPACE && source.path == "block/empty") return null
        val file = builder.findOrNull(source)
            ?: builder.resolveVanilla("assets/${source.namespace}/textures/${source.path}.png").takeIf { java.nio.file.Files.isRegularFile(it) }
            ?: return null
        // a pack path can be an in-memory (jimfs) path, where toFile() does not exist: ImageIO reads streams
        val image = runCatching { java.nio.file.Files.newInputStream(file).use { javax.imageio.ImageIO.read(it) } }.getOrNull() ?: return null
        val out = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) {
            val argb = image.getRGB(x, y)
            val a = argb ushr 24 and 0xFF
            val r = ((argb shr 16 and 0xFF) * 0.6f).toInt()
            val g = ((argb shr 8 and 0xFF) * 0.6f).toInt()
            val b = ((argb and 0xFF) * 0.6f).toInt()
            out.setRGB(x, y, (a shl 24) or (r shl 16) or (g shl 8) or b)
        }
        val name = "${source.namespace}/${source.path.removePrefix("block/").removePrefix("item/")}"
        val texture = ResourcePath(ResourceType.Texture, DisplayIds.ENGINE_NAMESPACE, "block/particle/$name")
        builder.writeImage(texture, out)
        // an animated texture keeps its animation: the particle shows its frames like the block's own
        val meta = file.resolveSibling(file.fileName.toString() + ".mcmeta")
        if (java.nio.file.Files.isRegularFile(meta)) {
            val target = builder.resolve(texture)
            java.nio.file.Files.copy(
                meta, target.resolveSibling(target.fileName.toString() + ".mcmeta"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        }
        val model = ResourcePath(ResourceType.Model, DisplayIds.ENGINE_NAMESPACE, "particle/$name")
        modelContent[model] = Model(textures = mapOf("particle" to Model.Texture(texture.asString())))
        return model
    }

    private fun bake(model: Key, path: ResourcePath<ResourceType.Model>, part: BlockStateMap.Part) {
        val x = DisplayIds.norm(part.xRot)
        val y = DisplayIds.norm(part.yRot)
        val bakedKey = DisplayIds.bakedModel(model, x, y)
        val bakedPath = modelPath(bakedKey)
        if (modelContent.getCustom(bakedPath) != null) return
        val base = modelContent[path] ?: return
        var builder = ModelBuilder(base)
        // Nova turns counter-clockwise where blockstate files turn clockwise, on both axes.
        if (x != 0) builder = builder.rotateX(Rotations.novaX(x), true)
        if (y != 0) builder = builder.rotateY(Rotations.novaY(y), true)
        modelContent[bakedPath] = builder.build(modelContent)
        define(bakedKey, bakedPath)
    }

    private fun modelPath(key: Key): ResourcePath<ResourceType.Model> =
        ResourcePath(ResourceType.Model, key.namespace(), key.value())

    object Registration {

        @InternalInit(stage = InternalInitStage.PRE_WORLD)
        fun register() {
            if (!HostLookup.load()) LOGGER.info("engine lookup: no previous pack build on disk")
            WailaIcons.loadChars()
        }
    }
}
