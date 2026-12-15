package com.z150x.app

import com.z150x.app.SetupChecklist.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupChecklistTest {
    @Test fun pointsAtTheFirstOpenStep() {
        assertEquals(Item.PERMISSIONS, SetupChecklist.next(emptySet()))
        assertEquals(Item.KEY, SetupChecklist.next(setOf(Item.PERMISSIONS)))
        // Steps can be done in any order; the pointer skips what is already done.
        assertEquals(Item.PERMISSIONS, SetupChecklist.next(setOf(Item.KEY, Item.DASH)))
        assertEquals(Item.ANDROID_AUTO, SetupChecklist.next(setOf(Item.PERMISSIONS, Item.KEY, Item.DASH)))
        assertNull(SetupChecklist.next(Item.values().toSet()))
    }

    @Test fun showsOnlyWhileWantedAndUnfinished() {
        assertTrue(SetupChecklist.visible(active = true, done = emptySet()))
        assertTrue(SetupChecklist.visible(active = true, done = setOf(Item.PERMISSIONS, Item.KEY, Item.DASH)))
        // Everything done: it goes away by itself.
        assertFalse(SetupChecklist.visible(active = true, done = Item.values().toSet()))
        // «Not now», or a rider from before the list existed: never shown.
        assertFalse(SetupChecklist.visible(active = false, done = emptySet()))
    }
}
