@file:Suppress("FunctionName")

package xyz.xenondevs.nova.world.item.behavior

import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.Effect
import org.bukkit.block.BlockType
import org.bukkit.block.Dispenser
import org.bukkit.block.data.Directional
import xyz.xenondevs.nova.world.block.blockType
import org.bukkit.entity.AbstractArrow
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDispenseEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import org.bukkit.potion.PotionEffect
import org.bukkit.util.Vector
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.provider
import xyz.xenondevs.nova.config.entry
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage
import xyz.xenondevs.nova.util.novaKey
import xyz.xenondevs.nova.util.registerEvents
import xyz.xenondevs.nova.world.item.getBehaviorOrNull
import xyz.xenondevs.nova.world.item.itemType
import java.util.concurrent.ThreadLocalRandom
import org.bukkit.entity.Arrow as BukkitArrow

private val APPLIED_KEY = novaKey("arrow_applied")

/**
 * Creates a factory for [Arrow] behaviors using the given values, if not specified otherwise in the item's config.
 *
 * @param damage The base damage of the arrow. Vanilla arrows have `2.0`; the actual damage also scales with the arrow's speed.
 * Defaults to `2.0`.
 * Used when `damage` is not specified in the item's config.
 *
 * @param pierce The number of entities the arrow passes through. Vanilla arrows have `0`.
 * Defaults to `0`.
 * Used when `pierce` is not specified in the item's config.
 *
 * @param fireTicks For how many ticks the arrow sets the entities it hits on fire. `100` is the duration of a Flame arrow.
 * Defaults to `0`.
 * Used when `fire_ticks` is not specified in the item's config.
 *
 * @param effects The effects the arrow applies to the entities it hits, like a tipped arrow.
 * Defaults to none.
 *
 * @param noGravity Whether the arrow flies in a straight line, like a spectral arrow.
 * Defaults to `false`.
 * Used when `no_gravity` is not specified in the item's config.
 *
 * @param critical Whether the arrow always deals critical hits.
 * Defaults to `false` (bow pull controls critical hits as in vanilla).
 * Used when `critical` is not specified in the item's config.
 *
 * @param pickupStatus Optional pickup rule override (`null` keeps vanilla's pickup status).
 */
fun Arrow(
    damage: Double = 2.0,
    pierce: Int = 0,
    fireTicks: Int = 0,
    effects: List<PotionEffect> = emptyList(),
    noGravity: Boolean = false,
    critical: Boolean = false,
    pickupStatus: org.bukkit.entity.AbstractArrow.PickupStatus? = null
) = ItemBehaviorFactory<Arrow> { _, cfg ->
    Arrow(
        cfg.entry(damage, "damage"),
        cfg.entry(pierce, "pierce"),
        cfg.entry(fireTicks, "fire_ticks"),
        provider(effects),
        cfg.entry(noGravity, "no_gravity"),
        cfg.entry(critical, "critical"),
        provider(pickupStatus)
    )
}

/**
 * Makes the item an arrow with custom properties.
 *
 * Nothing about the shooting itself is reimplemented. Items that are in the [ItemTypeTags.ARROWS][xyz.xenondevs.nova.registry.tags.ItemTypeTags.ARROWS]
 * tag are found by the game's own bow logic (Nova's [Bow] and [Crossbow] as well as the vanilla ones) as ammunition,
 * which draws them, spends them (Infinity included), shoots a real vanilla arrow and hands back **this item** when
 * that arrow is picked up again, because an arrow entity keeps the stack it was shot from.
 * This behavior only carries what is different about the arrow, and applies it at the moment the arrow leaves the bow.
 *
 * Dispensers only fire projectile items the game knows, which is why dispensing is handled by this behavior,
 * with the values of the vanilla arrow (power `1.1`, spread `6`).
 *
 * @param damage The base damage of the arrow.
 * @param pierce The number of entities the arrow passes through.
 * @param fireTicks For how many ticks the arrow sets the entities it hits on fire.
 * @param effects The effects the arrow applies to the entities it hits.
 * @param noGravity Whether the arrow flies in a straight line.
 * @param critical Whether the arrow forces critical damage.
 * @param pickupStatus Optional pickup rule override.
 */
class Arrow(
    damage: Provider<Double>,
    pierce: Provider<Int>,
    fireTicks: Provider<Int>,
    effects: Provider<List<PotionEffect>>,
    noGravity: Provider<Boolean>,
    critical: Provider<Boolean> = provider(false),
    pickupStatus: Provider<org.bukkit.entity.AbstractArrow.PickupStatus?> = provider(null)
) : ItemBehavior {

    constructor(
        damage: Provider<Double>,
        pierce: Provider<Int>,
        fireTicks: Provider<Int>,
        effects: Provider<List<PotionEffect>>,
        noGravity: Provider<Boolean>
    ) : this(damage, pierce, fireTicks, effects, noGravity, provider(false), provider(null))

    /**
     * The base damage of the arrow.
     */
    val damage: Double by damage

    /**
     * The number of entities the arrow passes through.
     */
    val pierce: Int by pierce

    /**
     * For how many ticks the arrow sets the entities it hits on fire.
     */
    val fireTicks: Int by fireTicks

    /**
     * The effects the arrow applies to the entities it hits.
     */
    val effects: List<PotionEffect> by effects

    /**
     * Whether the arrow flies in a straight line.
     */
    val noGravity: Boolean by noGravity

    /**
     * Whether the arrow always forces critical damage.
     */
    val critical: Boolean by critical

    /**
     * Optional pickup rule override.
     */
    val pickupStatus: org.bukkit.entity.AbstractArrow.PickupStatus? by pickupStatus

    /**
     * Applies this arrow's properties to an [arrow] that has just been shot.
     */
    internal fun apply(arrow: AbstractArrow) {
        require(damage >= 0.0) { "An arrow's damage cannot be negative" }
        require(pierce in 0..127) { "An arrow pierces 0 to 127 entities" }

        arrow.damage = damage
        if (pierce > 0)
            arrow.pierceLevel = pierce
        if (fireTicks > 0)
            arrow.fireTicks = maxOf(arrow.fireTicks, fireTicks)
        if (noGravity)
            arrow.setGravity(false)
        if (critical)
            arrow.isCritical = true
        pickupStatus?.let { status ->
            arrow.pickupStatus = status
        }
        if (arrow is BukkitArrow) {
            for (effect in effects) {
                arrow.addCustomEffect(effect, true)
            }
        }
    }

}

/**
 * Applies [Arrow] behaviors to the arrows that are shot, and dispenses them.
 */
internal object ArrowListener : Listener {

    @InternalInit(stage = InternalInitStage.PRE_WORLD)
    private fun init() {
        registerEvents()
    }

    /**
     * The arrow leaves a bow: the stack it was shot from says which arrow it is.
     * The bow's own Power, Punch and Flame were applied by the game already; only what is different about this arrow is put on top.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private fun handleShoot(event: EntityShootBowEvent) {
        val arrow = event.projectile as? AbstractArrow ?: return
        applyTo(arrow, event.consumable)
    }

    /**
     * The arrow is in the world (a crossbow bolt, or any shooter whose event carried no stack): its own stack says what it is.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private fun handleLaunch(event: ProjectileLaunchEvent) {
        val arrow = event.entity as? AbstractArrow ?: return
        applyTo(arrow, null)
    }

    private fun applyTo(arrow: AbstractArrow, stack: ItemStack?) {
        if (arrow.persistentDataContainer.has(APPLIED_KEY, PersistentDataType.BYTE))
            return

        val behavior = behaviorOf(stack) ?: behaviorOf(arrow.itemStack) ?: return
        arrow.persistentDataContainer.set(APPLIED_KEY, PersistentDataType.BYTE, 1)
        behavior.apply(arrow)
    }

    private fun behaviorOf(stack: ItemStack?): Arrow? {
        if (stack == null || stack.isEmpty)
            return null

        return stack.itemType.getBehaviorOrNull<Arrow>()
    }

    /**
     * A dispenser holding an [Arrow] shoots it as it would a vanilla arrow.
     * The game's projectile dispense behavior only knows projectile items, so the dispensing is done here:
     * position, direction, power `1.1`, spread `6`, the launch effects, and the item is spent.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    private fun handleDispense(event: BlockDispenseEvent) {
        val block = event.block
        if (block.blockType != BlockType.DISPENSER)
            return

        val behavior = behaviorOf(event.item) ?: return
        event.isCancelled = true

        val facing = (block.blockData as? Directional)?.facing ?: return
        val direction = facing.direction
        val world = block.world
        val location = block.location.add(0.5, 0.5, 0.5).add(direction.clone().multiply(0.7))
        if (facing.modY == 0)
            location.add(0.0, -0.15, 0.0)

        val arrow = world.spawn(location, BukkitArrow::class.java) { arrow ->
            arrow.itemStack = event.item.asOne()
            arrow.pickupStatus = AbstractArrow.PickupStatus.ALLOWED
            arrow.velocity = direction.clone().add(Vector(0.0, 0.1, 0.0)).normalize().multiply(1.1)
            behavior.apply(arrow)
        }

        // the vanilla spread: a gaussian of 0.0075 * 6 on every axis
        val random = ThreadLocalRandom.current()
        arrow.velocity = arrow.velocity.add(
            Vector(random.nextGaussian(), random.nextGaussian(), random.nextGaussian()).multiply(0.0075 * 6.0 * 1.1)
        )

        // the dispenser loses one of the item, as the game does after a successful dispense
        val inventory = (block.getState(false) as? Dispenser)?.inventory ?: return
        for (slot in 0..<inventory.size) {
            val stack = inventory.getItem(slot) ?: continue
            if (!stack.isSimilar(event.item))
                continue

            if (stack.amount <= 1)
                inventory.setItem(slot, null)
            else stack.amount -= 1
            break
        }

        world.playEffect(block.location, Effect.BOW_FIRE, 0)
        world.playEffect(block.location, Effect.SMOKE, facing)
    }

}
