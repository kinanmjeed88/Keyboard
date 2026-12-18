package com.example.smartkeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardPhysicalOrderTest {
    @Test
    fun arabic101IsPhysicalLeftToRightEvenWhenViewDirectionIsRtl() {
        val row = Layouts.buildRows(
            lang = Layouts.LANG_AR,
            pageLetters = true,
            showNumberRow = false,
            arabicNumerals = true,
            shift = false
        ).first()
        assertEquals(listOf("ض", "ص", "ث", "ق"), row.take(4).map { it.label })
        assertEquals("ج", row.last().label)

        val cells = KeyboardPlacementPolicy.placeRow(
            width = 1_100f,
            horizontalPadding = 3f,
            weights = row.map { it.weight }
        )
        assertEquals(row.size, cells.size)
        assertEquals(3f, cells.first().left, 0.0001f)
        assertEquals(1_097f, cells.last().right, 0.001f)
        assertTrue(cells.zipWithNext().all { (left, right) ->
            left.left < left.right && left.right <= right.left + 0.0001f
        })
        // The same cells drive Canvas drawing and keyAt(), so touch order cannot diverge.
        assertTrue(cells.first().left < cells[1].left)
    }

    @Test
    fun weightedSpecialKeysKeepContiguousPhysicalCells() {
        val cells = KeyboardPlacementPolicy.placeRow(600f, 0f, listOf(1f, 4f, 1.5f))
        assertEquals(3, cells.size)
        assertEquals(0f, cells.first().left, 0f)
        assertEquals(600f, cells.last().right, 0.0001f)
        assertTrue(cells[0].right < cells[1].right)
        assertTrue(cells[1].right - cells[1].left > cells[0].right - cells[0].left)
    }
}
