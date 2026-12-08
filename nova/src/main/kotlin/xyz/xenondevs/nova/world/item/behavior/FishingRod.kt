package xyz.xenondevs.nova.world.item.behavior

import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.stats.Stats
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.projectile.FishingHook
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.level.Level
import net.minecraft.world.level.gameevent.GameEvent
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.entity.FishHook
import org.bukkit.entity.Player
import org.bukkit.event.player.PlayerFishEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.ItemUse
import xyz.xenondevs.nova.world.InteractionResult
import xyz.xenondevs.nova.world.item.ItemAction
import net.minecraft.world.entity.player.Player as NmsPlayer
import net.minecraft.world.item.ItemStack as NmsStack

/**
 * Makes a Nova item cast and reel in like a fishing rod.
 *
 * Follows `FishingRodItem.use` step by step (read from the game's bytecode): reeling in an existing hook
 * calls `FishingHook.retrieve` and damages the stack by what the catch costs; otherwise a hook is cast with
 * the Lure and Luck of the Sea of *this stack's* enchantments, `PlayerFishEvent` (`FISHING`) is called and
 * the hook is spawned. Everything after that is the game's own: bites, loot tables, `PlayerFishEvent`,
 * pulling entities, durability.
 *
 * One thing vanilla ties to the real fishing rod item: the hook drops itself on every tick unless the player
 * holds exactly `Items.FISHING_ROD`. A Nova item is not that item, so the hook cast here is a [RodHook] that
 * lets the game see a vanilla rod in the hand for the duration of its own tick, and puts the Nova rod back
 * before anything else can look.
 *
 * Pair it with [Damageable] and [Enchantable] for durability and enchanting, and give the item a
 * model that reacts to `ConditionItemModelProperty.FishingRodCast` to show the cast state.
 */
object FishingRod : ItemBehavior by FishingRodBehavior() {

    /**
     * Creates a configurable [FishingRod] behavior with optional lure/luck bonuses, durability multiplier, and custom sounds.
     */
    @JvmOverloads
    fun configurable(
        lureBonusTicks: Int = 0,
        luckBonus: Int = 0,
        durabilityCostMultiplier: Int = 1,
        throwSound: net.kyori.adventure.key.Key? = null,
        retrieveSound: net.kyori.adventure.key.Key? = null
    ): ItemBehavior = FishingRodBehavior(lureBonusTicks, luckBonus, durabilityCostMultiplier, throwSound, retrieveSound)

}

private class FishingRodBehavior(
    private val lureBonusTicks: Int = 0,
    private val luckBonus: Int = 0,
    private val durabilityCostMultiplier: Int = 1,
    private val throwSound: net.kyori.adventure.key.Key? = null,
    private val retrieveSound: net.kyori.adventure.key.Key? = null
) : ItemBehavior {

    init {
        require(durabilityCostMultiplier >= 0) { "durabilityCostMultiplier must be non-negative" }
    }

    override fun use(itemStack: ItemStack, ctx: Context<ItemUse>): InteractionResult {
        val player = ctx[ItemUse.SOURCE_PLAYER] ?: return InteractionResult.Pass
        val hand = if (ctx[ItemUse.HELD_HAND] == EquipmentSlot.OFF_HAND) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
        val nms = (player as CraftPlayer).handle
        val level = nms.level()
        val stack = nms.getItemInHand(hand)

        val hook = nms.fishing
        if (hook != null) {
            if (!level.isClientSide) {
                val cost = hook.retrieve(stack, hand) * durabilityCostMultiplier
                if (cost > 0) stack.hurtAndBreak(cost, nms, hand.asEquipmentSlot())
            }
            val rPitch = 0.4f / (level.getRandom().nextFloat() * 0.4f + 0.8f)
            if (retrieveSound != null) {
                player.world.playSound(player.location, retrieveSound.asString(), org.bukkit.SoundCategory.NEUTRAL, 1.0f, rPitch)
            } else {
                level.playSound(null, nms.x, nms.y, nms.z, SoundEvents.FISHING_BOBBER_RETRIEVE, SoundSource.NEUTRAL, 1.0f, rPitch)
            }
            stack.causeUseVibration(nms, GameEvent.ITEM_INTERACT_FINISH)
        } else if (level is ServerLevel) {
            val lure = ((EnchantmentHelper.getFishingTimeReduction(level, stack, nms) * 20.0f).toInt() + lureBonusTicks).coerceAtLeast(0)
            val luck = (EnchantmentHelper.getFishingLuckBonus(level, stack, nms) + luckBonus).coerceAtLeast(0)
            val cast = RodHook(nms, level, luck, lure, stack.item)
            val event = PlayerFishEvent(player, null, cast.bukkitEntity as FishHook, hand.toBukkit(), PlayerFishEvent.State.FISHING)
            level.craftServer.pluginManager.callEvent(event)
            if (event.isCancelled) {
                nms.fishing = null
                return InteractionResult.Pass
            }
            val tPitch = 0.4f / (level.getRandom().nextFloat() * 0.4f + 0.8f)
            if (throwSound != null) {
                player.world.playSound(player.location, throwSound.asString(), org.bukkit.SoundCategory.NEUTRAL, 0.5f, tPitch)
            } else {
                level.playSound(null, nms.x, nms.y, nms.z, SoundEvents.FISHING_BOBBER_THROW, SoundSource.NEUTRAL, 0.5f, tPitch)
            }
            Projectile.spawnProjectile(cast, level, stack)
            nms.awardStat(Stats.ITEM_USED.get(stack.item))
            stack.causeUseVibration(nms, GameEvent.ITEM_INTERACT_START)
        }
        return InteractionResult.Success(swing = true, action = ItemAction.None)
    }

    /** The client shows the item as a fishing rod so that it holds it like one and animates the line. */
    override fun modifyClientSideItemType(player: Player?, server: ItemStack, client: ItemType): ItemType =
        ItemType.FISHING_ROD

    override fun toString(itemStack: ItemStack): String = "FishingRod"

    private fun InteractionHand.toBukkit(): EquipmentSlot =
        if (this == InteractionHand.OFF_HAND) EquipmentSlot.OFF_HAND else EquipmentSlot.HAND
}

/**
 * A fishing hook that survives a rod that is not `Items.FISHING_ROD`. For the duration of
 * `FishingHook.tick` the hand that holds [rod] holds a vanilla rod instead; the swap is undone in a
 * `finally`, before the tick returns, so the inventory is never seen in the swapped state.
 */
private class RodHook(owner: NmsPlayer, level: Level, luck: Int, lure: Int, private val rod: Item) :
        FishingHook(owner, level, luck, lure) {

        override fun tick() {
            val holder = playerOwner
            if (holder == null || level().isClientSide) {
                super.tick()
                return
            }
            val inventory = holder.inventory
            val swapped = ArrayList<Pair<Int, NmsStack>>(2)
            for (slot in intArrayOf(inventory.selectedSlot, Inventory.SLOT_OFFHAND)) {
                val held = inventory.getItem(slot)
                if (held.item === rod) {
                    swapped += slot to held
                    inventory.setItem(slot, NmsStack(Items.FISHING_ROD))
                }
            }
            try {
                super.tick()
            } finally {
                for ([slot, held] in swapped) inventory.setItem(slot, held)
            }
        }
}
