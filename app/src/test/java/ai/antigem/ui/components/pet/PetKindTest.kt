package ai.antigem.ui.components.pet

import org.junit.Assert.assertEquals
import org.junit.Test

class PetKindTest {
    @Test
    fun lambieIsTheOnlyBuiltInPet() {
        assertEquals(listOf(PetKind.LAMBIE), PetKind.drawn)
        assertEquals(PetKind.LAMBIE, PetKind.of("lambie"))
        assertEquals(PetKind.LAMBIE, PetSettings().kind)
    }

    @Test
    fun oldBuiltInSelectionsFallBackToLambieButCustomPacksStaySelectable() {
        val legacyIds = listOf("gemmy", "kitsu", "frost", "beep", "mochi", "cinder", "mist", "lotl")
        legacyIds.forEach { assertEquals(it, PetKind.LAMBIE, PetKind.of(it)) }
        assertEquals(PetKind.PACK, PetKind.of("pack"))
        val custom = PetSettings().withPack("my-pet")
        assertEquals(PetKind.PACK, custom.kind)
        assertEquals("my-pet", custom.packId)
    }
}
