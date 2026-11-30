package au.howesthat.whirl.core.model

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** A post as text to copy (a post's Copy text and Select text). */
class PlainTextTest {

    @Test
    fun `blocks a blank line apart, with quotes, lists, tables and spoilers readable`() {
        val body = PostBody(
            listOf(
                Block.QuoteAttribution("BRK writes...", 5),
                Block.Paragraph(listOf(Inline.Text("quoted ", Style(quote = QuoteKind.REPLIED_USER)), Inline.LineBreak, Inline.Text("inline", Style(quote = QuoteKind.REPLIED_USER, bold = true)))),
                Block.Quote(QuoteKind.REPLIED_USER, listOf(Block.Paragraph(listOf(Inline.Text("their words"))), Block.Paragraph(listOf(Inline.Text("more"))))),
                Block.Paragraph(listOf(Inline.Text("See "), Inline.Link("https://e.com", "this", Style(bold = true)), Inline.LineBreak, Inline.Text("and "), Inline.Spoiler(listOf(Inline.Text("a secret"))))),
                Block.ListBlock(
                    ordered = true,
                    items = listOf(
                        ListItem(listOf(Inline.Text("one")), listOf(Block.ListBlock(ordered = false, items = listOf(ListItem(listOf(Inline.Text("one a"))))))),
                        ListItem(listOf(Inline.Text("two"))),
                    ),
                ),
                Block.Rule,
                Block.Table(listOf(listOf(TableCell(listOf(Inline.Text("a")), header = true), TableCell(listOf(Inline.Text("b")), header = true)), listOf(TableCell(listOf(Inline.Text("1"))), TableCell(listOf(Inline.Text("2")))))),
                Block.Code("$ x  y"),
            ),
        )
        assertEquals(
            listOf(
                "BRK writes...",
                "> quoted\n> inline",
                "> their words\n>\n> more",
                "See this\nand a secret",
                "1. one\n  • one a\n2. two",
                "a\tb\n1\t2",
                "$ x  y",
            ).joinToString("\n\n"),
            body.plainText(),
        )
    }

    @Test
    fun `for a notification, only the poster's own words, on a line a block`() {
        val q = Style(quote = QuoteKind.REPLIED_USER)
        val body = PostBody(
            listOf(
                Block.QuoteAttribution("BRK writes...", 5),
                Block.Paragraph(listOf(Inline.Text("their words", q))),
                Block.Quote(QuoteKind.REPLIED_USER, listOf(Block.Paragraph(listOf(Inline.Text("a block quote"))))),
                Block.Paragraph(listOf(Inline.Text("Agreed,  and"), Inline.LineBreak, Inline.Text("the answer is "), Inline.Spoiler(listOf(Inline.Text("42"))))),
                Block.Quote(null, listOf(Block.Paragraph(listOf(Inline.Text("an indent is mine"))))),
                Block.ListBlock(ordered = false, items = listOf(ListItem(listOf(Inline.Text("a point"))))),
                Block.Rule,
            ),
        )
        assertEquals("Agreed, and the answer is (spoiler)\nan indent is mine\na point", body.notificationText())
        assertEquals("", PostBody(body.blocks.take(3)).notificationText(), "only a quote")
        assertEquals("Agreed, a…", PostBody(body.blocks.drop(3).take(1)).notificationText(max = 10))
    }
}
