package xyz.xenondevs.nova.world.block.host

import xyz.xenondevs.nova.world.block.host.optimize.OptimizeService
import xyz.xenondevs.nova.world.block.host.world.Engine
import xyz.xenondevs.nova.initialize.DisableFun
import xyz.xenondevs.nova.initialize.InternalInit
import xyz.xenondevs.nova.initialize.InternalInitStage

/**
 * Starts and stops the world side of the host-block engine. Nothing runs when no addon registered a block.
 */
internal object HostEngine {

    @InternalInit(stage = InternalInitStage.POST_WORLD)
    private fun start() {
        Engine.start()
        OptimizeService.start()
    }

    @DisableFun
    private fun stop() {
        OptimizeService.stop()
        Engine.stop()
    }

}
