package au.howesthat.whirl

import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals

/**
 * The activity resizes for the keyboard rather than panning. Panning (Android's choice when none is set) pushed the
 * thread readers' find bar off the top of the screen once Next scrolled the list; screens that take typing pad for the
 * keyboard themselves (KeyboardAwareInsets, or imePadding in the writer and setup).
 */
class KeyboardModeTest {
    @Test
    fun `the main activity resizes for the keyboard`() {
        val activities = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml")).getElementsByTagName("activity")
        val main = (0 until activities.length).map { activities.item(it) as Element }
            .single { it.getAttributeNS(ANDROID, "name") == ".MainActivity" }
        assertEquals("adjustResize", main.getAttributeNS(ANDROID, "windowSoftInputMode"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
