package xyz.xenondevs.nova.resources.builder.task

import xyz.xenondevs.tessera.NioPack
import xyz.xenondevs.tessera.RenderRequest
import xyz.xenondevs.tessera.RenderResult
import xyz.xenondevs.tessera.TesseraRenderer
import xyz.xenondevs.tessera.ZipPack
import java.nio.file.Files
import java.nio.file.Path

/**
 * The only class that touches Nova's model renderer library. Kept apart so that, should the library not be visible
 * to the addon, only creating this class fails (and is caught) instead of the pack task that uses it.
 */
internal class ModelIconRenderer(private val roots: List<Path>) {

    fun renderAll(models: List<String>): List<RenderResult> {
        if (models.isEmpty()) return emptyList()
        val requests = models.map { model ->
            RenderRequest.Model(model, 96, RenderRequest.Format.PNG, RenderRequest.Framing.Gui())
        }
        return TesseraRenderer(roots.map { root -> if (Files.isRegularFile(root)) ZipPack(root.toFile(), null) else NioPack(root) }).use { it.render(requests) }
    }

    fun renderItems(items: List<String>): List<RenderResult> {
        if (items.isEmpty()) return emptyList()
        val requests = items.map { item ->
            RenderRequest.Item(item, 96, RenderRequest.Format.PNG, RenderRequest.Framing.Gui(), RenderRequest.FlatResolution.NATIVE)
        }
        return TesseraRenderer(roots.map { root -> if (Files.isRegularFile(root)) ZipPack(root.toFile(), null) else NioPack(root) }).use { it.render(requests) }
    }
}
