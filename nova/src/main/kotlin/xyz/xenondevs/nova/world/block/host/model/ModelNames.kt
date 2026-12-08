package xyz.xenondevs.nova.world.block.host.model

/**
 * Maps the model names found in a vanilla blockstate file onto the addon's own
 * model names.
 *
 * Vanilla's `warped_stairs.json` points at `block/warped_stairs_inner`; an addon
 * block built on the stairs family ships `block/<name>_inner` instead. The
 * suffix is what carries the shape, so the prefix is swapped and the suffix kept.
 */
object ModelNames {

    /**
     * The base name of the models a block uses on [host].
     *
     * A shape can have companion hosts (a torch becomes a wall torch against a wall, a vine
     * grows a plant stem). The primary host keeps the block's own base name; a companion adds
     * the words that tell it apart: base `amethyst_torch` is `amethyst_torch_wall` on
     * `soul_wall_torch`, and `ruby_vines_plant` on `twisting_vines_plant`.
     */
    fun baseFor(ourBase: String, primaryHost: String, host: String): String {
        if (host == primaryHost) return ourBase
        val known = primaryHost.split('_').toSet()
        val extra = host.split('_').filter { it !in known }
        return if (extra.isEmpty()) ourBase else ourBase + "_" + extra.joinToString("_")
    }

    /**
     * Rewrites a vanilla model name into ours, keeping the suffix.
     *
     * The prefix inside a blockstate file is not always the block name --
     * `warped_slab.json`'s `type=double` variant points at `warped_planks`, not
     * `warped_slab`, since a double slab is drawn as the full block. When the
     * expected prefix does not match, the longest known suffix is used instead.
     */
    fun rename(vanillaModel: String, vanillaBase: String, ourBase: String): String {
        if (vanillaModel == vanillaBase) return ourBase
        if (vanillaModel.startsWith("${vanillaBase}_"))
            return ourBase + vanillaModel.removePrefix(vanillaBase)

        for (suffix in SUFFIXES) {
            // `endsWith` alone was not enough. Sea pickles and turtle eggs are
            // the two shapes whose *whole* model name is the variant word --
            // `two_sea_pickles`, `four_very_cracked_turtle_eggs` -- with no
            // block-name prefix in front of it, so there is no underscore to
            // match on and every one of them fell through to the bare base.
            // All eight pickle states resolved to a single model, and eleven of
            // the twelve turtle egg states did the same: the count and the
            // cracks never showed. Matching the name itself as well fixes both.
            if (vanillaModel == suffix || vanillaModel.endsWith("_$suffix"))
                return "${ourBase}_$suffix"
        }
        // A model that belongs to neither the host's own family nor a known variant is the *full block* a slab
        // turns into when doubled (`warped_slab`'s `type=double` points at `warped_planks`). It must not share the
        // slab's own name: the half slab and the double slab would then be one model.
        if (vanillaBase.endsWith("_slab")) return "${ourBase}_double"
        return ourBase
    }

    /**
     * Every suffix vanilla uses for the twelve host shapes, longest first so
     * `side_alt` is matched before `side` and `post_ends` before `post`.
     */
    private val SUFFIXES = listOf(
        "bottom_left_open", "bottom_right_open", "top_left_open", "top_right_open",
        "bottom_left", "bottom_right", "top_left", "top_right",
        "post_ends", "side_tall", "wall_open", "side_alt", "cap_alt",
        "pressed", "inner", "outer", "open", "wall", "post", "side", "cap",
        "bottom", "top", "down",
        // shelf-specific variants
        "unconnected", "unpowered", "center", "left", "right",
        // sea pickles: full count+dead words, so counts never collapse
        "four_dead_sea_pickles", "three_dead_sea_pickles", "two_dead_sea_pickles",
        "four_sea_pickles", "three_sea_pickles", "two_sea_pickles",
        "dead_sea_pickle", "sea_pickle",
        // turtle eggs: full count+crack words for the same reason
        "four_very_cracked_turtle_eggs", "three_very_cracked_turtle_eggs",
        "two_very_cracked_turtle_eggs", "four_slightly_cracked_turtle_eggs",
        "three_slightly_cracked_turtle_eggs", "two_slightly_cracked_turtle_eggs",
        "four_turtle_eggs", "three_turtle_eggs", "two_turtle_eggs",
        "very_cracked_turtle_egg", "slightly_cracked_turtle_egg", "turtle_egg",
        // lit/unlit twins whose unlit model drops the block-name prefix
        // (`soul_campfire` -> `campfire_off`), so the prefix rule misses it
        "off", "on", "lit",
        // cake slices, snow heights
        "slice1", "slice2", "slice3", "slice4", "slice5", "slice6",
        "height2", "height4", "height6", "height8", "height10", "height12", "height14",
        // rails, pistons, redstone, farmland, brewing stand, etc.
        "powered", "sticky", "triggered", "active", "moist", "extended", "short", "corner",
        "horizontal", "vertical", "normal", "locked", "conditional",
        "ascending_ne", "ascending_nw", "ascending_se", "ascending_sw",
        "raised_ne", "raised_nw", "raised_se", "raised_sw",
        "bottle0", "bottle1", "bottle2",
        "stage0", "stage1", "stage2", "stage3", "stage4", "stage5", "stage6", "stage7",
        "age0", "age1", "age2", "age3",
        "wall_inventory", "inventory",
        "1", "2", "3", "4"
    ).sortedByDescending { it.length }
}
