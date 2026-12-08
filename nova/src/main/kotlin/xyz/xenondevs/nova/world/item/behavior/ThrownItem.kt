@file:Suppress("FunctionName")

package xyz.xenondevs.nova.world.item.behavior

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import org.bukkit.GameMode
import org.bukkit.entity.Damageable
import org.bukkit.entity.Entity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.ProjectileHitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.orElse
import xyz.xenondevs.nova.config.entry
import xyz.xenondevs.nova.config.optionalEntry
import xyz.xenondevs.nova.context.Context
import xyz.xenondevs.nova.context.intention.ItemUse
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.util.novaKey
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.util.serverPlayer
import xyz.xenondevs.nova.util.unwrap
import xyz.xenondevs.nova.world.InteractionResult
import xyz.xenondevs.nova.world.item.ItemAction
import org.bukkit.entity.Projectile as BukkitProjectile

private val DAMAGE_KEY = novaKey("thrown_item_damage")

/**
 * Creates a factory for [ThrownItem] behaviors using the given values, if not specified otherwise in the item's config.
 *
 * @param pearl Whether the item is thrown like an ender pearl (teleports its thrower where it lands) instead of like a snowball.
 * Defaults to `false`.
 * Used when `pearl` is not specified in the item's config.
 *
 * @param damage The damage a thrown snowball-like item deals to the entity it hits. Ignored if [pearl] is `true`.
 * Defaults to `0.0`.
 * Used when `damage` is not specified in the item's config.
 *
 * @param velocity The speed the item is thrown at.
 * Defaults to `1.5`, which is the speed of snowballs and ender pearls.
 * Used when `velocity` is not specified in the item's config.
 *
 * @param divergence How much the throw direction is randomly spread.
 * Defaults to `1.0`, which is the spread of snowballs and ender pearls.
 * Used when `divergence` is not specified in the item's config.
 *
 * @param noGravity Whether the thrown projectile ignores gravity. Defaults to `false`.
 * @param fireTicks Optional fire duration applied to the projectile. Defaults to `0`.
 * @param throwSound Optional custom sound key when thrown (`null` uses vanilla snowball/ender pearl throw sound).
 * @param soundVolume Volume of the throw sound. Defaults to `0.5`.
 * @param soundPitch Optional fixed pitch of the throw sound (`null` uses vanilla random throw pitch).
 */
fun ThrownItem(
    pearl: Boolean = false,
    damage: Double = 0.0,
    velocity: Float = 1.5f,
    divergence: Float = 1.0f,
    noGravity: Boolean = false,
    fireTicks: Int = 0,
    throwSound: net.kyori.adventure.key.Key? = null,
    soundVolume: Float = 0.5f,
    soundPitch: Float? = null
) = ItemBehaviorFactory<ThrownItem> { _, cfg ->
    ThrownItem(
        cfg.entry(pearl, "pearl"),
        cfg.entry(damage, "damage"),
        cfg.entry(velocity, "velocity"),
        cfg.entry(divergence, "divergence"),
        cfg.entry(noGravity, "no_gravity"),
        cfg.entry(fireTicks, "fire_ticks"),
        cfg.optionalEntry<net.kyori.adventure.key.Key>("throw_sound").orElse(throwSound),
        cfg.entry(soundVolume, "sound_volume"),
        cfg.optionalEntry<Float>("sound_pitch").orElse(soundPitch)
    )
}

/**
 * Makes the item throwable like a snowball or an ender pearl.
 *
 * The thrown projectile is a vanilla [Snowball] or [ThrownEnderpearl] that carries (and is rendered with) the item that was thrown,
 * so the arc, the hit, the particles, the teleport and the sounds are those of the game.
 * The client cannot predict a Nova item's use, which is why the swing and the throwing sound are sent by this behavior,
 * and why Paper's [PlayerLaunchProjectileEvent] is called, as the vanilla items do.
 *
 * @param pearl Whether the item is thrown like an ender pearl (teleports its thrower where it lands) instead of like a snowball.
 * @param damage The damage a thrown snowball-like item deals to the entity it hits. Ignored if [pearl] is `true`.
 * @param velocity The speed the item is thrown at.
 * @param divergence How much the throw direction is randomly spread.
 */
class ThrownItem(
    pearl: Provider<Boolean>,
    damage: Provider<Double>,
    velocity: Provider<Float>,
    divergence: Provider<Float>,
    noGravity: Provider<Boolean> = xyz.xenondevs.commons.provider.provider(false),
    fireTicks: Provider<Int> = xyz.xenondevs.commons.provider.provider(0),
    throwSound: Provider<net.kyori.adventure.key.Key?> = xyz.xenondevs.commons.provider.provider(null),
    soundVolume: Provider<Float> = xyz.xenondevs.commons.provider.provider(0.5f),
    soundPitch: Provider<Float?> = xyz.xenondevs.commons.provider.provider(null)
) : ItemBehavior {

    constructor(
        pearl: Provider<Boolean>,
        damage: Provider<Double>,
        velocity: Provider<Float>,
        divergence: Provider<Float>
    ) : this(pearl, damage, velocity, divergence, xyz.xenondevs.commons.provider.provider(false))

    /**
     * Whether the item is thrown like an ender pearl.
     */
    val pearl: Boolean by pearl

    /**
     * The damage a thrown snowball-like item deals to the entity it hits.
     */
    val damage: Double by damage

    /**
     * The speed the item is thrown at.
     */
    val velocity: Float by velocity

    /**
     * How much the throw direction is randomly spread.
     */
    val divergence: Float by divergence

    val noGravity: Boolean by noGravity
    val fireTicks: Int by fireTicks
    val throwSound: net.kyori.adventure.key.Key? by throwSound
    val soundVolume: Float by soundVolume
    val soundPitch: Float? by soundPitch

    override fun use(itemStack: ItemStack, ctx: Context<ItemUse>): InteractionResult {
        val player = ctx[ItemUse.SOURCE_PLAYER] ?: return InteractionResult.Pass
        val serverPlayer = player.serverPlayer
        val level = serverPlayer.level()
        val thrownStack = itemStack.unwrap().copyWithCount(1)

        val thrown = if (pearl) {
            Projectile.spawnProjectileFromRotationDelayed(::ThrownEnderpearl, level, thrownStack, serverPlayer, 0f, velocity, divergence)
        } else {
            Projectile.spawnProjectileFromRotationDelayed(::Snowball, level, thrownStack, serverPlayer, 0f, velocity, divergence)
        }
        val projectile = thrown.projectile()

        val event = PlayerLaunchProjectileEvent(player, itemStack, projectile.bukkitEntity as BukkitProjectile)
        if (!event.callEvent() || !thrown.attemptSpawn())
            return InteractionResult.Fail

        if (noGravity)
            projectile.setNoGravity(true)
        if (fireTicks > 0)
            projectile.remainingFireTicks = maxOf(projectile.remainingFireTicks, fireTicks)
        if (!pearl && damage > 0.0)
            projectile.bukkitEntity.persistentDataContainer.set(DAMAGE_KEY, PersistentDataType.DOUBLE, damage)

        // the targeted entity is named after the item that was thrown (a thrown "ruby orb", not a "snowball")
        projectile.bukkitEntity.customName(itemStack.effectiveName())
        projectile.bukkitEntity.isCustomNameVisible = false

        // the client plays neither for a Nova item's use
        player.swingMainHand()
        val pitch = soundPitch ?: (0.4f / (level.random.nextFloat() * 0.4f + 0.8f))
        val customSound = throwSound
        if (customSound != null) {
            player.world.playSound(player.location, customSound.asString(), org.bukkit.SoundCategory.NEUTRAL, soundVolume, pitch)
        } else {
            level.playSound(
                null, player.location.x, player.location.y, player.location.z,
                if (pearl) SoundEvents.ENDER_PEARL_THROW else SoundEvents.SNOWBALL_THROW,
                SoundSource.NEUTRAL, soundVolume, pitch
            )
        }

        return if (event.shouldConsume() && player.gameMode != GameMode.CREATIVE)
            InteractionResult.Success(action = ItemAction.Consume())
        else InteractionResult.Success()
    }

}

/**
 * Applies the damage of a [ThrownItem] to the entity its projectile hits.
 * The vanilla knockback and puff come with the hit itself.
 */
internal object ThrownItemDamage : Listener {

    @InternalInit(stage = InternalInitStage.PRE_WORLD)
    private fun init() {
        registerEvents()
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    private fun handleHit(event: ProjectileHitEvent) {
        val damage = event.entity.persistentDataContainer.get(DAMAGE_KEY, PersistentDataType.DOUBLE) ?: return
        val victim = event.hitEntity as? Damageable ?: return
        val shooter = event.entity.shooter as? Entity
        if (victim === shooter)
            return

        victim.damage(damage, shooter)
    }

}
