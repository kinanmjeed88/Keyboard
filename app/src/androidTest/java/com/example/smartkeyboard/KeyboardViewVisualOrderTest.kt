package com.example.smartkeyboard

import android.content.Context
import android.graphics.RectF
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.smartkeyboard.keyboard.KeyboardView
import com.example.smartkeyboard.keyboard.Layouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** Exercises the real View geometry and its private hit-testing path on Android. */
@RunWith(AndroidJUnit4::class)
class KeyboardViewVisualOrderTest {
    @Test
    fun arabicDrawingAndTouchUseTheSameNonMirroredOrder() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = KeyboardView(context)
            view.showNumberRow = false
            view.language = Layouts.LANG_AR
            view.measure(
                View.MeasureSpec.makeMeasureSpec(1_080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY)
            )
            view.layout(0, 0, 1_080, 900)

            val placedField = KeyboardView::class.java.getDeclaredField("placed")
            placedField.isAccessible = true
            val placed = placedField.get(view) as List<*>
            val firstRow = placed.take(11)
            assertEquals(11, firstRow.size)
            val placedClass = firstRow.first()!!.javaClass
            val keyField = placedClass.getDeclaredField("key").apply { isAccessible = true }
            val visualField = placedClass.getDeclaredField("visual").apply { isAccessible = true }
            val firstKey = keyField.get(firstRow[0]) as Layouts.KeyDef
            val secondKey = keyField.get(firstRow[1]) as Layouts.KeyDef
            val firstVisual = visualField.get(firstRow[0]) as RectF
            val secondVisual = visualField.get(firstRow[1]) as RectF

            assertEquals("ض", firstKey.label)
            assertEquals("ص", secondKey.label)
            assertTrue("ض must be left of ص", firstVisual.left < secondVisual.left)

            val keyAt = KeyboardView::class.java.getDeclaredMethod(
                "keyAt",
                java.lang.Float.TYPE,
                java.lang.Float.TYPE
            )
            keyAt.isAccessible = true
            assertSame(
                firstRow[0],
                keyAt.invoke(view, firstVisual.centerX(), firstVisual.centerY())
            )
            assertSame(
                firstRow[1],
                keyAt.invoke(view, secondVisual.centerX(), secondVisual.centerY())
            )
        }
    }

    @Test
    fun currencyUsesTheActiveKeyboardLocaleAfterDeviceLocaleChanges() {
        val originalLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.UK)
            val context = ApplicationProvider.getApplicationContext<Context>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val view = KeyboardView(context)
                view.showNumberRow = false
                view.language = Layouts.LANG_AR
                view.setKeyboardLocale(Locale("ar", "IQ"))
                view.togglePage()
                assertEquals("$", view.logicalRows()[1][2].label)

                view.setKeyboardLocale(Locale.GERMANY)
                assertEquals("€", view.logicalRows()[1][2].label)

                Locale.setDefault(Locale.US)
                view.togglePage()
                view.togglePage()
                assertEquals("€", view.logicalRows()[1][2].label)
            }
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun symbolShiftTogglesPagesAndResetsWhenChangingPages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = KeyboardView(context)
            view.language = Layouts.LANG_EN
            assertTrue(view.isLettersPage())

            view.togglePage()
            assertFalse(view.isLettersPage())
            assertFalse(view.isShiftedSymbolsPage())
            view.toggleShift()
            assertTrue(view.isShiftedSymbolsPage())
            view.toggleShift()
            assertFalse(view.isShiftedSymbolsPage())
            view.togglePage()
            assertTrue(view.isLettersPage())
            assertFalse(view.isShiftedSymbolsPage())
        }
    }

    private fun KeyboardView.logicalRows(): List<List<Layouts.KeyDef>> {
        val field = KeyboardView::class.java.getDeclaredField("rows")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return field.get(this) as List<List<Layouts.KeyDef>>
    }
}
