package xyz.xenondevs.nova.world.item.behavior

import io.papermc.paper.event.entity.EntityEquipmentChangedEvent
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import xyz.xenondevs.nova.util.playSound

/**
 * Gives the custom elytra vanilla's own equip sound.
 *
 * ## Why it is needed
 *
 * Equip sounds come from the `minecraft:equippable` component's `equip_sound`.
 * A Nova item is a different item to the client, so that component never fires
 * on its own and the elytra was silent when put on or taken off.
 *
 * `ITEM_ARMOR_EQUIP_ELYTRA` is played on both put-on and take-off, matching
 * vanilla, which uses the same clip for both.
 *
 * The gliding rustle (`ITEM_ELYTRA_FLYING`) is intentionally not played here:
 * it was an addition beyond what vanilla's own equip-sound component provides,
 * and is removed on request.
 */
object ElytraBehavior : ItemBehavior by ConfigurableElytraBehavior() {

    /** Creates an [ElytraBehavior] with custom equip sound, volume, and pitch. */
    @JvmOverloads
    fun configurable(
        equipSound: net.kyori.adventure.key.Key? = null,
        volume: Float = 1.0f,
        pitch: Float = 1.0f
    ): ItemBehavior = ConfigurableElytraBehavior(equipSound, volume, pitch)

}

private class ConfigurableElytraBehavior(
    private val equipSound: net.kyori.adventure.key.Key? = null,
    private val volume: Float = 1.0f,
    private val pitch: Float = 1.0f
) : ItemBehavior {

    /**
     * Plays the equip sound when the elytra is put on, and again when removed.
     *
     * [equipped] tells the two apart; vanilla uses the same clip for both.
     */
    override fun handleEquip(
        player: Player,
        itemStack: ItemStack,
        slot: EquipmentSlot,
        equipped: Boolean,
        event: EntityEquipmentChangedEvent
    ) {
        if (slot != EquipmentSlot.CHEST) return
        val key = equipSound
        if (key != null) {
            player.world.playSound(player.location, key.asString(), org.bukkit.SoundCategory.PLAYERS, volume, pitch)
        } else {
            player.world.playSound(player.location, Sound.ITEM_ARMOR_EQUIP_ELYTRA, volume, pitch)
        }
    }
}
