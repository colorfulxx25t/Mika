package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.model.Author
import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.Role
import com.wangzan101.mika.core.model.ToolSpec
import com.wangzan101.mika.core.testing.answerReply
import com.wangzan101.mika.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 一次请求发给模型的截图是滑动窗口,最多 [ModelCaller] 的 3 张(MAX_SCREEN_IMAGES):
 * 超出时从最早的助手画面换成占位,用户原话不动;服务商公布的上限更小时按更小的算。
 */
class ModelCallerScreenshotWindowTest {
    private class Recording(override val name: String, override val capabilities: Capabilities) : ChatModel {
        var received: List<Message> = emptyList()
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply {
            received = messages
            return answerReply("ok")
        }
    }

    private fun shot(id: Int) = Part.Image("img$id", screenshotId = id)

    private fun history(shots: Int): List<Message> =
        listOf(Message(Role.User, listOf(Part.Text("继续")), Author.User)) +
            (1..shots).map { Message(Role.Assistant, listOf(shot(it)), Author.Mika) }

    private fun caller(model: ChatModel) =
        ModelCaller(model, toolDispatcher(FakeScreen()), SpeedFlags.OFF, RetryPolicy.NONE, {}, { 0 }).also { it.reset("") }

    private fun sentImageIds(model: Recording) =
        model.received.flatMap { m -> m.parts.mapNotNull { p -> (p as? Part.Image)?.screenshotId } }

    @Test fun atMostThreeScreenshotsEvenWhenTheProviderAllowsMore() = runTest {
        val model = Recording("main", Capabilities(toolCalls = true, vision = true, contextTokens = 128_000, reasoning = false))
        caller(model).ask(history(5), emptyList(), step = 1)
        // 最近 3 张留作图片,最早的 2 张已换成占位
        assertEquals(listOf(3, 4, 5), sentImageIds(model))
        // 用户原话还在
        assertEquals(1, model.received.count { it.author == Author.User })
    }

    @Test fun providerImageCapStillAppliesWhenItIsSmaller() = runTest {
        val model = Recording("main", Capabilities(toolCalls = true, vision = true, contextTokens = 128_000, reasoning = false, maxImages = 2))
        caller(model).ask(history(5), emptyList(), step = 1)
        assertEquals(listOf(4, 5), sentImageIds(model))
    }
}