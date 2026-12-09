package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.assembly.toolDispatcher
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.StopReason
import com.wangzan101.mika.core.testing.assertAnswered
import com.wangzan101.mika.core.tool.FakeScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 单模型端到端:只有一个主模型,没有 IntentGate、ModelRouter、VisionService。
 * 工具轮和收尾轮都由同一个模型、同一份工具清单完成,中途不会再冒出第二次额外的模型调用。
 */
class SingleModelAgentLoopTest {
    private var seq = 0
    private fun call(name: String, args: String = "{}") = Part.ToolCall("call${++seq}", name, args)
    private fun tools(vararg calls: Part.ToolCall) = ModelReply(calls.toList(), StopReason.ToolUse, null)
    private fun finish(answer: String) = com.wangzan101.mika.core.testing.answerReply(answer)

    @Test fun oneMainModelCarriesTheWholeTask() = runTest {
        val model = FakeModel(tools(call("phone_list_apps")), finish("好了"))
        val loop = AgentLoop(model, toolDispatcher(FakeScreen()), "BASE")
        val end = loop.run("看看装了什么")
        assertAnswered("好了", end)
        // 只问了这个模型两次(工具轮 + 收尾轮):脚本用尽,若有路由/意图/视觉的额外调用会直接越界
        assertEquals(2, model.requests.size)
        // 两轮拿到的是同一份工具清单:没有按意图分流出去的别的模型或工具子集
        assertEquals(model.offeredTools[0], model.offeredTools[1])
        // 第二轮的请求带着第一轮的工具结果
        assertTrue(model.requests[1].any { m -> m.parts.any { it is Part.ToolResult } })
        assertTrue(loop.handsOn)
    }

    @Test fun plainAnswerTaskNeedsExactlyOneModelCall() = runTest {
        val model = FakeModel(finish("你好"))
        val end = AgentLoop(model, toolDispatcher(FakeScreen()), "BASE").run("你好")
        assertAnswered("你好", end)
        assertEquals(1, model.requests.size)
    }
}