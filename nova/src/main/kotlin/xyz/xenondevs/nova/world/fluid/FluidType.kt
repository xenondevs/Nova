package xyz.xenondevs.nova.world.fluid

import io.papermc.paper.registry.TypedKey
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.biome.Biome
import org.bukkit.Color
import org.bukkit.Particle
import org.bukkit.damage.DamageType

/**
 * Configures one particle stream of a custom [FluidType].
 *
 * When [color] is provided for colorable particles (`DUST`, `ENTITY_EFFECT`, `TINTED_LEAVES`, etc.),
 * the appropriate Bukkit particle data (`DustOptions`, `Color`) is synthesized automatically.
 */
class FluidParticle @JvmOverloads constructor(
    val particle: Particle,
    val count: Int = 1,
    val offsetX: Double = 0.25,
    val offsetY: Double = 0.15,
    val offsetZ: Double = 0.25,
    val speed: Double = 0.0,
    val color: Int? = null,
    val size: Float = 1.0f,
    val chance: Double = 0.12
) {
    init {
        require(count >= 0) { "fluid particle count cannot be negative" }
        require(size > 0f) { "fluid particle size must be positive" }
        require(chance in 0.0..1.0) { "fluid particle chance must be within 0..1" }
    }

    internal fun data(): Any? {
        val rgb = color?.and(0xFFFFFF) ?: return null
        val type = particle.dataType
        return when {
            Particle.DustOptions::class.java.isAssignableFrom(type) ->
                Particle.DustOptions(Color.fromRGB(rgb), size)
            Particle.DustTransition::class.java.isAssignableFrom(type) -> {
                val c = Color.fromRGB(rgb)
                Particle.DustTransition(c, c, size)
            }
            Color::class.java.isAssignableFrom(type) ->
                Color.fromARGB(0xFF, (rgb ushr 16) and 0xFF, (rgb ushr 8) and 0xFF, rgb and 0xFF)
            else -> null
        }
    }
}

/**
 * Per-fluid particle configuration. Any field left `null` keeps vanilla water's behavior.
 */
class FluidParticles(
    val ambient: FluidParticle? = null,
    val swim: FluidParticle? = null,
    val splash: FluidParticle? = null,
    val underwater: FluidParticle? = null,
    val drip: FluidParticle? = null
) {
    internal val hasAny: Boolean
        get() = ambient != null || swim != null || splash != null || underwater != null || drip != null
}

/** DSL builder inside [FluidSpecBuilder.particles]. */
class FluidParticlesBuilder internal constructor() {
    var ambient: FluidParticle? = null
    var swim: FluidParticle? = null
    var splash: FluidParticle? = null
    var underwater: FluidParticle? = null
    var drip: FluidParticle? = null

    @JvmOverloads
    fun ambient(
        particle: Particle,
        count: Int = 1,
        offsetX: Double = 0.3,
        offsetY: Double = 0.1,
        offsetZ: Double = 0.3,
        speed: Double = 0.0,
        color: Int? = null,
        size: Float = 1.0f,
        chance: Double = 0.10
    ) {
        ambient = FluidParticle(particle, count, offsetX, offsetY, offsetZ, speed, color, size, chance)
    }

    @JvmOverloads
    fun swim(
        particle: Particle,
        count: Int = 2,
        offsetX: Double = 0.25,
        offsetY: Double = 0.25,
        offsetZ: Double = 0.25,
        speed: Double = 0.02,
        color: Int? = null,
        size: Float = 1.0f,
        chance: Double = 0.45
    ) {
        swim = FluidParticle(particle, count, offsetX, offsetY, offsetZ, speed, color, size, chance)
    }

    @JvmOverloads
    fun splash(
        particle: Particle,
        count: Int = 8,
        offsetX: Double = 0.3,
        offsetY: Double = 0.15,
        offsetZ: Double = 0.3,
        speed: Double = 0.12,
        color: Int? = null,
        size: Float = 1.0f
    ) {
        splash = FluidParticle(particle, count, offsetX, offsetY, offsetZ, speed, color, size, 1.0)
    }

    @JvmOverloads
    fun underwater(
        particle: Particle,
        count: Int = 2,
        offsetX: Double = 1.5,
        offsetY: Double = 1.0,
        offsetZ: Double = 1.5,
        speed: Double = 0.01,
        color: Int? = null,
        size: Float = 1.0f,
        chance: Double = 0.35
    ) {
        underwater = FluidParticle(particle, count, offsetX, offsetY, offsetZ, speed, color, size, chance)
    }

    @JvmOverloads
    fun drip(
        particle: Particle,
        count: Int = 1,
        offsetX: Double = 0.35,
        offsetY: Double = 0.0,
        offsetZ: Double = 0.35,
        speed: Double = 0.0,
        color: Int? = null,
        size: Float = 1.0f,
        chance: Double = 0.05
    ) {
        drip = FluidParticle(particle, count, offsetX, offsetY, offsetZ, speed, color, size, chance)
    }

    internal fun build(): FluidParticles = FluidParticles(ambient, swim, splash, underwater, drip)
}

/**
 * A custom fluid backed by a real vanilla water block (`minecraft:water`) inside a fluid-specific
 * custom biome, registered by an addon through [Fluids.register] and poured/scooped
 * with a custom bucket ([FluidBucket]) or [Fluids].
 *
 * Because each fluid cell is real `BlockType.WATER` tinted by its own biome's `waterColor` and
 * `WATER_FOG_COLOR`, players get native swimming, underwater fog tinting, bubbles, boat buoyancy, and
 * vanilla water rendering while the engine isolates it from vanilla water, caps its spread, and applies
 * custom physics and particles:
 *
 *  - [flowTicks] — minimum ticks between flow steps (water: 5);
 *  - [spread] — how far a horizontal flow reaches from its source, in blocks (`1..7`, water: 7);
 *  - [drag] — velocity retention per tick inside the fluid (water: 0.8; smaller is thicker);
 *  - [buoyancy] — extra vertical push per tick (0.0: default water buoyancy; negative pulls down);
 *  - [damage] — damage per second inside (0.0: harmless);
 *  - [damageType] — optional Paper [DamageType] key for fluid damage;
 *  - [extinguishes] — whether fire on entities is extinguished in this fluid;
 *  - [color] — optional 24-bit RGB (`0xRRGGBB`) water tint override (defaults to averaging [texture]);
 *  - [fogColor] — optional 24-bit RGB (`0xRRGGBB`) underwater fog tint override;
 *  - [particles] — optional custom ambient/swim/splash/underwater/drip particles;
 *  - [vanillaParticles] — whether default vanilla water particles (`splash`, `bubble`, `underwater`) remain enabled (`false` by default);
 *  - [displayName] — optional WAILA display name component (defaults to `fluid.<ns>.<name>` with fallback).
 *
 * @property id `<addon>:<name>`; names the fluid's cells, WAILA icon, and registered biome
 */
class FluidType @JvmOverloads internal constructor(
    val id: Key,
    internal val texture: Key,
    val flowTicks: Int,
    val spread: Int,
    val drag: Double,
    val buoyancy: Double,
    val damage: Double,
    val extinguishes: Boolean,
    val color: Int? = null,
    val fogColor: Int? = null,
    val particles: FluidParticles = FluidParticles(),
    val displayName: Component? = null,
    internal val damageTypeKey: Key? = null,
    internal val biomeKey: ResourceKey<Biome>? = null,
    internal val waterRgb: Int = Fluids.DEFAULT_WATER_COLOR,
    internal val fogRgb: Int = FluidMath.darkenRgb(Fluids.DEFAULT_WATER_COLOR, 0.45),
    val vanillaParticles: Boolean = false,
    val waterloggable: Boolean = true
) {
    /** The maximum horizontal spread distance + 1 (`spread + 1`), used for fill percentages. */
    internal val sourceLevel: Int get() = spread + 1

    internal val resolvedName: Component
        get() = displayName ?: Component.translatable(
            "fluid.${id.namespace()}.${id.value()}",
            id.value().split('_', '-').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        )

    override fun toString() = "FluidType(${id.asString()})"
}

/** The builder behind [Fluids.register]. */
class FluidSpecBuilder internal constructor(private val id: Key) {

    /** The fluid's texture (any path below `textures/` of your addon, e.g. `block/liquid_ruby`). */
    internal var texture: Key? = null

    /** Minimum ticks between flow steps (water: 5). */
    var flowTicks: Int = 5

    /** How far a flow reaches from its source, in blocks (`1..7`, water: 7). */
    var spread: Int = 7

    /** Velocity retention per tick inside (water: 0.8). */
    var drag: Double = 0.8

    /** Extra upward push per tick; negative pulls down. */
    var buoyancy: Double = 0.0

    /** Damage per second inside (0.0: harmless). */
    var damage: Double = 0.0

    /** Optional damage type applied when [damage] > 0 (`null` = generic damage). */
    internal var damageTypeKey: Key? = null

    var damageType: DamageType?
        get() = damageTypeKey?.let { io.papermc.paper.registry.RegistryAccess.registryAccess().getRegistry(io.papermc.paper.registry.RegistryKey.DAMAGE_TYPE).get(it) }
        set(value) { damageTypeKey = value?.key() }

    /** Sets [damageType] safely before registries finish booting. */
    fun damageType(key: TypedKey<DamageType>) {
        damageTypeKey = key.key()
    }

    /** Burning entities are put out in it. */
    var extinguishes: Boolean = true

    /** Optional 24-bit RGB (`0xRRGGBB`) biome water tint; `null` averages the fluid texture. */
    var color: Int? = null

    /** Optional 24-bit RGB (`0xRRGGBB`) biome underwater fog tint; `null` darkens [color]. */
    var fogColor: Int? = null

    /** Optional WAILA/UI display name component (`null` uses translatable `fluid.<ns>.<name>`). */
    var displayName: Component? = null

    /**
     * Whether default vanilla water particles (`splash`, `bubble`, `underwater`) remain enabled for this fluid.
     * Defaults to `false` so custom fluids use only their configured [particles].
     */
    var vanillaParticles: Boolean = false

    private val particlesBuilder = FluidParticlesBuilder()

    /** Ambient particles spawned in/on top of visible fluid cells. */
    var ambientParticle: FluidParticle?
        get() = particlesBuilder.ambient
        set(value) { particlesBuilder.ambient = value }

    /** Particles spawned while an entity moves inside this fluid. */
    var swimParticle: FluidParticle?
        get() = particlesBuilder.swim
        set(value) { particlesBuilder.swim = value }

    /** Particles spawned when an entity enters this fluid. */
    var splashParticle: FluidParticle?
        get() = particlesBuilder.splash
        set(value) { particlesBuilder.splash = value }

    /** Particles spawned around submerged viewers in this fluid. */
    var underwaterParticle: FluidParticle?
        get() = particlesBuilder.underwater
        set(value) { particlesBuilder.underwater = value }

    /** Particles spawned beneath ceiling blocks directly under this fluid. */
    var dripParticle: FluidParticle?
        get() = particlesBuilder.drip
        set(value) { particlesBuilder.drip = value }

    /** Configures custom particles for this fluid; omitted entries keep vanilla water behavior. */
    fun particles(configure: FluidParticlesBuilder.() -> Unit) {
        particlesBuilder.apply(configure)
    }

    /** The fluid's texture, any path below `textures/` of your addon. */
    fun texture(path: String) {
        texture = if (':' in path) Key.key(path) else Key.key(id.namespace(), path)
    }

    /** Whether this fluid can waterlog slabs, stairs, fences and other waterloggable blocks (`true` by default). */
    var waterloggable: Boolean = true

    internal fun build(
        biomeKey: ResourceKey<Biome>? = null,
        waterRgb: Int = (color ?: Fluids.DEFAULT_WATER_COLOR) and 0xFFFFFF,
        fogRgb: Int = (fogColor ?: FluidMath.darkenRgb(waterRgb, 0.45)) and 0xFFFFFF
    ): FluidType {
        val texture = requireNotNull(texture) { "${id.asString()}: a fluid needs a texture" }
        require(flowTicks > 0) { "${id.asString()}: flowTicks must be positive" }
        require(spread in 1..7) { "${id.asString()}: spread must be within 1..7" }
        require(drag > 0.0 && drag <= 1.0) { "${id.asString()}: drag must be within 0..1" }
        require(damage >= 0.0) { "${id.asString()}: damage cannot be negative" }
        return FluidType(
            id,
            texture,
            flowTicks,
            spread,
            drag,
            buoyancy,
            damage,
            extinguishes,
            color?.and(0xFFFFFF),
            fogColor?.and(0xFFFFFF),
            particlesBuilder.build(),
            displayName,
            damageTypeKey,
            biomeKey,
            waterRgb and 0xFFFFFF,
            fogRgb and 0xFFFFFF,
            vanillaParticles,
            waterloggable
        )
    }
}
