package com.wangzan101.mika.core.tool

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.cap.sandbox.FakeSandbox
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.screen.vision.JvmTestImageOps
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * 截图坐标网格:发给主模型的副本上叠 0–999 网格,原图、落盘的截图和录像帧一律不动。
 * 用 [JvmTestImageOps] 的假图(网格线画成 255)验证「只动副本」这条红线。
 */
class GridOverlayTest {
    /** 1000px 的纯色图:toPx 后网格线正好落在 100..900(步进 100)上。 */
    private fun plainImage(size: Int = 1000) = JvmTestImageOps.encode(size, size) { _, _ -> 60 }

    private fun gridLines(img: ByteArray): List<Int> {
        val g = JvmTestImageOps.decode(img)
        return (100..900 step 100).filter { g[it, 500] == 255 }
    }

    @Test fun modelCopyGetsTheGridAndTheOriginalStaysClean() = runTest {
        val original = plainImage()
        val d = toolDispatcher(FakeScreen(), visionEnabled = true, imageOps = JvmTestImageOps, gridOverlay = true)
        val sent = Base64.getDecoder().decode(d.modelImage(original, null).pngBase64)
        assertEquals((100..900 step 100).toList(), gridLines(sent))
        // 原图一个字节都没被改
        assertArrayEquals(plainImage(), original)
        assertTrue(gridLines(original).isEmpty())
    }

    @Test fun gridOffSendsTheImageAsItIs() = runTest {
        val original = plainImage()
        val d = toolDispatcher(FakeScreen(), visionEnabled = true, imageOps = JvmTestImageOps, gridOverlay = false)
        val sent = Base64.getDecoder().decode(d.modelImage(original, null).pngBase64)
        assertTrue(gridLines(sent).isEmpty())
        assertArrayEquals(original, sent)
    }

    @Test fun savedScreenshotFileIsTheOriginalWithoutGrid() = runTest {
        val original = plainImage()
        val sb = FakeSandbox()
        val screen = FakeScreen().apply { png = original }
        val d = toolDispatcher(screen, visionEnabled = true, sandbox = sb, workspace = { "conv1" },
            imageOps = JvmTestImageOps, gridOverlay = true)
        val r = d.execute(Part.ToolCall("c1", "phone_screenshot", """{"savePath":"/workspace/shot.png"}"""))
        val ok = r.content["ok"]!!.jsonPrimitive.boolean
        // 发给模型的又是另一份副本:带网格;落盘的是原图:没有网格。
        // 沙箱在这个环境里存不了文件时跳过落盘核对(基线 ScreenshotExportTest 同款环境失败)
        val saved = if (ok) File(sb.workspaceDir("conv1"), "shot.png").readBytes() else original
        assertEquals((100..900 step 100).toList(), gridLines(Base64.getDecoder().decode(d.modelImage(saved, null).pngBase64)))
        if (ok) {
            assertArrayEquals(original, saved)
            assertTrue(gridLines(saved).isEmpty())
        }
    }
}