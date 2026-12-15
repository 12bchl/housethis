package app.housethis.core.tagging

import app.housethis.core.capture.HouseThisJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TagLibraryTest {
    private val library = TagLibrary()
        .withTag(Tag("1", "NE corner"))
        .withTag(Tag("2", "Door top", scope = "kitchen"))

    @Test
    fun autoNamesContinueFromLargestInScope() {
        assertEquals("P1", library.nextAutoName(GLOBAL_SCOPE))
        val more = library.withTag(Tag("3", "P4")).withTag(Tag("4", "P2")).withTag(Tag("5", "P9", scope = "kitchen"))
        assertEquals("P5", more.nextAutoName(GLOBAL_SCOPE))
        assertEquals("P10", more.nextAutoName("kitchen"))
    }

    @Test
    fun findsByNameIgnoringCaseAndWhitespaceWithinScope() {
        assertEquals("1", library.findByName(" ne CORNER ", GLOBAL_SCOPE)?.id)
        assertNull(library.findByName("Door top", GLOBAL_SCOPE))
        assertEquals(listOf("2"), library.inScope("kitchen").map { it.id })
    }

    @Test
    fun withTagReplacesSameId() {
        assertEquals("renamed", library.withTag(Tag("1", "renamed")).byId("1")?.name)
        assertEquals(2, library.withTag(Tag("1", "renamed")).tags.size)
    }

    @Test
    fun roundTripsThroughJson() {
        assertEquals(library, HouseThisJson.decodeFromString<TagLibrary>(HouseThisJson.encodeToString(library)))
    }
}
