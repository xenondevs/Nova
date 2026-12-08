@file:OptIn(InternalResourcePackDTO::class)

package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.nova.resources.ResourcePath
import xyz.xenondevs.nova.resources.ResourceType
import xyz.xenondevs.nova.resources.builder.ResourcePackBuilder
import xyz.xenondevs.nova.resources.builder.data.InternalResourcePackDTO
import xyz.xenondevs.nova.resources.builder.data.ParticleDefinition
import xyz.xenondevs.nova.world.fluid.FluidType
import xyz.xenondevs.nova.world.fluid.Fluids
import kotlin.reflect.KClass

/**
 * Registers WAILA sprite icons for custom fluids from their configured textures,
 * and disables default vanilla water entry/submerged particles when configured.
 * Fluid rendering in the world uses real vanilla water tinted by each fluid's custom biome.
 */
internal class FluidIconTask(private val builder: ResourcePackBuilder) : PackTask {

    override val runsAfter: Set<KClass<out PackTask>> = setOf(ModelContent.LoadCustom::class)
    override val runsBefore: Set<KClass<out PackTask>> = setOf(WailaIconTask::class)

    override suspend fun run() {
        if (Fluids.isEmpty())
            return
        var registered = 0
        for (type in Fluids.all()) {
            if (registerIcon(type))
                registered++
        }
        if (Fluids.all().any { !it.vanillaParticles }) {
            val emptyParticle = ParticleDefinition(listOf(ResourcePath(ResourceType.ParticleTexture, "nova", "empty")))
            for (particle in VANILLA_WATER_PARTICLES) {
                builder.writeJson(
                    ResourcePath.of(ResourceType.ParticleDefinition, particle),
                    emptyParticle
                )
            }
            builder.logger.info("fluids: suppressed default vanilla water particles (${VANILLA_WATER_PARTICLES.joinToString()})")
        }
        builder.logger.info("fluids: $registered fluid icon(s) registered")
    }

    /**
     * Registers the WAILA icon for [type]: uses its registered bucket's inventory icon if present,
     * otherwise falls back to its fluid texture.
     */
    private fun registerIcon(type: FluidType): Boolean {
        val iconId = WailaIcons.fluidIcon(type.id)
        val bucket = Fluids.bucketOf(type)?.key
        if (bucket != null) {
            WailaIcons.register(iconId, WailaIcons.Source.Item(bucket, fallbackTexture = type.texture))
            return true
        }
        val texture = ResourcePath(ResourceType.Texture, type.texture.namespace(), type.texture.value())
        if (builder.findOrNull(texture) == null) {
            builder.logger.warn("fluids: texture ${type.texture.asString()} of ${type.id.asString()} not found, WAILA icon skipped")
            return false
        }
        WailaIcons.register(iconId, WailaIcons.Source.Sprite(type.texture))
        return true
    }

    private companion object {
        val VANILLA_WATER_PARTICLES = listOf("splash", "bubble", "underwater")
    }

}
