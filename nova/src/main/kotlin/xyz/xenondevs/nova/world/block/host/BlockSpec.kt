package xyz.xenondevs.nova.world.block.host

import xyz.xenondevs.nova.registry.EngineRegistry
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import org.bukkit.block.BlockType
import org.bukkit.block.PistonMoveReaction
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.registry.NovaItemBuilder
import xyz.xenondevs.nova.registry.RegistryEntry
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.world.block.NoteBlockInstrument
import xyz.xenondevs.nova.world.block.sound.SoundGroup
import xyz.xenondevs.nova.world.item.tool.VanillaToolCategories

/**
 * Description of one custom block. Immutable; built through
 * [EngineRegistry.block]'s DSL.
 *
 * There is no behaviour class per block. Everything a block *does* is what the
 * vanilla host of its [shape] does; a spec only says which models to draw and
 * what the block drops or grows into.
 *
 * The full cubes ([BlockShape.isNovaBlock]) have no host: they are real Nova blocks, and
 * [physical] gives them what a host would (hardness, tool, sounds, ...). [block] is the
 * Nova block then.
 *
 * @property id        block id, `namespace:name`
 * @property shape     the vanilla block the world physically holds
 * @property model     base model, `namespace:block/name`. The engine finds the per-state
 *                     models next to it with vanilla's own naming: a stairs block with the
 *                     base `block/ruby_stairs` uses `ruby_stairs_inner`, `ruby_stairs_outer`;
 *                     a crop adds `_stage_<n>`.
 * @property crop      growth data, or null for a block that never grows
 * @property displayScale uniform scale of the display, `1f` for the exact vanilla size
 * @property dropsSelf when false the block drops [drops] instead of its own item
 * @property drops     the drops when [dropsSelf] is false, given the growth age of the broken block
 * @property silkTouchDropsSelf with [drops] set, a silk touch tool still yields the block itself (ores)
 * @property stacked    the models are complete stages, not layers: only the model of the highest stage
 *                     is drawn (vanilla draws every lower petal model too). For pebbles, candles, etc.
 * @property experience experience dropped when a player breaks it with a tool that harvests it and
 *                     without silk touch (like ores)
 * @property textures  when not empty, every model the addon did not author is generated from the
 *                     vanilla model of that state: same geometry, these textures. Keys are the
 *                     vanilla texture slots (`all`, `top`, `side`, `bottom`, `end`, `texture`,
 *                     `cross`, ...), values texture keys. `all` / `texture` fill every slot not named.
 *                     In a crop a value may contain `{stage}`, replaced by the growth age.
 * @property particles     the engine draws this block's particles (break, mining, sprinting, landing) with its own model texture;
 *                        see [xyz.xenondevs.nova.world.block.host.BlockParticleEffects]
 * @property translucent  the generated models mark their textures `force_translucent`, as vanilla does for glass panes:
 *                     partly transparent pixels blend instead of being cut out (stained glass, ice, honey)
 * @property solidifiesInto a falling block that turns into this other block of the addon as soon as it touches
 *                     water, or lands in it (concrete powder). Needs a [BlockShape.FALLING] shape.
 * @property physical  hardness, tool, sounds and the rest of a Nova-backed cube; `null` for host-backed shapes
 */
class BlockSpec internal constructor(
    val id: Key,
    val shape: BlockShape,
    val model: Key,
    val crop: Crop?,
    val displayScale: Float,
    val dropsSelf: Boolean,
    val drops: ((age: Int) -> List<ItemStack>)?,
    val hidden: Boolean,
    val textures: Map<String, String> = emptyMap(),
    val experience: IntRange? = null,
    val silkTouchDropsSelf: Boolean = false,
    val stacked: Boolean = false,
    val solidifiesInto: Key? = null,
    val translucent: Boolean = false,
    val particles: Boolean = true,
    val physical: Physical? = null,
    /** The gui silhouette of a [BlockShape.SIGN]/[BlockShape.HANGING_SIGN] block, drawn in the sign editor. */
    val signGui: Key? = null,
    val chestTexture: Key? = null,
    /** Optional explicit vanilla host block key overriding [shape]'s default host. */
    val baseBlockKey: Key? = null,
    /** Optional container title for single [BlockShape.CHEST] blocks. */
    val chestTitle: Component? = null,
    /** Optional container title for double [BlockShape.CHEST] blocks. */
    val doubleChestTitle: Component? = null,
    internal val itemConfigure: (NovaItemBuilder.() -> Unit)? = null
) {
    /** Optional explicit vanilla host [BlockType] overriding [shape]'s default host. */
    val baseBlock: BlockType? get() = baseBlockKey?.let { org.bukkit.Registry.BLOCK.get(it) }

    /** Resolved title shown when a single custom chest is opened (falls back to `item.<ns>.<id>`). */
    val resolvedChestTitle: Component
        get() = chestTitle ?: Component.translatable("item.${id.namespace()}.${id.value()}")

    /** Resolved title shown when a double custom chest is opened (falls back to `container.nova.large_chest`). */
    val resolvedDoubleChestTitle: Component
        get() = doubleChestTitle ?: Component.translatable("container.nova.large_chest", resolvedChestTitle)

    /** The Nova item that places this block. */
    lateinit var item: RegistryEntry.Paper<ItemType>
        internal set

    /** The Nova block of a [Nova-backed cube][BlockShape.isNovaBlock], `null` for host-backed shapes. */
    var block: RegistryEntry.Paper<BlockType>? = null
        internal set

    /** True when the world holds this block as a real Nova block (see [BlockShape.isNovaBlock]). */
    val isNovaBlock: Boolean get() = shape.isNovaBlock

    /** Keys of every vanilla block state this block can hold in the world (`empty` for Nova cubes). */
    internal val hostPlacedKeys: Set<Key> by lazy {
        baseBlockKey?.let { BlockShape.placedKeysFor(it, shape) } ?: shape.placedKeys
    }

    /** Every vanilla [BlockType] this block can hold in the world (`empty` for Nova cubes). */
    val hostPlaced: Set<BlockType> by lazy {
        baseBlockKey?.let { key ->
            val reg = org.bukkit.Registry.BLOCK
            val out = BlockShape.placedKeysFor(key, shape).mapNotNullTo(LinkedHashSet()) { reg.get(it) }
            if (shape == BlockShape.FLOWER_POT) {
                for (bt in reg) if (bt.key.value().startsWith("potted_")) out += bt
            }
            out
        } ?: shape.placed
    }

    /** Vanilla item key the game places this block's host from. */
    internal val hostItemKey: Key? by lazy {
        baseBlockKey?.let { BlockShape.itemKeyFor(it, hostPlacedKeys) } ?: shape.hostItemKey
    }

    /** The vanilla item the game places this block's host from. */
    val hostItem: ItemType? by lazy {
        hostItemKey?.let { org.bukkit.Registry.ITEM.get(it) }
            ?: hostPlacedKeys.firstNotNullOfOrNull { org.bukkit.Registry.ITEM.get(it) }
    }

    /** Key of [item]. */
    val itemKey: Key get() = item.key

    /** A fresh stack of the placing item. */
    fun createItemStack(amount: Int = 1): ItemStack =
        item.get().createItemStack(amount)

    /** Model base without the `block/` folder, e.g. `ruby_stairs`. */
    val modelName: String get() = model.value().removePrefix("block/")

    /**
     * Growth of a plant.
     *
     * @property growthSeconds average seconds per growth step; the engine samples a plant every
     *                        5 seconds and grows it with the matching probability
     * @property stages       number of ages. `null` counts the `<model>_stage_<n>` models present in the pack.
     * @property minLight     least block light the plant needs to grow (0 = none)
     */
    class Crop(val growthSeconds: Double = 60.0, val stages: Int? = null, val minLight: Int = 0) {
        init {
            require(growthSeconds > 0.0) { "growthSeconds must be positive" }
            require(stages == null || stages >= 1) { "stages must be at least 1" }
        }
    }

    /**
     * What a host would give a block: the Nova block properties of a [Nova-backed cube][BlockShape.isNovaBlock].
     * The names are vanilla's (`BlockBehaviour.Properties`).
     *
     * @property hardness       destroy time; vanilla planks 2, stone 1.5, sand 0.5
     * @property resistance     explosion resistance
     * @property tools          tool categories that mine it fast (`VanillaToolCategories`)
     * @property tier           least tool tier that harvests it (`VanillaToolTiers`), `null` for any
     * @property requiresTool   without a fitting tool it drops nothing (stone, ores)
     * @property sounds         sound group, `null` for the shape's own (wood, sand for falling) — resolved on
     *                        registration, the classes cannot be read before the game is booted
     * @property instrument     the instrument of a note block on top of it, `null` for the shape's own (bass
     *                        guitar, snare drum for falling)
     * @property mapColor       vanilla map color id (`MapColor.id`: 2 sand, 11 stone, 13 wood, 60 raw iron, ...)
     * @property light          emitted light level, 0..15
     * @property igniteOdds     fire spread weight (vanilla planks 5, logs 5), 0 = never catches fire
     * @property burnOdds       fire consumption weight (vanilla planks 20, logs 5)
     * @property ignitedByLava  lava may light fire next to it
     * @property pistonReaction how pistons treat it
     * @property horizontalFacing the block faces the player who placed it, like glazed terracotta; the model is
     *                        turned the way vanilla turns glazed terracotta (`facing=south` is the unrotated model,
     *                        unless [facingOrigin] says another face is)
     * @property facingOrigin the face the unrotated model looks toward (glazed terracotta: south, an `orientable` model
     *                        such as a furnace or a pumpkin: north)
     * @property statePool    which of Nova's backing block state pools carries the block, see [StatePool]
     */
    class Physical(
        val hardness: Double,
        val resistance: Float,
        val tools: Set<Key>,
        val tier: Key?,
        val requiresTool: Boolean,
        val sounds: SoundGroup?,
        val instrument: NoteBlockInstrument?,
        val mapColor: Int,
        val light: Int,
        val igniteOdds: Int,
        val burnOdds: Int,
        val ignitedByLava: Boolean,
        val pistonReaction: PistonMoveReaction,
        val horizontalFacing: Boolean,
        val facingOrigin: org.bukkit.block.BlockFace = org.bukkit.block.BlockFace.SOUTH,
        val statePool: StatePool = StatePool.AUTO,
        val showBreakAnimation: Boolean = true
    )

    override fun toString(): String = "BlockSpec(${id.asString()}, $shape)"
}

/** DSL receiver of [EngineRegistry.block]. */
class BlockSpecBuilder internal constructor(
    private val id: Key,
    explicitShape: BlockShape? = null,
    initialBaseBlockKey: Key? = null
) {

    /**
     * Explicit [BlockShape] for this block (e.g. [BlockShape.STAIRS], [BlockShape.SLAB]). When also setting
     * [baseBlock], [baseBlock] must belong to this shape family (`shape.acceptsBaseBlock(baseBlock)`).
     */
    var shape: BlockShape? = explicitShape

    internal var baseBlockKey: Key? = initialBaseBlockKey

    /**
     * Explicit vanilla host block to place in the world (e.g. `BlockType.STONE_STAIRS`, `BlockType.OAK_SLAB`,
     * `BlockType.COBBLESTONE_WALL`), overriding [BlockShape]'s default host. When no [shape] was passed,
     * the shape is inferred automatically from [baseBlock]; when both are set, they must match.
     */
    var baseBlock: BlockType?
        get() = baseBlockKey?.let { org.bukkit.Registry.BLOCK.get(it) }
        set(value) { baseBlockKey = value?.key }

    /** Fluent setter linking [shape] with [baseBlock]. */
    fun setShape(shape: BlockShape): BlockSpecBuilder = apply { this.shape = shape }

    /** Fluent setter choosing any vanilla [BlockType] matching [shape] (or inferring [shape] when unset). */
    fun setBaseBlock(baseBlock: BlockType): BlockSpecBuilder = apply { this.baseBlockKey = baseBlock.key }

    /** Fluent setter choosing a vanilla block key matching [shape] (safe during `PRE_PACK` before registries boot). */
    fun setBaseBlock(baseBlock: io.papermc.paper.registry.TypedKey<BlockType>): BlockSpecBuilder = apply { this.baseBlockKey = baseBlock.key() }

    internal fun setBaseKey(key: Key): BlockSpecBuilder = apply { this.baseBlockKey = key }

    internal val resolvedShape: BlockShape
        get() {
            val s = shape
            val b = baseBlockKey
            if (s != null && b != null) {
                val inferred = BlockShape.inferFromKey(b)
                require(s.acceptsBaseKey(b)) {
                    "${id.asString()}: baseBlock ${b.asString()} has shape ${inferred.name}, which does not match shape ${s.name}"
                }
                return s
            }
            return s ?: b?.let(BlockShape::inferFromKey) ?: BlockShape.SOLID
        }

    /** Base model; defaults to `<id namespace>:block/<id path>`. */
    var model: String? = null

    var displayScale: Float = 1f

    /** Name of the placing item inside the namespace; defaults to the block's name (seeds, buckets, ... differ). */
    var itemName: String? = null

    /** With custom [drops], a silk touch tool still drops the block itself (ores). */
    var silkTouchDropsSelf: Boolean = false

    /** Draw only the highest stage of a stacking block (see [BlockSpec.stacked]). */
    var stacked: Boolean = false

    /**
     * Makes a [BlockShape.FALLING] block behave like concrete powder: it becomes this block (`name` or
     * `namespace:name`) when water touches it or it lands in water.
     */
    var solidifiesInto: String? = null

    /** Renders the generated models' textures translucent (glass panes, ice-like blocks); see [BlockSpec.translucent]. */
    var translucent: Boolean = false

    /**
     * Whether the engine draws the block's particles (default). The host is invisible, so the particles the client
     * makes itself (breaking, mining, sprinting, landing) would be invisible too; the engine sends item particles
     * wearing the block's own texture instead, see [BlockParticleEffects].
     */
    var particles: Boolean = true

    /** Hides the block item from the creative tab. */
    var hidden: Boolean = false

    /**
     * The gui silhouette of a [BlockShape.SIGN] (24x26, like `gui/signs/oak.png`) or
     * [BlockShape.HANGING_SIGN] (16x16, like `gui/hanging_signs/oak.png`) block, drawn in the sign
     * editor in the block's own texture. Without it the editor shows the host's silhouette, warped oak's.
     *
     * The host's gui texture serves every sign on it, so with more signs than one the engine gives the
     * editor the lowest sign's silhouette and logs a note; genuine host signs then show it too.
     */
    var signGui: String? = null

    /** Optional chest texture (under `textures/entity/chest/<name>.png`) for [BlockShape.CHEST]. */
    var chestTexture: String? = null

    /** Optional container title for single [BlockShape.CHEST] blocks. Defaults to `item.<ns>.<id>`. */
    var chestTitle: Component? = null

    /** Optional container title for double [BlockShape.CHEST] blocks. Defaults to `container.nova.large_chest`. */
    var doubleChestTitle: Component? = null

    // -- Nova-backed cubes ([BlockShape.isNovaBlock]) only; defaults are the vanilla block the shape stands for --

    private var physicalSet = false
    private var hardness: Double? = null
    private var resistance: Float? = null
    private var tools: Set<Key>? = null
    private var tier: Key? = null
    private var requiresTool: Boolean? = null
    private var ignite: Triple<Int, Int, Boolean>? = null

    /** Sound group of a Nova-backed cube. Default: wood for [BlockShape.SOLID] / [BlockShape.PILLAR], sand for [BlockShape.FALLING]. */
    var sounds: SoundGroup? = null
        set(value) { field = value; physicalSet = true }

    /** Instrument of a note block above a Nova-backed cube. Default: bass (wood), snare (falling). */
    var instrument: NoteBlockInstrument? = null
        set(value) { field = value; physicalSet = true }

    /** Vanilla map color id of a Nova-backed cube (`MapColor.id`). Default: 13 wood, 2 sand. */
    var mapColor: Int? = null
        set(value) { field = value; physicalSet = true }

    /** Light level a Nova-backed cube emits, 0..15. */
    var lightLevel: Int = 0
        set(value) { field = value; physicalSet = true }

    /** How pistons treat a Nova-backed cube. */
    var pistonReaction: PistonMoveReaction = PistonMoveReaction.MOVE
        set(value) { field = value; physicalSet = true }

    /** A Nova-backed cube faces the player who placed it and turns its model like glazed terracotta. */
    var horizontalFacing: Boolean = false
        set(value) { field = value; physicalSet = true }

    /**
     * The face the unrotated model of a [horizontalFacing] block looks toward. Glazed terracotta's model looks south
     * (the default); a model built on vanilla's `orientable` (a furnace, a carved pumpkin) looks north.
     */
    var facingOrigin: org.bukkit.block.BlockFace = org.bukkit.block.BlockFace.SOUTH
        set(value) { field = value; physicalSet = true }

    /** Which of Nova's backing block state pools carries a Nova-backed cube; see [StatePool]. */
    var statePool: StatePool = StatePool.AUTO
        set(value) { field = value; physicalSet = true }

    /** Whether mining cracks/break animations are rendered for a Nova-backed cube. */
    var showBreakAnimation: Boolean = true
        set(value) { field = value; physicalSet = true }

    /** Destroy time and explosion resistance of a Nova-backed cube (vanilla `strength(...)`). */
    @JvmOverloads
    fun strength(hardness: Double, resistance: Float = hardness.toFloat()) {
        this.hardness = hardness
        this.resistance = resistance
        physicalSet = true
    }

    /**
     * The tools that mine a Nova-backed cube fast ([categories], `VanillaToolCategories`), the least [tier]
     * that harvests it (`VanillaToolTiers`) and whether anything else gets no drops ([requiredForDrops]).
     */
    @JvmOverloads
    fun tool(vararg categories: Key, tier: Key? = null, requiredForDrops: Boolean = false) {
        tools = categories.toSet()
        this.tier = tier
        requiresTool = requiredForDrops
        physicalSet = true
    }

    /** Fire behaviour of a Nova-backed cube; weights as in vanilla `FireBlock` (planks 5/20, logs 5/5). */
    @JvmOverloads
    fun flammable(igniteOdds: Int, burnOdds: Int, ignitedByLava: Boolean = true) {
        ignite = Triple(igniteOdds, burnOdds, ignitedByLava)
        physicalSet = true
    }

    private val textures = LinkedHashMap<String, String>()
    private var crop: BlockSpec.Crop? = null
    private var dropsSelf: Boolean = true
    private var drops: ((age: Int) -> List<ItemStack>)? = null
    private var experience: IntRange? = null
    private var itemConfigure: (NovaItemBuilder.() -> Unit)? = null

    /**
     * Generates every model from the vanilla geometry of the host with these textures.
     * Slot names are vanilla's; see [BlockSpec.textures]. A bare texture fills all slots.
     */
    fun textures(vararg slots: Pair<String, String>) {
        for ([slot, texture] in slots) textures[slot] = qualify(texture)
    }

    /** Shortcut for `textures("all" to texture)`. */
    fun texture(texture: String) = textures("all" to texture)

    private fun qualify(texture: String): String =
        if (':' in texture) texture else "${id.namespace()}:$texture"

    /** Makes the block grow. [stages] defaults to the number of `_stage_<n>` models. */
    fun crop(growthSeconds: Double = 60.0, stages: Int? = null, minLight: Int = 0) {
        crop = BlockSpec.Crop(growthSeconds, stages, minLight)
    }

    /** Experience dropped when a player harvests the block without silk touch. */
    fun experience(min: Int, max: Int = min) {
        experience = min..max
    }

    /** Replaces the default "drops its own item". */
    fun drops(provider: (age: Int) -> List<ItemStack>) {
        dropsSelf = false
        drops = provider
    }

    /** Extra configuration applied to this block's registered [NovaItem][xyz.xenondevs.nova.world.item.NovaItem] (name, behaviors, stack size, lore, etc.). */
    fun item(configure: NovaItemBuilder.() -> Unit) {
        val prev = itemConfigure
        itemConfigure = if (prev == null) configure else { { prev(); configure() } }
    }

    internal val resolvedItemName: String? get() = itemName

    internal fun build(): BlockSpec {
        val shape = resolvedShape
        val raw = model ?: "${id.namespace()}:block/${id.value()}"
        val key = if (':' in raw) Key.key(raw) else Key.key(id.namespace(), raw)
        require(key.value().startsWith("block/")) {
            "model of ${id.asString()} must live in the block/ folder, got ${key.asString()}"
        }
        require(displayScale > 0f) { "displayScale of ${id.asString()} must be positive" }
        val solid = solidifiesInto?.let { if (':' in it) Key.key(it) else Key.key(id.namespace(), it) }
        require(solid == null || shape == BlockShape.FALLING) { "solidifiesInto of ${id.asString()} needs the FALLING shape" }
        require(!physicalSet || shape.isNovaBlock) {
            "${id.asString()}: strength, tool, sounds, instrument, mapColor, lightLevel, flammable, pistonReaction and horizontalFacing " +
                "belong to the full-cube shapes (SOLID, PILLAR, FALLING); a ${shape.name} block takes them from its host"
        }
        require(lightLevel in 0..15) { "lightLevel of ${id.asString()} must be within 0..15" }
        require(facingOrigin in setOf(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST)) {
            "${id.asString()}: facingOrigin must be one of the four horizontal faces"
        }
        require(!horizontalFacing || shape != BlockShape.PILLAR) { "${id.asString()}: a PILLAR turns by its axis, it cannot face horizontally too" }
        require(crop == null || !shape.isNovaBlock) { "${id.asString()}: a ${shape.name} block cannot grow" }
        val physical = if (shape.isNovaBlock) physical(shape) else null
        val signGui = signGui?.let { if (':' in it) Key.key(it) else Key.key(id.namespace(), it) }
        require(signGui == null || shape in BlockShape.SIGNS) {
            "${id.asString()}: signGui belongs to the SIGN and HANGING_SIGN shapes"
        }
        val resolvedChestTexture = chestTexture?.let { normalizeChestKey(id.namespace(), it) }
        require(resolvedChestTexture == null || shape == BlockShape.CHEST) {
            "${id.asString()}: chestTexture belongs to the CHEST shape"
        }
        require((chestTitle == null && doubleChestTitle == null) || shape == BlockShape.CHEST) {
            "${id.asString()}: chestTitle and doubleChestTitle belong to the CHEST shape"
        }
        return BlockSpec(id, shape, key, crop, displayScale, dropsSelf, drops, hidden, textures.toMap(), experience, silkTouchDropsSelf, stacked, solid, translucent, particles, physical, signGui, resolvedChestTexture, baseBlockKey, chestTitle, doubleChestTitle, itemConfigure)
    }

    /** The properties of a Nova-backed cube: what was set, the rest from the vanilla block the shape stands for. */
    private fun physical(shape: BlockShape): BlockSpec.Physical {
        val falling = shape == BlockShape.FALLING
        // SOLID: oak planks, PILLAR: oak log, FALLING: sand
        val [ignite, burn, lava] = ignite ?: when (shape) {
            BlockShape.SOLID -> Triple(5, 20, true)
            BlockShape.PILLAR -> Triple(5, 5, true)
            else -> Triple(0, 0, false)
        }
        return BlockSpec.Physical(
            hardness = hardness ?: if (falling) 0.5 else 2.0,
            resistance = resistance ?: if (falling) 0.5f else if (shape == BlockShape.SOLID) 3f else 2f,
            tools = tools ?: setOf(if (falling) VanillaToolCategories.SHOVEL else VanillaToolCategories.AXE),
            tier = tier,
            requiresTool = requiresTool ?: false,
            // the shape's own sounds/instrument are resolved on registration (NovaCubes): their classes
            // stand on the game's registries, which only exist once the server is booted
            sounds = sounds,
            instrument = instrument,
            mapColor = mapColor ?: if (falling) 2 else 13,
            light = lightLevel,
            igniteOdds = ignite,
            burnOdds = burn,
            ignitedByLava = lava,
            pistonReaction = pistonReaction,
            horizontalFacing = horizontalFacing,
            facingOrigin = facingOrigin,
            statePool = statePool,
            showBreakAnimation = showBreakAnimation
        )
    }
}

/**
 * Which of Nova's pools of backing block states carries a full cube.
 *
 * The pools are finite: a block that turns takes three (a pillar's axis) or four (a horizontal facing) states, one that
 * does not takes one. [AUTO] puts a turning block in the mushroom block pool (192 states, 64 per mushroom block) and
 * every other cube in the note block pool; an addon with many turning blocks names [NOTE] for the surplus.
 */
enum class StatePool { AUTO, MUSHROOM, NOTE }

private fun normalizeChestKey(defaultNs: String, raw: String): Key {
    val clean = raw.removeSuffix(".png")
    val colon = clean.indexOf(':')
    val ns = if (colon >= 0) clean.substring(0, colon) else defaultNs
    val path = if (colon >= 0) clean.substring(colon + 1) else clean
    val stripped = path.removePrefix("textures/").removePrefix("entity/chest/")
    return Key.key(ns, stripped)
}
