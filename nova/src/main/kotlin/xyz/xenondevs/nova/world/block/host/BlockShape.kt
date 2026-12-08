package xyz.xenondevs.nova.world.block.host

import net.kyori.adventure.key.Key
import org.bukkit.Registry
import org.bukkit.block.BlockType
import org.bukkit.inventory.ItemType

/**
 * The vanilla block a custom block physically *is*.
 *
 * A custom block is not emulated: the world holds a genuine vanilla block of the
 * shape's host type, placed by the game itself, so its state, neighbour updates,
 * collision, redstone, waterlogging and multi-part handling are vanilla's own.
 * The display layer only mirrors that block's live state onto the addon's models.
 *
 * Each entry names the blocks the game may produce for the shape ([placed]; a torch
 * becomes a wall torch against a wall, a vine grows a plant stem) and the item the
 * game places them from ([item]). Hosts are deliberately the least-built-with block
 * of their shape. Materials a server version lacks are skipped, never a startup error.
 *
 * There is deliberately no leaves shape: Nova reserves every leaf block for its own
 * state-backed blocks, so a leaf host would collide with them.
 *
 * The full cubes ([SOLID], [PILLAR], [FALLING]) are the exception: they are real Nova blocks ([isNovaBlock]),
 * because nothing a cube does needs a vanilla host.
 *
 * Hosts are only taken away from players when a block of the shape is registered:
 * the pack hides a host's own look (its blockstate points at a transparent
 * `empty.png`) only for shapes that are in use.
 */
enum class BlockShape(
    internal val placedNames: List<String>,
    internal val itemName: String = placedNames.first(),
    /** How the second cell of a two-cell block is found. */
    internal val partner: Partner = Partner.NONE,
    /** Gravity: handled by the engine ([Gravity]). */
    internal val gravity: Gravity = Gravity.NONE,
    /**
     * The block is a real Nova block (a `NovaBlock` of its own, state-backed model) instead of an identity on a
     * vanilla host. Only full cubes qualify: their whole behaviour (hardness, tool, sounds, drops, gravity) is
     * expressible as Nova block properties, so nothing of the host has to be borrowed.
     */
    internal val nova: Boolean = false,
    /**
     * The host keeps its own look: the pack does not hide it and the display layer draws nothing — the vanilla
     * block *is* the display, animated the vanilla way (a chest's lid, which no display entity can be). What the
     * shape lends such a block is its identity only: the block's own name, item and drops, a WAILA line, and the
     * rules of the engine that act on the host's type (the trapped chest system leaves such a chest alone).
     */
    internal val visibleHost: Boolean = false
) {
    /** A full cube; a real Nova block (see [isNovaBlock]). */
    SOLID(listOf("WARPED_PLANKS"), nova = true),
    /** A full cube with an axis, like logs; a real Nova block (see [isNovaBlock]). */
    PILLAR(listOf("WARPED_STEM"), nova = true),
    STAIRS(listOf("WARPED_STAIRS")),
    SLAB(listOf("WARPED_SLAB")),
    DOOR(listOf("WARPED_DOOR"), partner = Partner.VERTICAL),
    TRAPDOOR(listOf("WARPED_TRAPDOOR")),
    FENCE(listOf("WARPED_FENCE")),
    FENCE_GATE(listOf("WARPED_FENCE_GATE")),
    BUTTON(listOf("WARPED_BUTTON")),
    PRESSURE_PLATE(listOf("WARPED_PRESSURE_PLATE")),
    SIGN(listOf("WARPED_SIGN", "WARPED_WALL_SIGN")),
    HANGING_SIGN(listOf("WARPED_HANGING_SIGN", "WARPED_WALL_HANGING_SIGN")),
    /** A second sign host (crimson): the editor of each host draws its own gui, so a second sign gets its own menu texture. */
    SIGN_ALT(listOf("CRIMSON_SIGN", "CRIMSON_WALL_SIGN")),
    HANGING_SIGN_ALT(listOf("CRIMSON_HANGING_SIGN", "CRIMSON_WALL_HANGING_SIGN")),
    SHELF(listOf("WARPED_SHELF")),
    CHAIN(listOf("IRON_CHAIN")),
    BARS(listOf("IRON_BARS")),
    PANE(listOf("GLASS_PANE")),
    WALL(listOf("POLISHED_SULFUR_WALL", "MOSSY_STONE_BRICK_WALL")),
    CARPET(listOf("BROWN_CARPET")),
    /**
     * All three wear stages are the same family: vanilla's `ANVIL` item places the undamaged
     * block and wear steps through `ANVIL -> CHIPPED_ANVIL -> DAMAGED_ANVIL`, and the custom
     * anvil wears and re-models with it (its `_chipped`/`_damaged` models are generated from
     * vanilla's own damaged geometry when the addon does not author them).
     */
    ANVIL(listOf("ANVIL", "CHIPPED_ANVIL", "DAMAGED_ANVIL"), itemName = "ANVIL", gravity = Gravity.NATIVE),
    /** Sand-like full cubes; a real Nova block with Nova's own gravity (see [isNovaBlock]). */
    FALLING(listOf("BARRIER"), gravity = Gravity.MANUAL, nova = true),
    VINE(listOf("TWISTING_VINES", "TWISTING_VINES_PLANT")),
    PLANT(listOf("TORCHFLOWER")),
    TALL_PLANT(listOf("PEONY"), partner = Partner.VERTICAL),
    TORCH(listOf("SOUL_TORCH", "SOUL_WALL_TORCH")),
    LANTERN(listOf("SOUL_LANTERN")),
    SAPLING(listOf("WARPED_FUNGUS")),
    CAMPFIRE(listOf("SOUL_CAMPFIRE")),
    LEVER(listOf("LEVER")),
    LAMP(listOf("REDSTONE_LAMP")),
    BED(listOf("RED_BED"), partner = Partner.BED),
    CAKE(listOf("CAKE")),
    CANDLE(listOf("CANDLE")),
    LADDER(listOf("LADDER")),
    SCAFFOLDING(listOf("SCAFFOLDING"), gravity = Gravity.NATIVE),
    SEA_PICKLE(listOf("SEA_PICKLE")),
    TURTLE_EGG(listOf("TURTLE_EGG")),
    SNIFFER_EGG(listOf("SNIFFER_EGG")),
    DRAGON_EGG(listOf("DRAGON_EGG"), gravity = Gravity.NATIVE),
    HANGING_ROOTS(listOf("HANGING_ROOTS")),
    SPORE_BLOSSOM(listOf("SPORE_BLOSSOM")),
    HANGING_MOSS(listOf("PALE_HANGING_MOSS")),
    BIG_DRIPLEAF(listOf("BIG_DRIPLEAF", "BIG_DRIPLEAF_STEM")),
    SMALL_DRIPLEAF(listOf("SMALL_DRIPLEAF"), partner = Partner.VERTICAL),
    CHORUS(listOf("CHORUS_PLANT")),
    COCOA(listOf("COCOA"), itemName = "COCOA_BEANS"),
    DECORATED_POT(listOf("DECORATED_POT")),
    CONDUIT(listOf("CONDUIT")),
    BELL(listOf("BELL")),
    COBWEB(listOf("COBWEB")),
    PETALS(listOf("PINK_PETALS")),
    BERRY_BUSH(listOf("SWEET_BERRY_BUSH"), itemName = "SWEET_BERRIES"),
    DRIED_GHAST(listOf("DRIED_GHAST")),
    CREAKING_HEART(listOf("CREAKING_HEART")),
    SULFUR_SPIKE(listOf("SULFUR_SPIKE")),
    RESIN_CLUMP(listOf("RESIN_CLUMP")),
    LICHEN(listOf("GLOW_LICHEN")),
    WEEPING_VINES(listOf("WEEPING_VINES", "WEEPING_VINES_PLANT")),
    CAVE_VINES(listOf("CAVE_VINES", "CAVE_VINES_PLANT"), itemName = "GLOW_BERRIES"),
    DRIPSTONE(listOf("POINTED_DRIPSTONE"), gravity = Gravity.NATIVE),
    END_ROD(listOf("END_ROD")),
    CLUSTER(listOf("AMETHYST_CLUSTER")),
    LIGHTNING_ROD(listOf("LIGHTNING_ROD")),
    HOPPER(listOf("HOPPER")),
    COMPOSTER(listOf("COMPOSTER")),
    GRINDSTONE(listOf("GRINDSTONE")),
    LECTERN(listOf("LECTERN")),
    FLOWER_POT(listOf("FLOWER_POT")),
    LILY_PAD(listOf("LILY_PAD")),
    STONECUTTER(listOf("STONECUTTER")),
    CAULDRON(listOf("CAULDRON")),
    /**
     * A chest. The host is a genuine vanilla chest and stays visible — a chest's lid opens, and only the vanilla
     * block itself animates that — so the block is a real chest in every way: vanilla look, vanilla opening,
     * vanilla double formation, vanilla containers. What the shape adds is the identity (`BlockStore` id):
     * the block's own item and drops, its own name in WAILA, and the engine's chest rules — a Nova chest is the
     * one chest the trapped chest system leaves alone (see
     * [xyz.xenondevs.nova.world.block.host.world.TrappedChests]).
     */
    CHEST(listOf("CHEST"), visibleHost = true),
    RAIL(listOf("RAIL")),
    REDSTONE_WIRE(listOf("REDSTONE_WIRE"), itemName = "REDSTONE"),
    REPEATER(listOf("REPEATER")),
    COMPARATOR(listOf("COMPARATOR")),
    DAYLIGHT_DETECTOR(listOf("DAYLIGHT_DETECTOR")),
    OBSERVER(listOf("OBSERVER")),
    DISPENSER(listOf("DISPENSER")),
    PISTON(listOf("PISTON")),
    CRAFTER(listOf("CRAFTER")),
    TRIPWIRE_HOOK(listOf("TRIPWIRE_HOOK")),
    TRIPWIRE(listOf("TRIPWIRE"), itemName = "STRING"),
    BARREL(listOf("BARREL")),
    FURNACE(listOf("FURNACE")),
    BREWING_STAND(listOf("BREWING_STAND")),
    SHULKER_BOX(listOf("SHULKER_BOX")),
    ENDER_CHEST(listOf("ENDER_CHEST")),
    BANNER(listOf("BROWN_BANNER", "BROWN_WALL_BANNER")),
    HEAD(listOf("SKELETON_SKULL", "SKELETON_WALL_SKULL")),
    SNOW_LAYER(listOf("SNOW")),
    FARMLAND(listOf("FARMLAND")),
    DIRT_PATH(listOf("DIRT_PATH")),
    BAMBOO(listOf("BAMBOO")),
    CACTUS(listOf("CACTUS")),
    SUGAR_CANE(listOf("SUGAR_CANE")),
    KELP(listOf("KELP", "KELP_PLANT")),
    SEAGRASS(listOf("SEAGRASS")),
    CORAL(listOf("TUBE_CORAL")),
    CORAL_FAN(listOf("TUBE_CORAL_FAN", "TUBE_CORAL_WALL_FAN")),
    MOSSY_CARPET(listOf("PALE_MOSS_CARPET")),
    CHORUS_FLOWER(listOf("CHORUS_FLOWER")),
    SCULK_SENSOR(listOf("SCULK_SENSOR")),
    SCULK_SHRIEKER(listOf("SCULK_SHRIEKER")),
    SCULK_CATALYST(listOf("SCULK_CATALYST")),
    SCULK_VEIN(listOf("SCULK_VEIN")),
    CHISELED_BOOKSHELF(listOf("CHISELED_BOOKSHELF")),
    BEEHIVE(listOf("BEEHIVE")),
    COPPER_BULB(listOf("COPPER_BULB")),
    COPPER_GOLEM_STATUE(listOf("COPPER_GOLEM_STATUE")),
    RESPAWN_ANCHOR(listOf("RESPAWN_ANCHOR")),
    ENCHANTING_TABLE(listOf("ENCHANTING_TABLE")),
    END_PORTAL_FRAME(listOf("END_PORTAL_FRAME")),
    JUKEBOX(listOf("JUKEBOX")),
    LOOM(listOf("LOOM")),
    CARTOGRAPHY_TABLE(listOf("CARTOGRAPHY_TABLE")),
    SMITHING_TABLE(listOf("SMITHING_TABLE")),
    FLETCHING_TABLE(listOf("FLETCHING_TABLE")),
    TARGET(listOf("TARGET")),
    NETHER_WART(listOf("NETHER_WART")),
    PITCHER_CROP(listOf("PITCHER_CROP"), itemName = "PITCHER_POD", partner = Partner.VERTICAL),
    MANGROVE_PROPAGULE(listOf("MANGROVE_PROPAGULE")),
    SHELF_MUSHROOM(listOf("SHELF_MUSHROOM")),
    POTENT_SULFUR(listOf("POTENT_SULFUR")),
    HEAVY_CORE(listOf("HEAVY_CORE")),
    VAULT(listOf("VAULT")),
    TRIAL_SPAWNER(listOf("TRIAL_SPAWNER")),
    SPAWNER(listOf("SPAWNER")),
    BEACON(listOf("BEACON")),
    FROGSPAWN(listOf("FROGSPAWN")),
    VINE_WALL(listOf("VINE"));

    /** Every vanilla block key this shape stands for. Pure metadata, safe before registries load. */
    internal val placedKeys: Set<Key> by lazy {
        if (this == WALL) setOf(mcKey(placedNames.first()))
        else placedNames.mapTo(LinkedHashSet()) { mcKey(it) }
    }

    /** Every vanilla block the game can produce for this shape on this server version. */
    val placed: Set<BlockType> by lazy {
        if (this == WALL) {
            placedNames.firstNotNullOfOrNull { Registry.BLOCK.get(mcKey(it)) }?.let { setOf(it) } ?: emptySet()
        } else {
            val out = placedKeys.mapNotNullTo(LinkedHashSet()) { Registry.BLOCK.get(it) }
            if (this == FLOWER_POT) {
                for (bt in Registry.BLOCK) if (bt.key.value().startsWith("potted_")) out += bt
            }
            out
        }
    }

    /** Vanilla key of the item the game places this shape from. */
    internal val hostItemKey: Key? by lazy {
        val candidate = mcKey(itemName)
        if (!isBlockOnlyName(itemName.uppercase())) candidate
        else placedKeys.firstOrNull { !isBlockOnlyName(it.value().uppercase()) }
    }

    /** The vanilla item the game places this shape from. */
    val hostItem: ItemType? by lazy {
        hostItemKey?.let { Registry.ITEM.get(it) }
            ?: placedKeys.firstNotNullOfOrNull { if (!isBlockOnlyName(it.value().uppercase())) Registry.ITEM.get(it) else null }
    }

    /** True when this server version knows the host at all. */
    val isAvailable: Boolean get() = placed.isNotEmpty() && hostItem != null

    /**
     * True for the full-cube shapes ([SOLID], [PILLAR], [FALLING]). Their blocks are genuine Nova blocks: the world
     * holds the block itself (Nova backs its model with a note block or mushroom state), so Nova, WAILA, `/nova give`,
     * pick block and every plugin that asks Nova see them as Nova blocks. [placed] then only names the host older
     * versions used; a world saved by them is converted when its chunks load.
     */
    val isNovaBlock: Boolean get() = nova

    /** Default vanilla host block for this shape on the current server version. */
    fun defaultBaseBlock(): BlockType? = placed.firstOrNull()

    /**
     * Returns true if [baseBlock] belongs to this shape family and can be used with `setShape(this)` +
     * `setBaseBlock(baseBlock)`.
     */
    fun acceptsBaseBlock(baseBlock: BlockType): Boolean = acceptsBaseKey(baseBlock.key)

    fun acceptsBaseBlock(baseBlock: io.papermc.paper.registry.TypedKey<BlockType>): Boolean = acceptsBaseKey(baseBlock.key())

    internal fun acceptsBaseKey(baseKey: Key): Boolean {
        val inferred = inferFromKey(baseKey)
        if (inferred == this) return true
        return when (this) {
            SIGN_ALT -> inferred == SIGN
            HANGING_SIGN_ALT -> inferred == HANGING_SIGN
            SULFUR_SPIKE -> inferred == DRIPSTONE
            else -> false
        }
    }

    internal enum class Partner { NONE, VERTICAL, BED }
    internal enum class Gravity {
        NONE,
        /** The host falls by itself (anvil, dragon egg, scaffolding, pointed dripstone): the engine only follows the identity. */
        NATIVE,
        /** The host is inert (barrier): the engine makes it fall. */
        MANUAL
    }

    companion object {
        /** The sign shapes, one editor gui per host. */
        val SIGNS: List<BlockShape> by lazy { listOf(SIGN, SIGN_ALT, HANGING_SIGN, HANGING_SIGN_ALT) }

        private fun mcKey(name: String): Key = Key.key("minecraft", name.lowercase())

        private fun blockTypeOrNull(name: String): BlockType? =
            runCatching { Registry.BLOCK.get(mcKey(name)) }.getOrNull()

        private fun itemTypeOrNull(name: String): ItemType? =
            runCatching { Registry.ITEM.get(mcKey(name)) }.getOrNull()

        /** Shape of a default hardcoded vanilla block, or null when it is not one of the default hosts. */
        fun ofHost(blockType: BlockType): BlockShape? = ofHostKey(blockType.key)

        internal fun ofHostKey(key: Key): BlockShape? = byHostKey[key]

        /** Infers the [BlockShape] matching any vanilla [baseBlock] (e.g. `BlockType.STONE_STAIRS -> STAIRS`). */
        fun inferFrom(baseBlock: BlockType): BlockShape = inferFromKey(baseBlock.key)

        /** Infers the [BlockShape] matching a [TypedKey] without requiring Bukkit registries to be loaded. */
        fun inferFrom(baseBlock: io.papermc.paper.registry.TypedKey<BlockType>): BlockShape = inferFromKey(baseBlock.key())

        /** Infers the [BlockShape] from a vanilla [Key] without requiring Bukkit registries to be loaded. */
        fun inferFromKey(key: Key): BlockShape {
            ofHostKey(key)?.let { return it }
            val n = key.value().uppercase()
            return when {
                n.endsWith("_STAIRS") -> STAIRS
                n.endsWith("_SLAB") -> SLAB
                n.endsWith("_DOOR") -> DOOR
                n.endsWith("_TRAPDOOR") -> TRAPDOOR
                n.endsWith("_FENCE_GATE") -> FENCE_GATE
                n.endsWith("_FENCE") -> FENCE
                n.endsWith("_BUTTON") -> BUTTON
                n.endsWith("_PRESSURE_PLATE") -> PRESSURE_PLATE
                n.endsWith("_WALL_HANGING_SIGN") || n.endsWith("_HANGING_SIGN") -> HANGING_SIGN
                n.endsWith("_WALL_SIGN") || n.endsWith("_SIGN") -> SIGN
                n.endsWith("_WALL_BANNER") || n.endsWith("_BANNER") -> BANNER
                n.endsWith("_WALL_SKULL") || n.endsWith("_SKULL") || n.endsWith("_WALL_HEAD") || n.endsWith("_HEAD") -> HEAD
                n.endsWith("_SHELF") -> SHELF
                n.endsWith("_CHAIN") -> CHAIN
                n == "IRON_BARS" || n.endsWith("_BARS") -> BARS
                n == "GLASS_PANE" || n.endsWith("_GLASS_PANE") -> PANE
                n.endsWith("_WALL") -> WALL
                n == "PALE_MOSS_CARPET" -> MOSSY_CARPET
                n.endsWith("_CARPET") -> CARPET
                n == "ANVIL" || n == "CHIPPED_ANVIL" || n == "DAMAGED_ANVIL" -> ANVIL
                n.endsWith("_BED") -> BED
                n == "CAKE" -> CAKE
                n == "CANDLE" || n.endsWith("_CANDLE") -> CANDLE
                n == "SHULKER_BOX" || n.endsWith("_SHULKER_BOX") -> SHULKER_BOX
                n == "RAIL" || n.endsWith("_RAIL") -> RAIL
                n == "REDSTONE_WIRE" || n == "REDSTONE" -> REDSTONE_WIRE
                n == "REPEATER" -> REPEATER
                n == "COMPARATOR" -> COMPARATOR
                n == "DAYLIGHT_DETECTOR" -> DAYLIGHT_DETECTOR
                n == "OBSERVER" -> OBSERVER
                n == "DISPENSER" || n == "DROPPER" -> DISPENSER
                n == "PISTON" || n == "STICKY_PISTON" -> PISTON
                n == "CRAFTER" -> CRAFTER
                n == "TRIPWIRE_HOOK" -> TRIPWIRE_HOOK
                n == "TRIPWIRE" || n == "STRING" -> TRIPWIRE
                n == "CHEST" || n == "TRAPPED_CHEST" || (n.endsWith("_CHEST") && n != "ENDER_CHEST") -> CHEST
                n == "BARREL" -> BARREL
                n == "FURNACE" || n == "BLAST_FURNACE" || n == "SMOKER" -> FURNACE
                n == "BREWING_STAND" -> BREWING_STAND
                n == "ENDER_CHEST" -> ENDER_CHEST
                n == "SNOW" -> SNOW_LAYER
                n == "FARMLAND" -> FARMLAND
                n == "DIRT_PATH" -> DIRT_PATH
                n == "BAMBOO" || n == "BAMBOO_SAPLING" -> BAMBOO
                n == "CACTUS" -> CACTUS
                n == "SUGAR_CANE" -> SUGAR_CANE
                n == "KELP" || n == "KELP_PLANT" -> KELP
                n == "SEAGRASS" || n == "TALL_SEAGRASS" -> SEAGRASS
                n.endsWith("_CORAL_WALL_FAN") || n.endsWith("_CORAL_FAN") -> CORAL_FAN
                n.endsWith("_CORAL") -> CORAL
                n == "VINE" -> VINE_WALL
                n == "CHORUS_FLOWER" -> CHORUS_FLOWER
                n == "CHORUS_PLANT" -> CHORUS
                n == "SCULK_SENSOR" || n == "CALIBRATED_SCULK_SENSOR" -> SCULK_SENSOR
                n == "SCULK_SHRIEKER" -> SCULK_SHRIEKER
                n == "SCULK_CATALYST" -> SCULK_CATALYST
                n == "SCULK_VEIN" -> SCULK_VEIN
                n == "CHISELED_BOOKSHELF" -> CHISELED_BOOKSHELF
                n == "BEEHIVE" || n == "BEE_NEST" -> BEEHIVE
                n == "COPPER_BULB" || n.endsWith("_COPPER_BULB") -> COPPER_BULB
                n == "COPPER_GOLEM_STATUE" || n.endsWith("_COPPER_GOLEM_STATUE") -> COPPER_GOLEM_STATUE
                n == "RESPAWN_ANCHOR" -> RESPAWN_ANCHOR
                n == "ENCHANTING_TABLE" -> ENCHANTING_TABLE
                n == "END_PORTAL_FRAME" -> END_PORTAL_FRAME
                n == "JUKEBOX" -> JUKEBOX
                n == "LOOM" -> LOOM
                n == "CARTOGRAPHY_TABLE" -> CARTOGRAPHY_TABLE
                n == "SMITHING_TABLE" -> SMITHING_TABLE
                n == "FLETCHING_TABLE" -> FLETCHING_TABLE
                n == "TARGET" -> TARGET
                n == "NETHER_WART" -> NETHER_WART
                n == "PITCHER_CROP" || n == "PITCHER_POD" -> PITCHER_CROP
                n == "MANGROVE_PROPAGULE" -> MANGROVE_PROPAGULE
                n == "SHELF_MUSHROOM" -> SHELF_MUSHROOM
                n == "POTENT_SULFUR" -> POTENT_SULFUR
                n == "HEAVY_CORE" -> HEAVY_CORE
                n == "VAULT" -> VAULT
                n == "TRIAL_SPAWNER" -> TRIAL_SPAWNER
                n == "SPAWNER" -> SPAWNER
                n == "BEACON" -> BEACON
                n == "FROGSPAWN" -> FROGSPAWN
                n == "LADDER" -> LADDER
                n == "SCAFFOLDING" -> SCAFFOLDING
                n.endsWith("LANTERN") -> LANTERN
                n == "TORCH" || n.endsWith("_TORCH") -> TORCH
                n.endsWith("CAMPFIRE") -> CAMPFIRE
                n == "LEVER" -> LEVER
                n == "REDSTONE_LAMP" || n.endsWith("_LAMP") -> LAMP
                n == "FLOWER_POT" || n.startsWith("POTTED_") -> FLOWER_POT
                n == "CHEST" || n == "COPPER_CHEST" || (n.endsWith("_COPPER_CHEST") && n != "ENDER_CHEST") -> CHEST
                n == "TWISTING_VINES" || n == "TWISTING_VINES_PLANT" -> VINE
                n == "WEEPING_VINES" || n == "WEEPING_VINES_PLANT" -> WEEPING_VINES
                n == "CAVE_VINES" || n == "CAVE_VINES_PLANT" || n == "GLOW_BERRIES" -> CAVE_VINES
                n == "BIG_DRIPLEAF" || n == "BIG_DRIPLEAF_STEM" -> BIG_DRIPLEAF
                n == "SMALL_DRIPLEAF" -> SMALL_DRIPLEAF
                n == "SWEET_BERRY_BUSH" || n == "SWEET_BERRIES" -> BERRY_BUSH
                n == "COCOA" || n == "COCOA_BEANS" -> COCOA
                n == "HOPPER" -> HOPPER
                n == "COMPOSTER" -> COMPOSTER
                n == "GRINDSTONE" -> GRINDSTONE
                n == "LECTERN" -> LECTERN
                n == "LILY_PAD" -> LILY_PAD
                n == "STONECUTTER" -> STONECUTTER
                n == "CAULDRON" -> CAULDRON
                n == "BELL" -> BELL
                n == "CONDUIT" -> CONDUIT
                n == "END_ROD" -> END_ROD
                n == "DECORATED_POT" -> DECORATED_POT
                n == "COBWEB" -> COBWEB
                n == "SEA_PICKLE" -> SEA_PICKLE
                n == "TURTLE_EGG" -> TURTLE_EGG
                n == "SNIFFER_EGG" -> SNIFFER_EGG
                n == "DRAGON_EGG" -> DRAGON_EGG
                n == "POINTED_DRIPSTONE" -> DRIPSTONE
                n == "SULFUR_SPIKE" -> SULFUR_SPIKE
                n == "SPORE_BLOSSOM" -> SPORE_BLOSSOM
                n == "HANGING_ROOTS" -> HANGING_ROOTS
                n == "PALE_HANGING_MOSS" -> HANGING_MOSS
                n == "GLOW_LICHEN" -> LICHEN
                n == "RESIN_CLUMP" -> RESIN_CLUMP
                n == "DRIED_GHAST" -> DRIED_GHAST
                n == "CREAKING_HEART" -> CREAKING_HEART
                n == "AMETHYST_CLUSTER" || n.endsWith("_AMETHYST_BUD") -> CLUSTER
                n == "LIGHTNING_ROD" || n.endsWith("_LIGHTNING_ROD") -> LIGHTNING_ROD
                n == "PINK_PETALS" || n == "WILDFLOWERS" || n == "LEAF_LITTER" -> PETALS
                n == "SUNFLOWER" || n == "LILAC" || n == "ROSE_BUSH" || n == "PEONY" ||
                    n == "TALL_GRASS" || n == "LARGE_FERN" || n == "PITCHER_PLANT" -> TALL_PLANT
                n.endsWith("_SAPLING") || n.endsWith("_FUNGUS") || n == "AZALEA" || n == "FLOWERING_AZALEA" -> SAPLING
                n == "WHEAT" || n == "WHEAT_SEEDS" || n == "CARROTS" || n == "CARROT" ||
                    n == "POTATOES" || n == "POTATO" || n == "BEETROOTS" || n == "BEETROOT_SEEDS" ||
                    n == "MELON_STEM" || n == "MELON_SEEDS" || n == "PUMPKIN_STEM" || n == "PUMPKIN_SEEDS" ||
                    n == "TORCHFLOWER" || n == "TORCHFLOWER_CROP" || n == "TORCHFLOWER_SEEDS" ||
                    n == "DANDELION" || n == "POPPY" || n == "BLUE_ORCHID" || n == "ALLIUM" ||
                    n == "AZURE_BLUET" || n.endsWith("_TULIP") || n == "OXEYE_DAISY" || n == "CORNFLOWER" ||
                    n == "LILY_OF_THE_VALLEY" || n == "WITHER_ROSE" || n == "CACTUS_FLOWER" ||
                    n.endsWith("EYEBLOSSOM") || n == "SHORT_GRASS" || n == "FERN" || n == "DEAD_BUSH" ||
                    n == "BUSH" || n == "FIREFLY_BUSH" || n == "CRIMSON_ROOTS" || n == "WARPED_ROOTS" ||
                    n == "NETHER_SPROUTS" || n == "SHORT_DRY_GRASS" || n == "TALL_DRY_GRASS" ||
                    n == "RED_MUSHROOM" || n == "BROWN_MUSHROOM" -> PLANT
                n == "SAND" || n == "RED_SAND" || n == "GRAVEL" || n == "SUSPICIOUS_SAND" ||
                    n == "SUSPICIOUS_GRAVEL" || n.endsWith("_CONCRETE_POWDER") -> FALLING
                n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_STEM") || n.endsWith("_HYPHAE") ||
                    n.endsWith("BASALT") || n == "PURPUR_PILLAR" || n == "QUARTZ_PILLAR" || n == "DEEPSLATE" ||
                    n == "BONE_BLOCK" || n == "HAY_BLOCK" || n == "BAMBOO_BLOCK" || n == "STRIPPED_BAMBOO_BLOCK" -> PILLAR
                else -> SOLID
            }
        }

        /** Every vanilla block state type the game can place for a chosen [baseBlock] and [shape]. */
        fun placedFor(baseBlock: BlockType, shape: BlockShape): Set<BlockType> {
            val out = placedKeysFor(baseBlock.key, shape).mapNotNullTo(LinkedHashSet()) { Registry.BLOCK.get(it) }
            if (shape == FLOWER_POT) {
                for (bt in Registry.BLOCK) if (bt.key.value().startsWith("potted_")) out += bt
            }
            return out
        }

        /** Pure key-based computation of placed host blocks, safe before registries boot and in unit tests. */
        internal fun placedKeysFor(baseKey: Key, shape: BlockShape): Set<Key> {
            if (shape.nova) return emptySet()
            val out = LinkedHashSet<Key>(4)
            val n = baseKey.value().uppercase()
            when {
                n == "COCOA" || n == "COCOA_BEANS" -> out += mcKey("COCOA")
                n == "SWEET_BERRY_BUSH" || n == "SWEET_BERRIES" -> out += mcKey("SWEET_BERRY_BUSH")
                n == "CAVE_VINES" || n == "CAVE_VINES_PLANT" || n == "GLOW_BERRIES" -> {
                    out += mcKey("CAVE_VINES")
                    out += mcKey("CAVE_VINES_PLANT")
                }
                n == "REDSTONE_WIRE" || n == "REDSTONE" -> out += mcKey("REDSTONE_WIRE")
                n == "TRIPWIRE" || n == "STRING" -> out += mcKey("TRIPWIRE")
                n == "PITCHER_CROP" || n == "PITCHER_POD" -> out += mcKey("PITCHER_CROP")
                n == "TORCHFLOWER_CROP" || n == "TORCHFLOWER_SEEDS" -> out += mcKey("TORCHFLOWER_CROP")
                n == "WHEAT" || n == "WHEAT_SEEDS" -> out += mcKey("WHEAT")
                n == "CARROTS" || n == "CARROT" -> out += mcKey("CARROTS")
                n == "POTATOES" || n == "POTATO" -> out += mcKey("POTATOES")
                n == "BEETROOTS" || n == "BEETROOT_SEEDS" -> out += mcKey("BEETROOTS")
                n == "MELON_STEM" || n == "MELON_SEEDS" -> out += mcKey("MELON_STEM")
                n == "PUMPKIN_STEM" || n == "PUMPKIN_SEEDS" -> out += mcKey("PUMPKIN_STEM")
                n == "KELP" || n == "KELP_PLANT" -> {
                    out += mcKey("KELP")
                    out += mcKey("KELP_PLANT")
                }
                n == "SEAGRASS" || n == "TALL_SEAGRASS" -> {
                    out += mcKey("SEAGRASS")
                    out += mcKey("TALL_SEAGRASS")
                }
                n == "BAMBOO" || n == "BAMBOO_SAPLING" -> {
                    out += mcKey("BAMBOO")
                    out += mcKey("BAMBOO_SAPLING")
                }
                n == "ANVIL" || n == "CHIPPED_ANVIL" || n == "DAMAGED_ANVIL" -> {
                    out += mcKey("ANVIL")
                    out += mcKey("CHIPPED_ANVIL")
                    out += mcKey("DAMAGED_ANVIL")
                }
                n == "FLOWER_POT" || n.startsWith("POTTED_") -> {
                    out += mcKey("FLOWER_POT")
                }
                n.endsWith("_WALL_HANGING_SIGN") -> {
                    out += mcKey(n.replace("_WALL_HANGING_SIGN", "_HANGING_SIGN"))
                    out += baseKey
                }
                n.endsWith("_HANGING_SIGN") -> {
                    out += baseKey
                    out += mcKey(n.replace("_HANGING_SIGN", "_WALL_HANGING_SIGN"))
                }
                n.endsWith("_WALL_SIGN") -> {
                    out += mcKey(n.replace("_WALL_SIGN", "_SIGN"))
                    out += baseKey
                }
                n.endsWith("_SIGN") -> {
                    out += baseKey
                    out += mcKey(n.replace("_SIGN", "_WALL_SIGN"))
                }
                n.endsWith("_WALL_BANNER") -> {
                    out += mcKey(n.replace("_WALL_BANNER", "_BANNER"))
                    out += baseKey
                }
                n.endsWith("_BANNER") -> {
                    out += baseKey
                    out += mcKey(n.replace("_BANNER", "_WALL_BANNER"))
                }
                n.endsWith("_WALL_SKULL") -> {
                    out += mcKey(n.replace("_WALL_SKULL", "_SKULL"))
                    out += baseKey
                }
                n.endsWith("_SKULL") -> {
                    out += baseKey
                    out += mcKey(n.replace("_SKULL", "_WALL_SKULL"))
                }
                n.endsWith("_WALL_HEAD") -> {
                    out += mcKey(n.replace("_WALL_HEAD", "_HEAD"))
                    out += baseKey
                }
                n.endsWith("_HEAD") -> {
                    out += baseKey
                    out += mcKey(n.replace("_HEAD", "_WALL_HEAD"))
                }
                n.endsWith("_CORAL_WALL_FAN") -> {
                    out += mcKey(n.replace("_CORAL_WALL_FAN", "_CORAL_FAN"))
                    out += baseKey
                }
                n.endsWith("_CORAL_FAN") -> {
                    out += baseKey
                    out += mcKey(n.replace("_CORAL_FAN", "_CORAL_WALL_FAN"))
                }
                n.endsWith("_WALL_TORCH") -> {
                    out += mcKey(n.replace("_WALL_TORCH", "_TORCH"))
                    out += baseKey
                }
                n == "WALL_TORCH" -> {
                    out += mcKey("TORCH")
                    out += baseKey
                }
                n == "TORCH" -> {
                    out += baseKey
                    out += mcKey("WALL_TORCH")
                }
                n.endsWith("_TORCH") -> {
                    out += baseKey
                    out += mcKey(n.replace("_TORCH", "_WALL_TORCH"))
                }
                n == "TWISTING_VINES" || n == "TWISTING_VINES_PLANT" -> {
                    out += mcKey("TWISTING_VINES")
                    out += mcKey("TWISTING_VINES_PLANT")
                }
                n == "WEEPING_VINES" || n == "WEEPING_VINES_PLANT" -> {
                    out += mcKey("WEEPING_VINES")
                    out += mcKey("WEEPING_VINES_PLANT")
                }
                n == "BIG_DRIPLEAF" || n == "BIG_DRIPLEAF_STEM" -> {
                    out += mcKey("BIG_DRIPLEAF")
                    out += mcKey("BIG_DRIPLEAF_STEM")
                }
                else -> out += baseKey
            }
            return out
        }

        /** The vanilla item the game places [baseBlock] / [placed] from. */
        fun itemFor(baseBlock: BlockType, placed: Set<BlockType>): ItemType? =
            itemKeyFor(baseBlock.key, placed.mapTo(LinkedHashSet()) { it.key })?.let { Registry.ITEM.get(it) }

        internal fun itemKeyFor(baseKey: Key, placedKeys: Set<Key>): Key? {
            val n = baseKey.value().uppercase()
            return when {
                n == "COCOA" || n == "COCOA_BEANS" -> mcKey("COCOA_BEANS")
                n == "SWEET_BERRY_BUSH" || n == "SWEET_BERRIES" -> mcKey("SWEET_BERRIES")
                n == "CAVE_VINES" || n == "CAVE_VINES_PLANT" || n == "GLOW_BERRIES" -> mcKey("GLOW_BERRIES")
                n == "REDSTONE_WIRE" || n == "REDSTONE" -> mcKey("REDSTONE")
                n == "TRIPWIRE" || n == "STRING" -> mcKey("STRING")
                n == "PITCHER_CROP" || n == "PITCHER_POD" -> mcKey("PITCHER_POD")
                n == "TORCHFLOWER_CROP" || n == "TORCHFLOWER_SEEDS" -> mcKey("TORCHFLOWER_SEEDS")
                n == "WHEAT" || n == "WHEAT_SEEDS" -> mcKey("WHEAT_SEEDS")
                n == "CARROTS" || n == "CARROT" -> mcKey("CARROT")
                n == "POTATOES" || n == "POTATO" -> mcKey("POTATO")
                n == "BEETROOTS" || n == "BEETROOT_SEEDS" -> mcKey("BEETROOT_SEEDS")
                n == "MELON_STEM" || n == "MELON_SEEDS" -> mcKey("MELON_SEEDS")
                n == "PUMPKIN_STEM" || n == "PUMPKIN_SEEDS" -> mcKey("PUMPKIN_SEEDS")
                n == "CHIPPED_ANVIL" || n == "DAMAGED_ANVIL" -> mcKey("ANVIL")
                n == "WALL_TORCH" -> mcKey("TORCH")
                n.endsWith("_WALL_BANNER") -> mcKey(n.replace("_WALL_BANNER", "_BANNER"))
                n.endsWith("_WALL_SKULL") -> mcKey(n.replace("_WALL_SKULL", "_SKULL"))
                n.endsWith("_WALL_HEAD") -> mcKey(n.replace("_WALL_HEAD", "_HEAD"))
                n.endsWith("_WALL_FAN") -> mcKey(n.replace("_WALL_FAN", "_FAN"))
                else -> placedKeys.firstOrNull { !isBlockOnlyName(it.value().uppercase()) }
                    ?: baseKey.takeUnless { isBlockOnlyName(n) }
            }
        }

        private fun isBlockOnlyName(name: String): Boolean =
            name == "AIR" ||
                name == "CAVE_AIR" ||
                name == "VOID_AIR" ||
                name == "WATER" ||
                name == "LAVA" ||
                name == "FIRE" ||
                name == "SOUL_FIRE" ||
                name == "WALL_TORCH" ||
                name == "SOUL_WALL_TORCH" ||
                name == "REDSTONE_WALL_TORCH" ||
                name == "COPPER_WALL_TORCH" ||
                name.endsWith("_WALL_TORCH") ||
                name.endsWith("_WALL_SIGN") ||
                name.endsWith("_WALL_HANGING_SIGN") ||
                name.endsWith("_PLANT") ||
                name.endsWith("_STEM") ||
                name.startsWith("POTTED_") ||
                name == "COCOA" ||
                name == "SWEET_BERRY_BUSH" ||
                name == "CARROTS" ||
                name == "POTATOES" ||
                name == "BEETROOTS" ||
                name == "TALL_SEAGRASS" ||
                name == "KELP_PLANT" ||
                name == "FROSTED_ICE" ||
                name == "BUBBLE_COLUMN" ||
                name == "MOVING_PISTON" ||
                name == "PISTON_HEAD" ||
                name == "NETHER_PORTAL" ||
                name == "END_PORTAL" ||
                name == "END_GATEWAY" ||
                name == "POWDER_SNOW" ||
                name == "TRIPWIRE" ||
                name == "REDSTONE_WIRE" ||
                name == "WALL_BANNER" ||
                name.endsWith("_WALL_BANNER") ||
                name.endsWith("_WALL_HEAD") ||
                name.endsWith("_WALL_SKULL") ||
                name.endsWith("_WALL_FAN") ||
                name == "ATTACHED_MELON_STEM" ||
                name == "ATTACHED_PUMPKIN_STEM" ||
                name == "BAMBOO_SAPLING" ||
                name == "PITCHER_CROP" ||
                name == "TORCHFLOWER_CROP" ||
                name == "CANDLE_CAKE" ||
                name.endsWith("_CANDLE_CAKE") ||
                name.endsWith("_CAULDRON")

        private val byHostKey: Map<Key, BlockShape> by lazy {
            val map = HashMap<Key, BlockShape>()
            for (shape in entries) if (!shape.nova) {
                for (name in shape.placedNames) map.putIfAbsent(mcKey(name), shape)
            }
            map
        }
    }
}
