package biz.boskovic.opus.music

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.w3c.dom.Element

class CarServiceTest {
    @Test
    fun `Android Auto can bind both browser and templates to the same component`() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val services = document.getElementsByTagName("service")
        fun serviceFor(action: String): String = (0 until services.length)
            .map { services.item(it) as Element }
            .single { service ->
                val actions = service.getElementsByTagName("action")
                (0 until actions.length).any {
                    (actions.item(it) as Element).getAttribute("android:name") == action
                }
            }.getAttribute("android:name")

        val browser = serviceFor("android.media.browse.MediaBrowserService")
        assertEquals(".MusicService", browser)
        assertEquals(browser, serviceFor("androidx.media3.session.MediaLibraryService"))
        assertEquals(browser, serviceFor("androidx.car.app.CarAppService"))
    }
}
