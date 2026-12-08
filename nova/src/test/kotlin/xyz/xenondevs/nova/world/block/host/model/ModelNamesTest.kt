package xyz.xenondevs.nova.world.block.host.model

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ModelNamesTest {

    @Test fun primaryHostKeepsTheBaseName() {
        assertEquals("amethyst_torch", ModelNames.baseFor("amethyst_torch", "torch", "torch"))
    }

    @Test fun companionHostAddsTheDistinguishingWords() {
        assertEquals("amethyst_torch_wall", ModelNames.baseFor("amethyst_torch", "torch", "wall_torch"))
        assertEquals("ruby_vines_plant", ModelNames.baseFor("ruby_vines", "twisting_vines", "twisting_vines_plant"))
    }

    @Test fun companionWithoutNewWordsKeepsTheBase() {
        assertEquals("x", ModelNames.baseFor("x", "stone_slab", "slab_stone"))
    }

    @Test fun renameKeepsTheSuffix() {
        assertEquals("maple_stairs_inner", ModelNames.rename("warped_stairs_inner", "warped_stairs", "maple_stairs"))
        assertEquals("maple_stairs", ModelNames.rename("warped_stairs", "warped_stairs", "maple_stairs"))
    }

    @Test fun renameFallsBackToTheKnownSuffix() {
        assertEquals("maple_slab_post", ModelNames.rename("other_post", "warped_slab", "maple_slab"))
    }

    @Test fun doubleSlabIsNotTheHalfSlab() {
        // warped_slab.json: bottom -> warped_slab, top -> warped_slab_top, double -> warped_planks
        val half = ModelNames.rename("warped_slab", "warped_slab", "maple_slab")
        val top = ModelNames.rename("warped_slab_top", "warped_slab", "maple_slab")
        val double = ModelNames.rename("warped_planks", "warped_slab", "maple_slab")
        assertEquals("maple_slab", half)
        assertEquals("maple_slab_top", top)
        assertEquals("maple_slab_double", double)
    }

    @Test fun pickleAndEggNamesAreTheSuffixThemselves() {
        assertEquals("p_two_sea_pickles", ModelNames.rename("two_sea_pickles", "sea_pickle", "p"))
    }
}
