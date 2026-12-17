package com.osorio.freemanga

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class DiscoveryDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun actualPinchPanAndDoubleTap() {
        lateinit var state: ReaderZoom
        compose.setContent {
            val zoom = remember { ReaderZoom() }
            SideEffect { state = zoom }
            Box(Modifier.size(280.dp).testTag("page").readerZoom(zoom,true))
        }
        val page = compose.onNodeWithTag("page")
        page.performTouchInput {
            down(0,center - Offset(30f,0f))
            down(1,center + Offset(30f,0f))
            updatePointerTo(0,center - Offset(75f,0f))
            updatePointerTo(1,center + Offset(75f,0f))
            move()
            up(1)
            up(0)
        }
        compose.runOnIdle { assertTrue(state.scale > 2f) }
        page.performTouchInput { swipe(center,center + Offset(35f,10f),250) }
        compose.runOnIdle { assertTrue(state.offset.x > 0f) }
        page.performTouchInput { doubleClick(center) }
        compose.runOnIdle { assertEquals(1f,state.scale,0f); assertEquals(Offset.Zero,state.offset) }
    }

    @Test fun suggestionsOnlyComposeOnceTheirTabOpens() {
        val work = Work("Example","https://mangadex.org/title/test","MangaDex")
        compose.setContent {
            LocalComicReader(emptyList(),work=work,title=work.title,error="Offline",readerLanguage="es",
                similarContent={ androidx.compose.material3.Text("Winter Menu") },onClose={})
        }
        compose.onNodeWithText("Winter Menu").assertDoesNotExist()
        compose.onNodeWithText("Elegir fuente o capítulo").performClick()
        compose.onNodeWithText("Obras semejantes").performClick()
        compose.onNodeWithText("Winter Menu").assertIsDisplayed()
        compose.onNodeWithText("Capítulos").performClick()
        compose.onNodeWithText("Winter Menu").assertDoesNotExist()
    }

    @Test fun javascriptCanPopulateReaderImagesWithoutNetwork() {
        val html = """<main id="readerarea"></main><script>
            var img = document.createElement('img');
            img.setAttribute('data-src','https://images.example.org/page.png');
            document.getElementById('readerarea').appendChild(img);
            </script>"""
        val rendered = runBlocking { InlineComicDom(ApplicationProvider.getApplicationContext<Context>()).render(html) }
        assertNotNull(rendered)
        assertEquals(listOf("https://images.example.org/page.png"),WebComics.pageImages(Jsoup.parse(rendered!!)))
    }
}
