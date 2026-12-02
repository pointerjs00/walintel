package pt.walintel.ui.categories

import android.graphics.Paint
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import pt.walintel.R
import pt.walintel.core.rules.defaultCategories
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconCatalogTest {
    private val paint = Paint().apply {
        typeface = ResourcesCompat.getFont(ApplicationProvider.getApplicationContext(), R.font.material_symbols_rounded)
    }

    @Test
    fun everyNameIsOneGlyphOfTheBundledFont() {
        // The check must be able to fail: a name the font does not know is not a glyph.
        assertFalse(paint.hasGlyph("not_a_symbol_name"))
        val missing = iconCatalog.filterNot { paint.hasGlyph(it) }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun hasAboutSixtyDistinctIconsIncludingTheDefaultCategories() {
        assertEquals(iconCatalog.size, iconCatalog.toSet().size)
        assertTrue(iconCatalog.size in 55..70, "size ${iconCatalog.size}")
        assertEquals(emptyList(), defaultCategories.map { it.icon }.filterNot { it in iconCatalog })
        assertTrue(iconCatalog.containsAll(listOf("local_cafe", "fastfood", "pets", "school", "fitness_center")))
    }
}
