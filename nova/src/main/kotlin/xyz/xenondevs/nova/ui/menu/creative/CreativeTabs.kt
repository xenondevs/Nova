package xyz.xenondevs.nova.ui.menu.creative

import xyz.xenondevs.nova.registry.EngineRegistry
import java.util.Collections
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.ItemType
import xyz.xenondevs.invui.gui.Gui
import xyz.xenondevs.invui.gui.Markers
import xyz.xenondevs.invui.gui.PagedGui
import xyz.xenondevs.invui.item.Item
import xyz.xenondevs.invui.item.ItemBuilder
import xyz.xenondevs.invui.window.Window
import xyz.xenondevs.nova.addon.Addon
import xyz.xenondevs.nova.registry.RegistryEntry

/**
 * Per-addon creative tabs, and the menu that shows them.
 *
 * ## Why this is a GUI and not a real creative tab
 *
 * The vanilla creative inventory is assembled entirely on the client, from the
 * client's own item registry. No packet adds a tab or inserts an item into one;
 * the server never transmits creative contents at all. That is why this engine
 * presents a chest GUI that behaves like a creative menu.
 *
 * Writing a *painting* model into the resource pack, so entries ride along in
 * the vanilla Decorations tab, was considered and rejected: it only works for items that can masquerade as paintings, it
 * consumes a vanilla registry slot per entry, and it dumps every addon's
 * content into one shared tab with no grouping. A GUI gives real per-addon
 * tabs, pagination and click-to-give, and can never desync from the client's
 * registry.
 *
 * ## Ownership
 *
 * Tabs are keyed by the **registering addon**, so each addon gets its own tab
 * with its own icon and title and the host engine never appears as the owner of
 * another addon's content.
 * [EngineRegistry][xyz.xenondevs.nova.registry.EngineRegistry] files items into their
 * addon's tab automatically.
 */
/** Nova's own `Addon.id` is internal, so the namespace is derived the same way. */
internal val Addon.namespaceId: String
    get() = pluginMeta.name.lowercase()

/**
 * [Item.builder] returns `Item.Builder<?>`, which Kotlin sees as a star
 * projection and therefore refuses to call methods on. The cast re-opens the
 * self type; it is safe because every builder returned by InvUI is its own
 * self type by contract.
 */
@Suppress("UNCHECKED_CAST")
private fun itemBuilder(): Item.Builder<*> =
    Item.builder() as Item.Builder<Item.Builder<*>>

object CreativeTabs {

    /** Slots of the 9x4 content area. */
    private const val PAGE_SIZE = 36

    /** Tab buttons that fit on the control row, beside the two page arrows. */
    private const val TAB_BUTTONS = 7

    /** Registration order is preserved, so a tab lists items as declared. */
    private val tabs = LinkedHashMap<String, Tab>()

    /** One addon's tab. */
    class Tab internal constructor(
        /** The owning addon's namespace, e.g. `myaddon`. */
        val namespace: String
    ) {
        internal val items = ArrayList<RegistryEntry.Paper<ItemType>>()
        internal var iconOverride: ItemStack? = null
        internal var titleOverride: Component? = null

        /** Button icon; defaults to the first registered item. */
        val icon: ItemStack
            get() = iconOverride?.clone()
                ?: items.firstOrNull()?.get()?.createItemStack()
                ?: ItemType.BARRIER.createItemStack()

        /** Tab title; defaults to `itemGroup.<namespace>` with a capitalized namespace fallback. */
        val title: Component
            get() = titleOverride ?: Component.translatable(
                "itemGroup.$namespace",
                namespace.replaceFirstChar(Char::uppercaseChar)
            ).color(NamedTextColor.WHITE)

        /** Items in this tab, in registration order. */
        val contents: List<RegistryEntry.Paper<ItemType>> get() = Collections.unmodifiableList(items)
    }

    /**
     * Adds [item] to [addon]'s tab, creating the tab on first use.
     *
     * Re-registering the same item is a no-op, so calling this alongside
     * [EngineRegistry.item][xyz.xenondevs.nova.registry.EngineRegistry.item] is
     * harmless.
     */
    fun register(addon: Addon, item: RegistryEntry.Paper<ItemType>) {
        val tab = tabs.getOrPut(addon.namespace()) { Tab(addon.namespace()) }
        if (item !in tab.items) tab.items += item
    }

    /** Sets [addon]'s tab icon and/or title; nulls leave the current value alone. */
    fun configure(addon: Addon, icon: ItemStack? = null, title: Component? = null) {
        val tab = tabs.getOrPut(addon.namespace()) { Tab(addon.namespace()) }
        icon?.let { tab.iconOverride = it }
        title?.let { tab.titleOverride = it }
    }

    /** Every tab that currently holds at least one item. */
    fun tabs(): List<Tab> = tabs.values.filter { it.items.isNotEmpty() }

    /** The tab owned by [namespace], or null. */
    fun tab(namespace: String): Tab? = tabs[namespace]

    /**
     * Opens the creative menu for [player], starting on [namespace]'s tab if
     * given and non-empty.
     */
    @JvmOverloads
    fun open(player: Player, namespace: String? = null) {
        val all = tabs()

        if (all.isEmpty()) {
            openWindow(player, Component.translatable("menu.nova.host_creative.title"), emptyGui())
            return
        }

        val index = all.indexOfFirst { it.namespace == namespace }.coerceAtLeast(0)
        openTab(player, all, index)
    }

    /**
     * Builds and opens the window for a single tab.
     *
     * Switching tabs reopens the window rather than swapping pages inside one,
     * because the window title carries the tab name and an inventory title is
     * fixed for the lifetime of the open screen.
     */
    private fun openTab(player: Player, all: List<Tab>, index: Int) {
        val tab = all[index]

        val content = tab.items.map { novaItem ->
            // Built once per open, not per redraw: a RegistryEntry.Paper<ItemType>'s stack is
            // immutable for a given item, and the click handler clones before
            // handing anything to the player.
            val template = novaItem.get().createItemStack()
            itemBuilder()
                .setItemProvider(template)
                .addClickHandler { click ->
                    val give = template.clone()
                    if (click.clickType.isShiftClick)
                        give.amount = give.maxStackSize
                    // Whatever does not fit is dropped, so a full inventory
                    // never silently swallows the item.
                    click.player.inventory.addItem(give).values.forEach {
                        click.player.world.dropItem(click.player.location, it)
                    }
                }
                .build()
        }

        val gui = PagedGui.itemsBuilder()
            .setStructure(
                "x x x x x x x x x",
                "x x x x x x x x x",
                "x x x x x x x x x",
                "x x x x x x x x x",
                "0 1 2 3 4 5 6 < >"
            )
            .addIngredient('x', Markers.CONTENT_LIST_SLOT_HORIZONTAL)
            .setContent(content)

        // Tab strip, scrolled so the active tab stays visible when an
        // installation has more addons than the row can show at once.
        val first = (index - TAB_BUTTONS + 1).coerceAtLeast(0)
        repeat(TAB_BUTTONS) { slot ->
            val ch = '0' + slot
            val target = first + slot

            if (target >= all.size) {
                gui.addIngredient(ch, filler())
            } else {
                val t = all[target]
                val active = target == index
                gui.addIngredient(ch, tabButton(t, active, all, target))
            }
        }

        // The arrows need the finished gui, which does not exist yet, so they
        // reach it through a holder that is filled in immediately below.
        var built: PagedGui<Item>? = null
        gui.addIngredient('<', pageButton(-1) { built })
        gui.addIngredient('>', pageButton(+1) { built })

        val finished = gui.build()
        built = finished

        openWindow(player, tab.title, finished)
    }

    private fun tabButton(tab: Tab, active: Boolean, all: List<Tab>, index: Int): Item =
        itemBuilder()
            .setItemProvider(
                ItemBuilder(tab.icon)
                    .setName(
                        tab.title
                            .decoration(TextDecoration.ITALIC, false)
                            .let { if (active) it.decorate(TextDecoration.UNDERLINED) else it }
                    )
                    .addLoreLines(
                        Component.translatable(
                            "menu.nova.host_creative.items_count",
                            NamedTextColor.DARK_GRAY,
                            Component.text(tab.items.size)
                        ).decoration(TextDecoration.ITALIC, false)
                    )
                    .get()
            )
            .addClickHandler { click ->
                if (!active) openTab(click.player, all, index)
            }
            .build()

    /**
     * A page arrow.
     *
     * The gui is reached through the click rather than captured, so the button
     * works no matter which gui instance it ends up in, and the page is clamped
     * so the arrows are inert at the ends instead of throwing.
     */
    private fun pageButton(delta: Int, gui: () -> PagedGui<Item>?): Item =
        itemBuilder()
            .setItemProvider(
                ItemBuilder(ItemType.ARROW.createItemStack())
                    .setName(
                        Component.translatable(
                            if (delta < 0) "menu.nova.host_creative.previous_page" else "menu.nova.host_creative.next_page",
                            NamedTextColor.GRAY
                        ).decoration(TextDecoration.ITALIC, false)
                    )
                    .get()
            )
            .updateOnClick()
            .addClickHandler { _ ->
                val paged = gui() ?: return@addClickHandler
                val next = paged.page + delta
                // Clamped rather than wrapped, so the arrows are simply inert
                // at the ends, exactly like Nova's own paged menus.
                if (next in 0 until paged.pageCount) paged.page = next
            }
            .build()

    private fun filler(): Item =
        Item.simple(
            ItemBuilder(ItemType.GRAY_STAINED_GLASS_PANE.createItemStack())
                .setName(Component.empty())
                .get()
        )

    private fun emptyGui(): Gui =
        Gui.builder()
            .setStructure(
                "         ",
                "    #    ",
                "         "
            )
            .addIngredient(
                '#',
                Item.simple(
                    ItemBuilder(ItemType.BARRIER.createItemStack())
                        .setName(
                            Component.translatable("menu.nova.host_creative.empty", NamedTextColor.RED)
                                .decoration(TextDecoration.ITALIC, false)
                        )
                        .get()
                )
            )
            .build()

    private fun openWindow(player: Player, title: Component, gui: Gui) {
        Window.builder()
            .setUpperGui(gui)
            .setTitle(title)
            .setViewer(player)
            .build()
            .open()
    }
}
