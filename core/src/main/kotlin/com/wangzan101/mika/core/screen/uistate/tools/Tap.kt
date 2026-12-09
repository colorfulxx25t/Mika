package com.wangzan101.mika.core.screen.uistate.tools

import com.wangzan101.mika.core.screen.uistate.ScreenFamily
import com.wangzan101.mika.core.safety.gate.GateTarget
import com.wangzan101.mika.core.prompt.Feedback
import com.wangzan101.mika.core.screen.uistate.ScreenSnapshot
import com.wangzan101.mika.core.tool.ArgError
import com.wangzan101.mika.core.tool.Args
import com.wangzan101.mika.core.tool.COORD
import com.wangzan101.mika.core.tool.REF
import com.wangzan101.mika.core.tool.Risk
import com.wangzan101.mika.core.tool.SNAP
import com.wangzan101.mika.core.tool.ToolContext
import com.wangzan101.mika.core.tool.ToolDef
import com.wangzan101.mika.core.tool.ToolExecution
import com.wangzan101.mika.core.tool.Verb
import com.wangzan101.mika.core.tool.argStr
import com.wangzan101.mika.core.tool.refExpired
import com.wangzan101.mika.core.tool.int
import com.wangzan101.mika.core.tool.str
import com.wangzan101.mika.core.screen.uistate.toPx
import com.wangzan101.mika.core.screen.uistate.DESCRIBED_ELEMENT
import com.wangzan101.mika.core.screen.uistate.DESCRIBED_ROLE
import kotlinx.serialization.json.JsonObject
import com.wangzan101.mika.core.screen.uistate.action
import com.wangzan101.mika.core.screen.uistate.lastOrSnapshot
import com.wangzan101.mika.core.screen.uistate.lastSnapshot
import com.wangzan101.mika.core.screen.uistate.screen
import com.wangzan101.mika.core.screen.uistate.session
import com.wangzan101.mika.core.screen.uistate.withPortRef

internal class Tap(f: ScreenFamily) : ScreenTool(f, "tap") {
    override val verb = Verb.Tap
    override val batchable = true
    override val routable = f.routable
    override val label = "点击"
    override val risk = Risk.External
    override val gateTarget = GateTarget.Tap
    override val showsScreenAfter = true
    override val reportsEffect = true
    override val logged = true
    override val def by lazy { ToolDef(name,
        describe("hold" to HOLD_DOC),
        mapOf(
            "ref" to str(REF), "snapshotId" to str(SNAP),
            "x" to int(COORD, 0, 999), "y" to int(COORD, 0, 999),
            "target" to str("Short label of what is being tapped (coordinate taps)."),
            DESCRIBED_ELEMENT to str(DESCRIBE_TAP), DESCRIBED_ROLE to str(DESCRIBE_ROLE),
            "clicks" to int("1 taps once (default), 2 double-taps.", 1, 2),
            "holdMs" to int(HOLD_ARG, HOLD_MIN_MS, HOLD_MAX_MS),
        )) }

    override suspend fun execute(a: Args, ctx: ToolContext): ToolExecution {
        val ref = a.ref()
        val x = a.coord("x"); val y = a.coord("y")
        val clicks = a.int("clicks", 1, 2) ?: 1
        val holdMs = a.int("holdMs", HOLD_MIN_MS, HOLD_MAX_MS)?.toLong()
        if (holdMs != null && clicks == 2) throw ArgError("holdMs", "use either clicks=2 or holdMs, not both")
        val target = a.str("target", max = 80)
        // 执行入口已把描述换成编号;走到这里还带着描述说明没经执行入口,不猜
        if (a.str(DESCRIBED_ELEMENT) != null) throw ArgError(DESCRIBED_ELEMENT, "could not be resolved to an element here; use ref+snapshotId")
        if (ref != null) {
            if (x != null || y != null) throw ArgError("x", "give either ref+snapshotId or x+y, not both")
        } else {
            if (x == null) throw ArgError("x", "required with y when no ref is given")
            if (y == null) throw ArgError("y", "required with x when no ref is given")
        }
        val twice = clicks == 2
        if (ref != null) {
            return ctx.withPortRef(ref) { r ->
                ctx.action(when {
                    holdMs != null -> ctx.screen.longPressRef(r!!.first, r.second, holdMs)
                    twice -> ctx.screen.doubleTapRef(r!!.first, r.second)
                    else -> ctx.screen.tapRef(r!!.first, r.second)
                })
            }
        }
        val s = ctx.lastOrSnapshot()
        return ctx.action(tapAt(ctx, toPx(x!!, s.width), toPx(y!!, s.height), twice, holdMs))
    }

    private suspend fun tapAt(ctx: ToolContext, x: Int, y: Int, twice: Boolean, holdMs: Long?) = when {
        holdMs != null -> ctx.screen.longPressXY(x, y, holdMs)
        twice -> ctx.screen.doubleTapXY(x, y)
        else -> ctx.screen.tapXY(x, y)
    }

    override fun logTarget(o: JsonObject, r: ToolExecution, ctx: ToolContext): String =
        refTarget(o, r, ctx.lastSnapshot) ?: o.argStr("target") ?: "${o["x"]},${o["y"]}"
}

/** 按编号操作时动作清单里写的对象:写元素的名字,没有写编号。 */
internal fun refTarget(o: JsonObject, r: ToolExecution, last: ScreenSnapshot?): String? = o.argStr("ref")?.let { ref ->
    last?.elements?.firstOrNull { it.ref == ref }?.name?.takeIf(String::isNotBlank) ?: ref
}

internal const val DESCRIBE_TAP = "Instead of ref+snapshotId: the element's visible text or accessible name, as shown on the screen. It must match exactly one element on the screen right now."
internal const val DESCRIBE_ROLE = "Optional with element: the element's role as shown in the element list (e.g. button, link, textbox), to tell same-named elements apart."

/** 长按时长下限:安卓默认的长按识别阈值是 400 毫秒(部分机型 500),更短的按住会退化成普通点击。 */
internal const val HOLD_MIN_MS = 500
internal const val HOLD_MAX_MS = 5000

/**
 * 说明里补的一句长按;各块屏都有 holdMs,参数表完全一致。
 * 手机上有原生长按动作的控件直接发该动作、不看时长,其余与网页才真的按 holdMs 按住,这里如实说明。
 */
internal const val HOLD_DOC = " holdMs=500-5000 long-presses the target instead of tapping, for menus that open only on a long press (not with clicks=2): on the phone a control that declares its own long-press action gets that action, otherwise it is held in place for holdMs; on a web page it is held for holdMs."

internal const val HOLD_ARG = "Long-press instead of tapping: how long to hold, e.g. 600-1000 for a long-press menu. Use at least 500; a shorter hold would register as an ordinary tap. Not with clicks=2."
