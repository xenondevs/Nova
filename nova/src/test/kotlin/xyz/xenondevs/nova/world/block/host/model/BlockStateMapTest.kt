package xyz.xenondevs.nova.world.block.host.model

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlockStateMapTest {

    @BeforeEach fun install() {
        BlockStateMap.install(mapOf(
            "stairs" to """{"variants":{
                "facing=east,half=bottom,shape=straight":{"model":"block/stairs"},
                "facing=south,half=bottom,shape=straight":{"model":"block/stairs","y":90,"uvlock":true},
                "facing=east,half=bottom,shape=inner_left":{"model":"block/stairs_inner","y":270}}}""",
            "petals" to """{"multipart":[
                {"when":{"flower_amount":"1|2|3|4"},"apply":{"model":"block/p_1"}},
                {"when":{"flower_amount":"2|3|4"},"apply":{"model":"block/p_2"}},
                {"when":{"flower_amount":"3|4"},"apply":{"model":"block/p_3"}},
                {"apply":{"model":"block/always"}}]}""",
            "fancy" to """{"multipart":[
                {"when":{"OR":[{"north":"true"},{"south":"true"}]},"apply":{"model":"block/ns"}},
                {"when":{"AND":[{"east":"true"},{"west":"true"}]},"apply":{"model":"block/ew"}}]}"""
        ))
    }

    @AfterEach fun reset() = BlockStateMap.install(emptyMap())

    @Test fun variantsMatchTheFullState() {
        val p = BlockStateMap.partsFor("stairs", mapOf("facing" to "south", "half" to "bottom", "shape" to "straight")).single()
        assertEquals("stairs", p.model)
        assertEquals(90f, p.yRot)
        assertTrue(p.uvLock)
    }

    @Test fun variantsCarryRotation() {
        val p = BlockStateMap.partsFor("stairs", mapOf("facing" to "east", "half" to "bottom", "shape" to "inner_left")).single()
        assertEquals("stairs_inner", p.model)
        assertEquals(270f, p.yRot)
    }

    @Test fun multipartCumulates() {
        fun models(n: Int) = BlockStateMap.partsFor("petals", mapOf("flower_amount" to "$n")).map { it.model }
        assertEquals(listOf("p_1", "always"), models(1))
        assertEquals(listOf("p_1", "p_2", "always"), models(2))
        assertEquals(listOf("p_1", "p_2", "p_3", "always"), models(4))
    }

    @Test fun orAndConditions() {
        fun models(vararg on: String) = BlockStateMap.partsFor("fancy",
            listOf("north", "south", "east", "west").associateWith { (it in on).toString() }).map { it.model }
        assertEquals(listOf("ns"), models("south"))
        assertEquals(emptyList(), models("east"))
        assertEquals(listOf("ew"), models("east", "west"))
        assertEquals(listOf("ns", "ew"), models("north", "east", "west"))
    }

    @Test fun unknownBlockIsEmpty() {
        assertTrue(BlockStateMap.partsFor("nothing", emptyMap()).isEmpty())
    }
}
