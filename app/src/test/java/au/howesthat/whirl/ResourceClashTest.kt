package au.howesthat.whirl

import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertTrue

/**
 * Android merges every module's resources into the app, and when two modules define a resource with the same name one
 * silently wins in both. feature/thread and feature/threadlist both had `find_none_on_page`, and the thread reader's
 * Find bar showed the forum list's “Nothing on this page matches “%1$s”.”, placeholder and all. The same name with the
 * same text is harmless; with different text it is a bug.
 */
class ResourceClashTest {

    @Test
    fun `no two modules define the same resource name with different values`() {
        // Tests run in the app module's directory.
        val root = File("..").canonicalFile
        val values = root.walkTopDown()
            .onEnter { it.name != "build" && !it.name.startsWith(".") && it.name != "reference" }
            .filter { it.isFile && it.extension == "xml" && it.parentFile?.name == "values" && it.path.contains("/src/main/res/") }
            .toList()
        assertTrue(values.size > 5, "found the modules' values files")
        val seen = mutableMapOf<String, MutableMap<String, MutableList<String>>>()
        for (file in values) {
            val module = file.relativeTo(root).path.substringBefore("/src/main")
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            val nodes = doc.childNodes
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                val key = "${e.tagName}/${e.getAttribute("name")}"
                seen.getOrPut(key) { mutableMapOf() }.getOrPut(e.textContent.trim().replace(Regex("\\s+"), " ")) { mutableListOf() } += module
            }
        }
        val clashes = seen.filterValues { it.size > 1 }
        assertTrue(clashes.isEmpty(), "same name, different values: $clashes")
    }
}
