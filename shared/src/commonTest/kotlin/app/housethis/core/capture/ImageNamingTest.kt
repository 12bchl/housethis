package app.housethis.core.capture

import kotlin.test.Test
import kotlin.test.assertEquals

class ImageNamingTest {
    @Test
    fun firstNameInScopeIsOne() {
        assertEquals("global_1", ImageNaming.next(emptyList(), "global"))
    }

    @Test
    fun followsLargestOrderIgnoringOtherNames() {
        val existing = listOf("global_2", null, "global_10", "kitchen_40", "global_x", "global_3")
        assertEquals("global_11", ImageNaming.next(existing, "global"))
        assertEquals("kitchen_41", ImageNaming.next(existing, "kitchen"))
    }
}
