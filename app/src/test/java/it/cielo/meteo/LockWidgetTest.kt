package it.cielo.meteo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** One UI non dice perché scarta un riquadro: qui si controlla che le due dichiarazioni restino complete e d'accordo. */
class LockWidgetTest {
    private fun root(name: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/xml/$name.xml")).documentElement

    @Test
    fun declarationsAgree() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        for ((kind, size) in mapOf("small" to "tiny", "wide" to "small|medium")) {
            val std = root("lock_${kind}_widget"); val one = root("lock_${kind}_oneui")
            assertEquals("0x2000", std.getAttribute("android:widgetCategory"))
            assertEquals("monotone", std.getAttribute("app:widgetStyle"))
            for (e in listOf(std, one)) { assertEquals(size, e.getAttribute("app:widgetSize")); assertEquals("lock_and_aod|cover", e.getAttribute("app:targetHost")) }
            assertEquals("samsung-appwidget-info", one.tagName)
            for (x in listOf("widget", "oneui")) assertTrue(x, "@xml/lock_${kind}_$x\"" in manifest)
            assertTrue(File("src/main/res/layout/widget_lock_$kind.xml").exists())
        }
    }
}
