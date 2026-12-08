package xyz.xenondevs.nova.world.block.host.world

import org.bukkit.GameMode
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.TypedKey
import io.papermc.paper.registry.keys.tags.ItemTypeTagKeys
import org.bukkit.block.BlockType
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.world.block.blockType
import xyz.xenondevs.nova.world.item.itemType
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Ageable
import org.bukkit.block.data.Levelled
import org.bukkit.block.data.type.Beehive
import org.bukkit.block.data.type.Cake
import org.bukkit.block.data.type.Campfire
import org.bukkit.block.data.type.Candle
import org.bukkit.block.data.type.CaveVinesPlant
import org.bukkit.block.data.type.ChiseledBookshelf
import org.bukkit.block.data.type.Fence
import org.bukkit.block.data.type.Jukebox
import org.bukkit.block.data.type.RedstoneWire
import org.bukkit.block.data.type.RespawnAnchor
import org.bukkit.block.data.type.Shelf
import org.bukkit.block.data.type.Sign
import org.bukkit.block.data.type.Vault
import org.bukkit.block.data.type.WallSign
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.EquipmentSlot

/**
 * Which clicks on an interactable block vanilla *consumes* before the held item is used.
 *
 * Paper calls a block interactable as soon as its class declares `useItemOn` or
 * `useWithoutItem`, and a placement must then step aside so vanilla can still open the chest
 * or toggle the door. Many of those interactions hand the click straight back to the held
 * item (an iron door, a fence with no leashed mob, a cauldron and a block in hand...). Every
 * rule is a translation of the vanilla block class it names: `true` leaves the click to
 * vanilla, `false` lets the engine place its block.
 */
internal object BlockUseRules {

    private val GAME_MASTER = setOf(
        BlockType.COMMAND_BLOCK, BlockType.CHAIN_COMMAND_BLOCK, BlockType.REPEATING_COMMAND_BLOCK,
        BlockType.STRUCTURE_BLOCK, BlockType.JIGSAW, BlockType.TEST_BLOCK, BlockType.TEST_INSTANCE_BLOCK
    )
    private val CAULDRONS = setOf(
        BlockType.CAULDRON, BlockType.WATER_CAULDRON, BlockType.LAVA_CAULDRON, BlockType.POWDER_SNOW_CAULDRON
    )
    private val CAULDRON_ITEMS = setOf(
        ItemType.BUCKET, ItemType.WATER_BUCKET, ItemType.LAVA_BUCKET, ItemType.POWDER_SNOW_BUCKET,
        ItemType.GLASS_BOTTLE, ItemType.POTION, ItemType.SPLASH_POTION, ItemType.LINGERING_POTION
    )
    private val SIDES = listOf(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST)
    private val CANDLE_ITEMS by lazy {
        RegistryAccess.registryAccess().getRegistry(RegistryKey.ITEM).getTag(ItemTypeTagKeys.CANDLES)
    }

    fun consumesUse(event: PlayerInteractEvent): Boolean {
        val clicked = event.clickedBlock ?: return false
        val data = clicked.blockData
        val type = clicked.blockType
        val stack = event.item
        val emptyHand = stack == null || stack.isEmpty
        val held = if (emptyHand) ItemType.AIR else stack.itemType
        val mainHand = event.hand == EquipmentSlot.HAND
        val player = event.player

        // FenceBlock#useWithoutItem -> LeadItem.bindPlayerMobs: PASS unless a mob leashed by THIS player is in range.
        if (data is Fence) return leashed(player, clicked)

        // DoorBlock/TrapDoorBlock: only BlockSetType.IRON cannot be opened by hand and returns PASS.
        if (type == BlockType.IRON_DOOR || type == BlockType.IRON_TRAPDOOR) return false

        // RedStoneWireBlock: only a cross (4 arms) or a dot (0 arms) rewires itself.
        if (data is RedstoneWire) {
            val arms = SIDES.count { data.getFace(it) != RedstoneWire.Connection.NONE }
            return arms == 0 || arms == 4
        }

        // ChiseledBookShelfBlock: a click on the block's own facing always consumes.
        if (data is ChiseledBookshelf) return event.blockFace == data.facing

        // ShelfBlock#useItemOn: the off hand PASSes, a click off the facing PASSes, an unpowered
        // shelf with an empty hand only consumes when an item actually comes out.
        if (data is Shelf) {
            if (!mainHand || event.blockFace != data.facing) return false
            return !emptyHand || data.isPowered
        }

        // ComposterBlock: a compostable input under level 8, or a full bin, consumes.
        if (type == BlockType.COMPOSTER && data is Levelled) {
            return data.level >= data.maximumLevel || held.isCompostable
        }

        // RespawnAnchorBlock: glowstone charges it; otherwise only a charged anchor consumes.
        if (data is RespawnAnchor) {
            val charges = data.charges
            val max = data.maximumCharges
            if (held == ItemType.GLOWSTONE) return charges < max
            if (charges == 0) return false
            val offHand = player.inventory.itemInOffHand
            return charges >= max || offHand.isEmpty || offHand.itemType != ItemType.GLOWSTONE
        }

        // JukeboxBlock: a disc inside pops out, a disc in hand is inserted.
        if (data is Jukebox) return data.hasRecord() || held.isRecord

        // BeehiveBlock#useItemOn: shears or a bottle on a full hive harvests.
        if (data is Beehive) {
            return data.honeyLevel >= data.maximumHoneyLevel &&
                (held == ItemType.SHEARS || held == ItemType.GLASS_BOTTLE)
        }

        // CakeBlock: a candle on an unbitten cake is placed; otherwise eating consumes while the player can eat.
        if (data is Cake) {
            if (CANDLE_ITEMS.contains(TypedKey.create(RegistryKey.ITEM, held.key())) && data.bites == 0) return true
            return player.foodLevel < 20
        }

        // CandleCakeBlock: flint and steel / fire charge PASS to the item; anything else eats.
        if (type.key().value().endsWith("candle_cake")) {
            if (held == ItemType.FLINT_AND_STEEL || held == ItemType.FIRE_CHARGE) return false
            return player.foodLevel < 20
        }

        // CandleBlock#useItemOn: extinguishing needs an EMPTY hand, so a held item always PASSes.
        if (data is Candle) return false

        // SweetBerryBushBlock: bone meal on an unripe bush PASSes, age >= 2 harvests.
        if (type == BlockType.SWEET_BERRY_BUSH && data is Ageable) {
            if (held == ItemType.BONE_MEAL && data.age < data.maximumAge) return false
            return data.age > 1
        }

        // CaveVines: PASS without berries, harvest with them.
        if (data is CaveVinesPlant) return data.hasBerries()

        // Game master blocks PASS without rights.
        if (type in GAME_MASTER) return player.isOp || player.gameMode == GameMode.CREATIVE

        // PumpkinBlock: only shears carve.
        if (type == BlockType.PUMPKIN) return held == ItemType.SHEARS

        // TntBlock: flint and steel or a fire charge primes.
        if (type == BlockType.TNT) return held == ItemType.FLINT_AND_STEEL || held == ItemType.FIRE_CHARGE

        // CampfireBlock#useItemOn: only edible items are cooked.
        if (data is Campfire) return held.isEdible

        // VaultBlock#useItemOn: an item in hand consumes only while ACTIVE.
        if (data is Vault) return !emptyHand && data.vaultState == Vault.State.ACTIVE

        // AbstractCauldronBlock#useItemOn: only container items reach a consuming behaviour.
        if (type in CAULDRONS) return held in CAULDRON_ITEMS

        // LightBlock#useItemOn: only a light item continues.
        if (type == BlockType.LIGHT) return held == ItemType.LIGHT

        // SignBlock#useItemOn: only applicators (dyes, glow ink, ink sac, honeycomb) consume.
        // A custom item is never an applicator, vanilla PASSes and the held block is placed.
        if (data is Sign || data is WallSign) return false

        // FlowerPotBlock#useItemOn: only a pottable plant consumes; anything else PASSes to the item.
        if (type == BlockType.FLOWER_POT) return false

        // LecternBlock#useItemOn: only a book (and only onto an empty lectern) consumes.
        if (type == BlockType.LECTERN) return false

        // Containers, workstations, doors, gates, buttons, levers, flower pots, signs,
        // note blocks, bells, anvils... really do consume the click.
        return true
    }

    /** Leashable.leashableInArea: leashed entities of the player inside the 32-block box. */
    private fun leashed(player: Player, clicked: Block): Boolean {
        val center = clicked.location.add(0.5, 0.5, 0.5)
        return clicked.world.getNearbyEntities(center, 16.0, 16.0, 16.0).any {
            it is LivingEntity && it.isLeashed && it.leashHolder == player
        }
    }
}
