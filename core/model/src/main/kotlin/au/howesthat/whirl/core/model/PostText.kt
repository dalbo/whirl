package au.howesthat.whirl.core.model

/**
 * Find on page: the text of a post that can be searched, which is exactly the text the post view can highlight:
 * paragraphs, quote attributions, list items, table cells and code. Spoilers are left out, revealed or not, since a
 * highlight would show where a hidden word is; so are image placeholders.
 */
fun PostBody.searchText(): String = buildString {
    fun inlines(list: List<Inline>) {
        for (inline in list) {
            when (inline) {
                is Inline.Text -> append(inline.text)
                is Inline.Link -> append(inline.text)
                Inline.LineBreak -> append('\n')
                is Inline.Spoiler -> append(' ')
            }
        }
        append('\n')
    }
    fun list(block: Block.ListBlock) {
        block.items.forEach { item ->
            inlines(item.inlines)
            item.sublists.forEach(::list)
        }
    }
    fun blocks(list: List<Block>) {
        for (block in list) {
            when (block) {
                is Block.QuoteAttribution -> append(block.text).append('\n')
                is Block.Paragraph -> inlines(block.inlines)
                is Block.ListBlock -> list(block)
                is Block.Code -> append(block.text).append('\n')
                is Block.Quote -> blocks(block.blocks)
                is Block.Table -> block.rows.flatten().forEach { inlines(it.inlines) }
                is Block.Image, Block.Rule -> Unit
            }
        }
    }
    blocks(blocks)
}

/**
 * A post as plain text to copy or select: blocks a blank line apart, quotes (and paragraphs all in quote style) behind `> `, list items behind `•` or their
 * number (indented a level at a time), a table's cells a tab apart, code as it is, spoilers shown. Images and rules
 * are left out.
 */
fun PostBody.plainText(): String {
    fun inlines(list: List<Inline>): String = buildString {
        for (inline in list) {
            when (inline) {
                is Inline.Text -> append(inline.text)
                is Inline.Link -> append(inline.text)
                Inline.LineBreak -> append('\n')
                is Inline.Spoiler -> append(inlines(inline.inlines))
            }
        }
    }.lines().joinToString("\n") { it.trimEnd() }.trimEnd()
    fun list(block: Block.ListBlock, depth: Int): List<String> = block.items.flatMapIndexed { i, item ->
        val marker = if (block.ordered) "${i + 1}." else "•"
        val line = "  ".repeat(depth) + marker + " " + inlines(item.inlines).replace("\n", " ")
        listOf(line) + item.sublists.flatMap { list(it, depth + 1) }
    }
    fun quote(text: String) = text.lines().joinToString("\n") { if (it.isEmpty()) ">" else "> $it" }
    fun quoted(list: List<Inline>): Boolean {
        val words = list.filter { (it is Inline.Text && it.text.isNotBlank()) || it is Inline.Link }
        return words.isNotEmpty() && words.all { if (it is Inline.Text) it.style.quote != null else (it as Inline.Link).style.quote != null }
    }
    fun blocks(list: List<Block>): List<String> = list.mapNotNull { block ->
        when (block) {
            is Block.QuoteAttribution -> block.text
            // A quote as the site writes most of them: quote-styled text in a paragraph (`["…"]`), after its attribution.
            is Block.Paragraph -> inlines(block.inlines).let { if (quoted(block.inlines)) quote(it) else it }
            is Block.ListBlock -> list(block, 0).joinToString("\n")
            is Block.Code -> block.text
            is Block.Quote -> quote(blocks(block.blocks).joinToString("\n\n"))
            is Block.Table -> block.rows.joinToString("\n") { row -> row.joinToString("\t") { inlines(it.inlines).replace("\n", " ") } }
            is Block.Image, Block.Rule -> null
        }?.takeIf { it.isNotBlank() }
    }
    return blocks(blocks).joinToString("\n\n")
}

/**
 * A post as a short text for a notification (`docs/plans/notification-posts.md`): the poster's own words, with quotes,
 * their attributions and quote-styled text left out, a spoiler as [spoiler] (never its text), images and rules left
 * out, each block on its own line with its spaces run together, and cut to [max] characters. Empty when the post is
 * only a quote.
 */
fun PostBody.notificationText(spoiler: String = "(spoiler)", max: Int = 300): String {
    fun inlines(list: List<Inline>): String = buildString {
        for (inline in list) {
            when (inline) {
                is Inline.Text -> if (inline.style.quote == null) append(inline.text)
                is Inline.Link -> if (inline.style.quote == null) append(inline.text)
                Inline.LineBreak -> append(' ')
                is Inline.Spoiler -> append(' ').append(spoiler).append(' ')
            }
        }
    }
    fun list(block: Block.ListBlock): List<String> = block.items.flatMap { item ->
        listOf(inlines(item.inlines)) + item.sublists.flatMap(::list)
    }
    fun blocks(list: List<Block>): List<String> = list.flatMap { block ->
        when (block) {
            is Block.Paragraph -> listOf(inlines(block.inlines))
            is Block.ListBlock -> list(block)
            is Block.Code -> listOf(block.text)
            // An indent is the poster's own; a reply or external quote is someone else's.
            is Block.Quote -> if (block.kind == null) blocks(block.blocks) else emptyList()
            is Block.Table -> block.rows.map { row -> row.joinToString(" ") { inlines(it.inlines) } }
            is Block.QuoteAttribution, is Block.Image, Block.Rule -> emptyList()
        }
    }
    val text = blocks(blocks).map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    return if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"
}
