package dev.trellis.app.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.test.Test

/** 诊断：离屏渲染里 Modifier.shadow 到底画不画。 */
class ShadowProbeTest {

    @Composable
    private fun Probe() {
        Column(Modifier.fillMaxSize().background(Color(0xFFF2F3F0)).padding(40.dp)) {
            Box(
                Modifier
                    .size(240.dp, 120.dp)
                    .shadow(20.dp, RoundedCornerShape(16.dp), clip = false, ambientColor = Color.Black.copy(alpha = 0.6f), spotColor = Color.Black.copy(alpha = 0.6f))
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White),
            )
            Spacer(Modifier.height(30.dp))
            Box(
                Modifier
                    .size(240.dp, 120.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White),
            )
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun shadowRendersInOffscreenScene() {
        val scene = ImageComposeScene(width = 800, height = 500, density = Density(2f)) { Probe() }
        try {
            val bytes = scene.render().encodeToData()?.bytes
            val out = File("build/ui-shot-shadow-probe.png")
            out.parentFile?.mkdirs()
            out.writeBytes(bytes!!)
            println("probe: " + out.absolutePath)
        } finally {
            scene.close()
        }
    }
}
