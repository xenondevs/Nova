package xyz.xenondevs.nova.ui

import io.papermc.paper.adventure.PaperAdventure
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.time.Instant
import java.util.Optional
import net.kyori.adventure.text.Component
import net.minecraft.advancements.Advancement
import net.minecraft.advancements.AdvancementHolder
import net.minecraft.advancements.AdvancementProgress
import net.minecraft.advancements.AdvancementRequirements
import net.minecraft.advancements.AdvancementRewards
import net.minecraft.advancements.AdvancementType
import net.minecraft.advancements.CriterionProgress
import net.minecraft.advancements.DisplayInfo
import net.minecraft.advancements.triggers.CriteriaTriggers
import net.minecraft.advancements.triggers.Criterion
import net.minecraft.advancements.triggers.ImpossibleTrigger
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStackTemplate
import org.bukkit.craftbukkit.entity.CraftPlayer
import org.bukkit.craftbukkit.inventory.CraftItemStack
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * Advancement-style toast notifications, with any item as the icon.
 *
 * ## How a toast is produced
 *
 * Minecraft has no "show a toast" packet. The toast is a side effect of an
 * advancement being *granted*: the client pops one whenever it receives an
 * advancement whose display info says `showToast`, with its progress complete.
 *
 * So one is fabricated: an advancement that exists only in the packet, never on
 * the server's advancement tree, is sent to the player with its single criterion
 * already satisfied, and is removed again in the very next packet. The client
 * shows the toast and forgets the advancement; nothing is written to the
 * player's advancement file and the advancements screen is untouched.
 *
 * The criterion is `minecraft:impossible`, exactly as vanilla's own
 * datapack-less toasts do it — it can never be triggered by gameplay, so the
 * fabricated advancement cannot be completed a second time by accident.
 *
 * ## Why the constructor is reflective
 *
 * [AdvancementProgress] can only be built empty through its public constructor,
 * and an empty progress is not "done" — the client would receive the
 * advancement but show no toast. The constructor that takes a criteria map is
 * private, so it is opened with a private lookup. That is a single, cached
 * [java.lang.invoke.MethodHandle]; if it ever stops working, [sendToast]
 * degrades to doing nothing rather than throwing into a caller's event handler.
 *
 * ## Icons
 *
 * The icon is an ordinary [ItemStack], so a custom Nova item works exactly like
 * a vanilla one — it carries its own `item_model` component and the client
 * renders it through the resource pack. On 26.2 `DisplayInfo` takes an
 * [ItemStackTemplate] rather than an `ItemStack`, which is what
 * [ItemStackTemplate.fromStack] converts to.
 */
object Toasts {

    /**
     * Identifier of the throwaway advancement.
     *
     * It is removed in the same tick it is added, so one id is enough for every
     * toast and for every player.
     */
    private val TOAST_ID: Identifier =
        Identifier.fromNamespaceAndPath("nova", "toast")

    private val REQUIREMENTS = AdvancementRequirements(listOf(listOf("trigger")))

    private val CRITERIA: Map<String, Criterion<*>> = mapOf(
        "trigger" to CriteriaTriggers.IMPOSSIBLE.createCriterion(ImpossibleTrigger.TriggerInstance())
    )

    /** Private `AdvancementProgress(Map)`, opened once. Null when unavailable. */
    private val progressCtor = runCatching {
        MethodHandles
            .privateLookupIn(AdvancementProgress::class.java, MethodHandles.lookup())
            .findConstructor(
                AdvancementProgress::class.java,
                MethodType.methodType(Void.TYPE, Map::class.java)
            )
    }.getOrNull()

    /** The three vanilla toast frames. */
    enum class Frame(internal val nms: AdvancementType) {
        /** Plain frame, "Advancement Made". */
        TASK(AdvancementType.TASK),

        /** Rounded frame, "Goal Reached". */
        GOAL(AdvancementType.GOAL),

        /** Spiked frame, "Challenge Complete", with the fanfare sound. */
        CHALLENGE(AdvancementType.CHALLENGE);

        companion object {
            /** Lenient parse for config values; unknown names fall back to [GOAL]. */
            fun of(name: String?): Frame =
                entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: GOAL
        }
    }

    /**
     * Shows [player] a toast with [icon] and [title].
     *
     * [description] is only visible in the advancement screen, which this
     * advancement never reaches, so it defaults to empty — the toast itself
     * shows the frame's own header plus the title.
     *
     * Safe to call for an offline or disconnecting player: the send is guarded.
     */
    @JvmStatic
    @JvmOverloads
    fun sendToast(
        player: Player,
        icon: ItemStack,
        title: Component,
        frame: Frame = Frame.GOAL,
        description: Component? = null
    ) {
        val ctor = progressCtor ?: return

        runCatching {
            val display = DisplayInfo(
                ItemStackTemplate.fromStack(CraftItemStack.asNMSCopy(icon)),
                PaperAdventure.asVanilla(title),
                description?.let(PaperAdventure::asVanilla)
                    ?: net.minecraft.network.chat.Component.empty(),
                Optional.empty(),
                frame.nms,
                /* showToast = */ true,
                /* announceChat = */ false,
                /* hidden = */ true
            )

            val advancement = Advancement(
                Optional.empty(),
                Optional.of(display),
                AdvancementRewards.EMPTY,
                CRITERIA,
                REQUIREMENTS,
                /* sendsTelemetryEvent = */ false,
                Optional.empty()
            )

            val holder = AdvancementHolder(TOAST_ID, advancement)

            val progress = ctor.invoke(
                mapOf("trigger" to CriterionProgress(Instant.now()))
            ) as AdvancementProgress

            val connection = (player as CraftPlayer).handle.connection

            // Add it, complete, which is what makes the client pop the toast.
            connection.send(
                ClientboundUpdateAdvancementsPacket(
                    false,
                    listOf(ClientboundUpdateAdvancementsPacket.PositionedAdvancement(holder, 0f, 0f)),
                    emptySet(),
                    mapOf(TOAST_ID to progress),
                    /* showAdvancements = */ true
                )
            )

            // And take it straight back out, so it never appears in the
            // advancement screen and the same id can be reused immediately.
            connection.send(
                ClientboundUpdateAdvancementsPacket(
                    false,
                    emptyList(),
                    setOf(TOAST_ID),
                    emptyMap(),
                    false
                )
            )
        }
    }

    /** Convenience overload taking a plain string title. */
    @JvmStatic
    @JvmOverloads
    fun sendToast(
        player: Player,
        icon: ItemStack,
        title: String,
        frame: Frame = Frame.GOAL
    ) = sendToast(player, icon, Component.text(title), frame)
}
