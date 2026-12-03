package pt.walintel.ui.components

import org.junit.Test
import kotlin.test.assertEquals

/** Which article a person's name takes in the settle-up texts. Invented names only. */
class PersonTextTest {
    @Test
    fun familyWordsTakeTheirArticle() {
        assertEquals(Article.FEMININE, articleOf("Mãe"))
        assertEquals(Article.FEMININE, articleOf("avó Rosa"))
        assertEquals(Article.MASCULINE, articleOf("Pai"))
        assertEquals(Article.MASCULINE, articleOf("TIO ZÉ"))
    }

    @Test
    fun otherNamesTakeNone() {
        assertEquals(Article.NONE, articleOf("INÊS EXEMPLO"))
        assertEquals(Article.NONE, articleOf("Maria"))
        assertEquals(Article.NONE, articleOf("  "))
    }
}
