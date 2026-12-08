@file:Suppress("FunctionName")

package xyz.xenondevs.nova.world.item.behavior

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.AttackRange
import io.papermc.paper.datacomponent.item.DamageResistant
import io.papermc.paper.datacomponent.item.Enchantable as PaperEnchantable
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers
import io.papermc.paper.datacomponent.item.KineticWeapon
import io.papermc.paper.datacomponent.item.PiercingWeapon
import io.papermc.paper.datacomponent.item.Repairable
import io.papermc.paper.datacomponent.item.SwingAnimation
import io.papermc.paper.datacomponent.item.UseEffects
import io.papermc.paper.datacomponent.item.Weapon as PaperWeapon
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.keys.tags.DamageTypeTagKeys
import io.papermc.paper.registry.keys.tags.ItemTypeTagKeys
import net.kyori.adventure.key.Key
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.component.CookingFuel
import net.minecraft.world.level.storage.loot.providers.number.floats.ContextFloatProviders
import net.minecraft.world.level.storage.loot.providers.number.ints.ContextIntProviders
import org.bukkit.NamespacedKey
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeModifier
import org.bukkit.damage.DamageType
import org.bukkit.inventory.EquipmentSlotGroup
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.commons.provider.Provider
import xyz.xenondevs.commons.provider.combinedProvider
import xyz.xenondevs.nova.config.entry
import xyz.xenondevs.nova.world.item.DataComponentMap
import xyz.xenondevs.nova.world.item.buildDataComponentMapProvider

/**
 * The vanilla spear, reproduced exactly, and configurable from YAML.
 *
 * ## Why this is components and not code
 *
 * Up to and including 26.3 the spear is not a class — there is no `SpearItem`. Every spear in
 * the game is a plain `Item` carrying a fixed set of data components, assembled
 * by `Item.Properties.spear(material, ...)`. The stab animation, the charge-up,
 * the extended reach, the ride-by damage that scales with the attacker's speed,
 * the dismount on hit — all of it is the client and server reading those
 * components.
 *
 * So a custom spear does not need to reimplement anything. It needs the *same
 * components with the same numbers*, and it then behaves identically to a
 * vanilla spear because it runs the identical code path. This class is a
 * faithful transcription of `Properties.spear`, read out of the game's own
 * bytecode rather than guessed.
 *
 * ## Configuring from YAML
 *
 * Use the [Spear] factory function rather than the constructor, and
 * every value becomes overridable from the item's config file, exactly the way
 * Nova's own `Damageable` and `Breakable` behave. Values left out of the config
 * fall back to the preset.
 *
 * `configs/<addon>/item/ruby_spear.yml`:
 *
 * ```yaml
 * # any of the seven vanilla tiers: wooden, stone, copper, iron,
 * # golden, diamond, netherite
 * spear_preset: diamond
 *
 * # everything below is optional and overrides the preset
 * attack_speed: 1.05          # seconds per attack; also the stab length
 * damage_multiplier: 1.075    # ride-by damage multiplier
 * hit_cooldown: 0.5           # seconds of contact delay
 * attack_damage_bonus: 4.5    # the attack damage attribute
 * durability: 1561
 * enchantment_value: 10
 * wooden_sounds: false
 *
 * dismount_after: 3.0         # seconds before a ride-by can dismount
 * dismount_speed: 10.0        # blocks/tick it needs
 * knockback_after: 6.5
 * knockback_speed: 5.1
 * damage_after: 10.0
 * damage_speed: 4.6           # this one is *relative* speed
 *
 * min_reach: 2.0
 * max_reach: 4.5
 * min_creative_reach: 2.0
 * max_creative_reach: 6.5
 *
 * repair_tag: minecraft:iron_tool_materials   # anvil repair items (26.3)
 * fire_resistant: false                       # netherite default: true
 * cooking_fuel: false                          # wooden default: true (26.3)
 * ```
 *
 * The providers are live: Nova reloads the config and the components follow,
 * without a restart.
 *
 * ## The vanilla formula
 *
 * `spear(material, attackSpeed, damageMultiplier, hitCooldown, dismountAfter,
 * dismountSpeed, knockbackAfter, knockbackSpeed, damageAfter, damageSpeed)`,
 * where the `*After` values are in **seconds** and are multiplied by 20 into
 * tick counts, and the `*Speed` values are blocks/tick thresholds.
 *
 * The iron spear is `spear(IRON, 0.95, 0.95, 0.6, 2.5, 11.0, 6.75, 5.1, 11.25,
 * 4.6)`. [Preset] carries those exact tuples for all seven tiers.
 *
 * ## Constants fixed for every tier
 *
 * Hardcoded in `Properties.spear`: contact cooldown 10 ticks, forward movement
 * 0.38, hitbox margin 0.125, mob factor 0.5, minimum attack charge 1.0 (a spear
 * only lands at full charge), `STAB` swing animation, `UseEffects(canSprint =
 * true, interactVibrations = false, speed = 1.0)`, and `Weapon(itemDamagePerAttack
 * = 1)`. Piercing deals knockback but does not dismount — dismounting is the
 * *kinetic* half's job, under its own speed condition.
 */
class Spear(
    private val attackSpeed: Provider<Double>,
    private val damageMultiplier: Provider<Double>,
    private val hitCooldown: Provider<Double>,
    private val attackDamageBonus: Provider<Double>,
    private val durability: Provider<Int>,
    private val enchantmentValue: Provider<Int>,
    private val woodenSounds: Provider<Boolean>,
    private val dismountAfter: Provider<Double>,
    private val dismountSpeed: Provider<Double>,
    private val knockbackAfter: Provider<Double>,
    private val knockbackSpeed: Provider<Double>,
    private val damageAfter: Provider<Double>,
    private val damageSpeed: Provider<Double>,
    private val minReach: Provider<Double>,
    private val maxReach: Provider<Double>,
    private val minCreativeReach: Provider<Double>,
    private val maxCreativeReach: Provider<Double>,
    private val repairTag: Provider<String>,
    private val fireResistant: Provider<Boolean>,
    private val cookingFuel: Provider<Boolean>
) : ItemBehavior {

    /**
     * The seven vanilla spear tunings, transcribed from `Items`.
     *
     * Each row is the exact argument list vanilla passes to
     * `Properties.spear`, followed by the three values the tier's
     * `ToolMaterial` contributes.
     */
    enum class Preset(
        /** Seconds per attack; drives the attack speed attribute and the stab length. */
        val attackSpeed: Double,
        /** Ride-by damage multiplier. Not the attack damage bonus — a separate number. */
        val damageMultiplier: Double,
        /** Seconds of contact delay for the kinetic weapon. */
        val hitCooldown: Double,
        /** Seconds before a ride-by can dismount, and the speed it needs. */
        val dismountAfter: Double,
        val dismountSpeed: Double,
        /** Seconds before a ride-by knocks back, and the speed it needs. */
        val knockbackAfter: Double,
        val knockbackSpeed: Double,
        /** Seconds before a ride-by deals bonus damage, and the *relative* speed it needs. */
        val damageAfter: Double,
        val damageSpeed: Double,
        /** Attack damage bonus, from the tier's `ToolMaterial`. */
        val attackDamageBonus: Double,
        /** Durability, from the tier's `ToolMaterial`. */
        val durability: Int,
        /** Enchantability, from the tier's `ToolMaterial`. */
        val enchantmentValue: Int,
        /** Item tag of the repair materials, `ToolMaterial.repairItems()`. */
        val repairTag: String,
        /** Netherite only: `Properties.fireResistant()`. */
        val fireResistant: Boolean = false
    ) {
        WOODEN(0.65, 0.70, 0.75, 5.0, 14.00, 10.00, 5.1, 15.00, 4.6, 0.0, 59, 15, "minecraft:wooden_tool_materials"),
        STONE(0.75, 0.82, 0.70, 4.5, 13.00, 9.00, 5.1, 13.75, 4.6, 1.0, 131, 5, "minecraft:stone_tool_materials"),
        COPPER(0.85, 0.82, 0.65, 4.0, 12.00, 8.25, 5.1, 12.50, 4.6, 1.0, 190, 13, "minecraft:copper_tool_materials"),
        IRON(0.95, 0.95, 0.60, 2.5, 11.00, 6.75, 5.1, 11.25, 4.6, 2.0, 250, 14, "minecraft:iron_tool_materials"),
        GOLDEN(0.95, 0.70, 0.70, 3.5, 13.00, 8.50, 5.1, 13.75, 4.6, 0.0, 32, 22, "minecraft:gold_tool_materials"),
        DIAMOND(1.05, 1.075, 0.50, 3.0, 10.00, 6.50, 5.1, 10.00, 4.6, 3.0, 1561, 10, "minecraft:diamond_tool_materials"),
        NETHERITE(1.15, 1.20, 0.40, 2.5, 9.00, 5.50, 5.1, 8.75, 4.6, 4.0, 2031, 15, "minecraft:netherite_tool_materials", true);

        companion object {
            /** Lenient parse for config values; unknown names fall back to [IRON]. */
            fun of(name: String?): Preset =
                entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: IRON
        }
    }

    override val baseDataComponents: Provider<DataComponentMap> = buildDataComponentMapProvider {

        this[DataComponentTypes.MAX_DAMAGE] = durability
        this[DataComponentTypes.DAMAGE] = 0
        this[DataComponentTypes.ENCHANTABLE] = enchantmentValue.map(PaperEnchantable::enchantable)

        // Ride-by mechanics. Vanilla converts each "after" value from seconds
        // to ticks with a truncating float-to-int, which is reproduced exactly
        // rather than rounded — the difference is a full tick on several tiers.
        this[DataComponentTypes.KINETIC_WEAPON] = combinedProvider(
            hitCooldown, dismountAfter, dismountSpeed,
            knockbackAfter, knockbackSpeed,
            damageAfter, damageSpeed,
            damageMultiplier, woodenSounds
        ) { cooldown, dismountT, dismountV, knockT, knockV, dmgT, dmgV, mult, wood ->
            KineticWeapon.kineticWeapon()
                .contactCooldownTicks(CONTACT_COOLDOWN_TICKS)
                .delayTicks(ticks(cooldown))
                .dismountConditions(KineticWeapon.condition(ticks(dismountT), dismountV.toFloat(), 0f))
                .knockbackConditions(KineticWeapon.condition(ticks(knockT), knockV.toFloat(), 0f))
                // The damage condition is the one vanilla builds from
                // *relative* speed, so a spear braced against a charging mob
                // counts the mob's motion too.
                .damageConditions(KineticWeapon.condition(ticks(dmgT), 0f, dmgV.toFloat()))
                .forwardMovement(FORWARD_MOVEMENT)
                .damageMultiplier(mult.toFloat())
                .sound(if (wood) SOUND_WOOD_USE else SOUND_USE)
                .hitSound(if (wood) SOUND_WOOD_HIT else SOUND_HIT)
                .build()
        }

        // Piercing knocks back but never dismounts; dismounting is the kinetic
        // half's job, under its own speed condition.
        this[DataComponentTypes.PIERCING_WEAPON] = woodenSounds.map { wood ->
            PiercingWeapon.piercingWeapon()
                .dealsKnockback(true)
                .dismounts(false)
                .sound(if (wood) SOUND_WOOD_ATTACK else SOUND_ATTACK)
                .hitSound(if (wood) SOUND_WOOD_HIT else SOUND_HIT)
                .build()
        }

        // The reach that makes a spear a spear.
        this[DataComponentTypes.ATTACK_RANGE] = combinedProvider(
            minReach, maxReach, minCreativeReach, maxCreativeReach
        ) { minR, maxR, minC, maxC ->
            AttackRange.attackRange()
                .minReach(minR.toFloat())
                .maxReach(maxR.toFloat())
                .minCreativeReach(minC.toFloat())
                .maxCreativeReach(maxC.toFloat())
                .hitboxMargin(HITBOX_MARGIN)
                .mobFactor(MOB_FACTOR)
                .build()
        }

        // 1.0 means the spear only lands a hit at full charge — no spam-clicking.
        this[DataComponentTypes.MINIMUM_ATTACK_CHARGE] = MINIMUM_ATTACK_CHARGE

        this[DataComponentTypes.ATTACK_ANIMATION] = attackSpeed.map { speed ->
            SwingAnimation.swingAnimation()
                .type(SwingAnimation.Animation.STAB)
                .duration(ticks(speed))
                .build()
        }

        // 26.3 `Properties.spear` additions: the damage type shown in death
        // messages, the anvil repair tag and, for netherite, fire resistance.
        this[DataComponentTypes.DAMAGE_TYPE] = DamageType.SPEAR

        this[DataComponentTypes.REPAIRABLE] = repairTag.map { tag ->
            val items = RegistryAccess.registryAccess().getRegistry(RegistryKey.ITEM)
            Repairable.repairable(items.getTag(ItemTypeTagKeys.create(Key.key(tag))))
        }

        this[DataComponentTypes.DAMAGE_RESISTANT] = fireResistant.map { fire ->
            if (!fire) return@map null
            val types = RegistryAccess.registryAccess().getRegistry(RegistryKey.DAMAGE_TYPE)
            DamageResistant.damageResistant(types.getTag(DamageTypeTagKeys.IS_FIRE))
        }

        // 26.3: the wooden spear burns like other large wooden items. Paper's API
        // has no `COOKING_FUEL` yet, but Nova's map takes the Mojang component type.
        this[DataComponents.COOKING_FUEL] = cookingFuel.map { fuel ->
            if (!fuel) return@map null
            CookingFuel(
                ContextIntProviders.COOKING_TIME_WOOD_ITEMS_LARGE,
                ContextFloatProviders.COOKING_DEFAULT_SPEED_MULTIPLIER
            )
        }

        this[DataComponentTypes.USE_EFFECTS] = UseEffects.useEffects()
            .canSprint(true)
            .interactVibrations(false)
            .speedMultiplier(1f)
            .build()

        this[DataComponentTypes.WEAPON] = PaperWeapon.weapon()
            .itemDamagePerAttack(1)
            .build()

        // Vanilla's attack speed attribute is `1 / attackSpeed - 4`, because
        // the attribute is a delta from the player's base 4.0. The modifier
        // ids are vanilla's own, so tooltips merge instead of stacking.
        this[DataComponentTypes.ATTRIBUTE_MODIFIERS] =
            combinedProvider(attackDamageBonus, attackSpeed) { bonus, speed ->
                ItemAttributeModifiers.itemAttributes()
                    .addModifier(
                        Attribute.ATTACK_DAMAGE,
                        AttributeModifier(
                            BASE_ATTACK_DAMAGE_ID,
                            bonus,
                            AttributeModifier.Operation.ADD_NUMBER,
                            EquipmentSlotGroup.MAINHAND
                        )
                    )
                    .addModifier(
                        Attribute.ATTACK_SPEED,
                        AttributeModifier(
                            BASE_ATTACK_SPEED_ID,
                            1.0 / speed - BASE_ATTACK_SPEED,
                            AttributeModifier.Operation.ADD_NUMBER,
                            EquipmentSlotGroup.MAINHAND
                        )
                    )
                    .build()
            }
    }

    override fun toString(itemStack: ItemStack): String = "Spear"

    internal companion object {
        const val TICKS_PER_SECOND = 20.0

        /**
         * Seconds to ticks, truncating exactly as vanilla's `(int)(x * 20f)`
         * does. Rounding here would be off by a tick on several tiers.
         */
        fun ticks(seconds: Double): Int = (seconds * TICKS_PER_SECOND).toInt()

        /** Fixed in `Properties.spear` for every tier. */
        const val CONTACT_COOLDOWN_TICKS = 10
        const val FORWARD_MOVEMENT = 0.38f
        const val HITBOX_MARGIN = 0.125f
        const val MOB_FACTOR = 0.5f
        const val MINIMUM_ATTACK_CHARGE = 1f

        /** Vanilla's attack range, identical for every tier. */
        const val MIN_REACH = 2.0
        const val MAX_REACH = 4.5
        const val MIN_CREATIVE_REACH = 2.0
        const val MAX_CREATIVE_REACH = 6.5

        /** The player's base attack speed, which the modifier is relative to. */
        const val BASE_ATTACK_SPEED = 4.0

        val BASE_ATTACK_DAMAGE_ID: NamespacedKey = NamespacedKey.minecraft("base_attack_damage")
        val BASE_ATTACK_SPEED_ID: NamespacedKey = NamespacedKey.minecraft("base_attack_speed")

        val SOUND_USE: Key = Key.key("minecraft:item.spear.use")
        val SOUND_HIT: Key = Key.key("minecraft:item.spear.hit")
        val SOUND_ATTACK: Key = Key.key("minecraft:item.spear.attack")
        val SOUND_WOOD_USE: Key = Key.key("minecraft:item.spear_wood.use")
        val SOUND_WOOD_HIT: Key = Key.key("minecraft:item.spear_wood.hit")
        val SOUND_WOOD_ATTACK: Key = Key.key("minecraft:item.spear_wood.attack")
    }
}

/**
 * Creates a [Spear] whose every value can be overridden from the item's
 * config file.
 *
 * This is the form to use. The [preset] supplies the defaults, `spear_preset`
 * in the config can replace it entirely, and each individual key overrides one
 * number. Providers stay live across config reloads.
 *
 * ```kotlin
 * val RUBY_SPEAR = addon.item("ruby_spear") {
 *     behaviors(Spear(Spear.Preset.DIAMOND))
 * }
 * ```
 *
 * @param preset the fallback tuning, used for anything the config leaves out.
 *               Overridden by a `spear_preset` key in the config.
 */
fun Spear(preset: Spear.Preset = Spear.Preset.IRON) =
    ItemBehaviorFactory<Spear> { _, cfg ->

        // `spear_preset` is resolved first, so a config can switch the whole
        // tuning with one key and still override individual numbers on top.
        val base = cfg.entry(xyz.xenondevs.commons.provider.provider(preset.name.lowercase()), "spear_preset")
            .map(Spear.Preset::of)

        // Each entry falls back to whichever preset ended up selected, so the
        // fallback follows `spear_preset` rather than being frozen at
        // registration time.
        fun <T : Any> fromPreset(select: (Spear.Preset) -> T): Provider<T> = base.map(select)

        Spear(
            attackSpeed = cfg.entry(fromPreset { it.attackSpeed }, "attack_speed"),
            damageMultiplier = cfg.entry(fromPreset { it.damageMultiplier }, "damage_multiplier"),
            hitCooldown = cfg.entry(fromPreset { it.hitCooldown }, "hit_cooldown"),
            attackDamageBonus = cfg.entry(fromPreset { it.attackDamageBonus }, "attack_damage_bonus"),
            durability = cfg.entry(fromPreset { it.durability }, listOf("durability"), listOf("max_durability")),
            enchantmentValue = cfg.entry(fromPreset { it.enchantmentValue }, "enchantment_value"),
            woodenSounds = cfg.entry(base.map { it == Spear.Preset.WOODEN }, "wooden_sounds"),
            dismountAfter = cfg.entry(fromPreset { it.dismountAfter }, "dismount_after"),
            dismountSpeed = cfg.entry(fromPreset { it.dismountSpeed }, "dismount_speed"),
            knockbackAfter = cfg.entry(fromPreset { it.knockbackAfter }, "knockback_after"),
            knockbackSpeed = cfg.entry(fromPreset { it.knockbackSpeed }, "knockback_speed"),
            damageAfter = cfg.entry(fromPreset { it.damageAfter }, "damage_after"),
            damageSpeed = cfg.entry(fromPreset { it.damageSpeed }, "damage_speed"),
            minReach = cfg.entry(Spear.MIN_REACH, "min_reach"),
            maxReach = cfg.entry(Spear.MAX_REACH, "max_reach"),
            minCreativeReach = cfg.entry(Spear.MIN_CREATIVE_REACH, "min_creative_reach"),
            maxCreativeReach = cfg.entry(Spear.MAX_CREATIVE_REACH, "max_creative_reach"),
            repairTag = cfg.entry(fromPreset { it.repairTag }, "repair_tag"),
            fireResistant = cfg.entry(fromPreset { it.fireResistant }, "fire_resistant"),
            cookingFuel = cfg.entry(base.map { it == Spear.Preset.WOODEN }, "cooking_fuel")
        )
    }

