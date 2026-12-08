@file:Suppress("FunctionName")

package xyz.xenondevs.nova.world.item.behavior

import net.kyori.adventure.key.Key
import net.minecraft.core.Holder
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.stats.Stats
import net.minecraft.util.Mth
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.entity.projectile.arrow.ThrownTrident
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents
import net.minecraft.world.item.enchantment.EnchantmentHelper
import net.minecraft.world.phys.Vec3
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.orElse
import xyz.xenondevs.nova.config.entry
import xyz.xenondevs.nova.config.optionalEntry
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.ItemUse
import xyz.xenondevs.nova.util.asBukkitCopy
import xyz.xenondevs.nova.util.serverPlayer
import xyz.xenondevs.nova.util.unwrap
import xyz.xenondevs.nova.world.InteractionResult
import xyz.xenondevs.nova.world.item.ItemAction
import org.bukkit.entity.Trident as BukkitTrident

private const val MAX_USE_TICKS = 72000

/**
 * Creates a factory for [Trident] behaviors using the given values, if not specified otherwise in the item's config.
 *
 * @param power The speed the trident is thrown at.
 * Defaults to `2.5`, which is the speed of the vanilla trident.
 * Used when `power` is not specified in the item's config.
 *
 * @param minDrawTicks For how many ticks the trident has to be drawn before it can be thrown.
 * Defaults to `10`, which is the draw time of the vanilla trident.
 * Used when `min_draw_ticks` is not specified in the item's config.
 *
 * @param thrownModel The key of the item model that is displayed while the trident is in flight.
 * An item model definition that selects on the display context (as most trident definitions do) would show the flat sprite
 * of the trident, so this is usually a separate definition of the 3D model. If `null`, the item's own model is used.
 * Used when `thrown_model` is not specified in the item's config.
 *
 * @param scale Visual scale multiplier of the thrown trident display (`1.0` keeps the standard size).
 * Used when `scale` is not specified in the item's config.
 */
fun Trident(
    power: Float = 2.5f,
    minDrawTicks: Int = 10,
    thrownModel: Key? = null,
    scale: Float = 1f
) = ItemBehaviorFactory<Trident> { _, cfg ->
    Trident(
        cfg.entry(power, "power"),
        cfg.entry(minDrawTicks, "min_draw_ticks"),
        cfg.optionalEntry<Key>("thrown_model").orElse(thrownModel),
        cfg.entry(scale, "scale")
    )
}

/**
 * Makes the item throwable like the vanilla trident, with custom models.
 *
 * Releasing the item follows `TridentItem.releaseUsing`:
 * - at least [minDrawTicks] of drawing, then a throw with a fixed [power] that does not depend on how long the trident was drawn,
 * - Riptide only works in water or rain and never while riding,
 * - the throw sound comes from the enchantments' `minecraft:trident_sound` effect and falls back to `item.trident.throw`,
 * - the item is damaged by one point (which is free in creative mode),
 * - the projectile is a genuine vanilla [ThrownTrident], so damage, Impaling, Loyalty, Channeling, the hit and return sounds,
 *   despawning and picking up are all handled by the game.
 *
 * The client renders every thrown trident with a fixed texture, so the thrown trident is never shown to clients.
 * [ThrownTridentRenderer] displays the item's model in its place.
 *
 * The item should be shown to clients as a vanilla trident, as that is what makes the client hold it overhead and animate the draw.
 * This behavior does so by itself.
 *
 * @param power The speed the trident is thrown at.
 * @param minDrawTicks For how many ticks the trident has to be drawn before it can be thrown.
 * @param thrownModel The key of the item model that is displayed while the trident is in flight, or `null` to use the item's own model.
 * @param scale Visual scale multiplier of the thrown trident display.
 */
class Trident(
    power: Provider<Float>,
    minDrawTicks: Provider<Int>,
    thrownModel: Provider<Key?>,
    scale: Provider<Float> = xyz.xenondevs.commons.provider.provider(1f)
) : ItemBehavior {

    constructor(
        power: Provider<Float>,
        minDrawTicks: Provider<Int>,
        thrownModel: Provider<Key?>
    ) : this(power, minDrawTicks, thrownModel, xyz.xenondevs.commons.provider.provider(1f))

    /**
     * The speed the trident is thrown at.
     */
    val power: Float by power

    /**
     * For how many ticks the trident has to be drawn before it can be thrown.
     */
    val minDrawTicks: Int by minDrawTicks

    /**
     * The key of the item model that is displayed while the trident is in flight, or `null` for the item's own model.
     */
    val thrownModel: Key? by thrownModel

    /**
     * Visual scale multiplier of the thrown trident display.
     */
    val scale: Float by scale

    // tells the client that this is a "hold to use" item; without it, startUsingItem is never called
    override fun modifyUseDuration(entity: LivingEntity, itemStack: ItemStack, duration: Int): Int = MAX_USE_TICKS

    // the client holds the item like a trident, with the draw animation and overhead pose
    override fun modifyClientSideItemType(player: Player?, server: ItemStack, client: ItemType): ItemType = ItemType.TRIDENT

    /**
     * `TridentItem.use`: refuses when the next point of damage would break the item, and refuses Riptide out of water.
     * Otherwise, starts drawing.
     */
    override fun use(itemStack: ItemStack, ctx: Context<ItemUse>): InteractionResult {
        val player = ctx[ItemUse.SOURCE_PLAYER] ?: return InteractionResult.Pass
        val hand = ctx[ItemUse.HELD_HAND] ?: return InteractionResult.Pass
        val nmsPlayer = player.serverPlayer
        val nmsItem = itemStack.unwrap().copy()

        if (nmsItem.nextDamageWillBreak())
            return InteractionResult.Fail
        if (EnchantmentHelper.getTridentSpinAttackStrength(nmsItem, nmsPlayer) > 0f && !nmsPlayer.isInWaterOrRain)
            return InteractionResult.Fail

        player.startUsingItem(hand)
        return InteractionResult.Success(swing = false, action = ItemAction.None)
    }

    override fun handleUseFinished(entity: LivingEntity, itemStack: ItemStack, hand: EquipmentSlot): ItemAction =
        release(entity, itemStack, 0) ?: ItemAction.None

    override fun handleUseStopped(entity: LivingEntity, itemStack: ItemStack, hand: EquipmentSlot, remainingUseTicks: Int): ItemAction? =
        release(entity, itemStack, remainingUseTicks)

    /**
     * `TridentItem.releaseUsing`. Returns `null` if nothing happened.
     */
    private fun release(entity: LivingEntity, itemStack: ItemStack, remainingUseTicks: Int): ItemAction? {
        val player = entity as? Player ?: return null
        val nmsPlayer = player.serverPlayer
        val level = nmsPlayer.level()

        if (MAX_USE_TICKS - remainingUseTicks < minDrawTicks)
            return null

        val nmsItem = itemStack.unwrap().copy()
        val riptide = EnchantmentHelper.getTridentSpinAttackStrength(nmsItem, nmsPlayer)
        if (riptide > 0f && !(nmsPlayer.isInWaterOrRain && !nmsPlayer.isPassenger))
            return null
        if (nmsItem.nextDamageWillBreak())
            return null

        val sound: Holder<SoundEvent> = EnchantmentHelper
            .pickHighestLevel(nmsItem, EnchantmentEffectComponents.TRIDENT_SOUND)
            .orElse(SoundEvents.TRIDENT_THROW)
        nmsPlayer.awardStat(Stats.ITEM_USED.get(nmsItem.item))
        nmsItem.hurtWithoutBreaking(1, nmsPlayer)
        val creative = nmsPlayer.hasInfiniteMaterials()

        if (riptide == 0f) {
            // the thrown item carries the damage that was just applied
            val thrownItem = nmsItem.copyWithCount(1)
            val trident = ThrownTrident(level, nmsPlayer, thrownItem)
            trident.shootFromRotation(nmsPlayer, nmsPlayer.xRot, nmsPlayer.yRot, 0f, power, 1f)
            if (creative)
                trident.pickup = AbstractArrow.Pickup.CREATIVE_ONLY

            // hidden before it exists for anyone: tracking starts inside addFreshEntity
            val bukkitTrident = trident.bukkitEntity as BukkitTrident
            ThrownTridentRenderer.prepare(bukkitTrident, thrownModel, scale)
            if (!level.addFreshEntity(trident) || trident.isRemoved) {
                // a plugin cancelled the launch: the trident stays in the hand
                ThrownTridentRenderer.forget(bukkitTrident)
                return null
            }
            trident.applyOnProjectileSpawned(level, thrownItem)
            ThrownTridentRenderer.launched(bukkitTrident, thrownItem.asBukkitCopy())

            // vanilla plays the sound from the trident entity, which clients do not have: it is played at its position instead
            level.playSound(null, trident.x, trident.y, trident.z, sound, SoundSource.PLAYERS, 1f, 1f)

            if (creative)
                return ItemAction.ConvertStack(nmsItem.asBukkitCopy())

            nmsItem.shrink(1)
            return ItemAction.ConvertStack(if (nmsItem.isEmpty) ItemStack.empty() else nmsItem.asBukkitCopy())
        }

        // Riptide
        val yRot = nmsPlayer.yRot
        val xRot = nmsPlayer.xRot
        var xd = -Mth.sin((yRot * Mth.DEG_TO_RAD).toDouble()) * Mth.cos((xRot * Mth.DEG_TO_RAD).toDouble())
        var yd = -Mth.sin((xRot * Mth.DEG_TO_RAD).toDouble())
        var zd = Mth.cos((yRot * Mth.DEG_TO_RAD).toDouble()) * Mth.cos((xRot * Mth.DEG_TO_RAD).toDouble())
        val dist = Mth.sqrt(xd * xd + yd * yd + zd * zd)
        xd *= riptide / dist
        yd *= riptide / dist
        zd *= riptide / dist

        nmsPlayer.push(xd.toDouble(), yd.toDouble(), zd.toDouble())
        nmsPlayer.startAutoSpinAttack(20, 8f, nmsItem)
        if (nmsPlayer.onGround())
            nmsPlayer.move(MoverType.SELF, Vec3(0.0, 1.1999999, 0.0))

        // the player is visible, so the entity-bound sound reaches everyone, exactly like vanilla
        level.playSound(null, nmsPlayer, sound.value(), SoundSource.PLAYERS, 1f, 1f)

        return ItemAction.ConvertStack(nmsItem.asBukkitCopy())
    }

}
