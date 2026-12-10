package com.wangzan101.mika.core.screen.vision

import kotlin.math.roundToInt

/**
 * 网格刻度数字的摆位(纯计算):上边沿标 X 轴 `100`–`900`,左边沿标 Y 轴 `100`–`900`。
 * 真图实现([com.wangzan101.mika.media.BitmapImageOps] 的 drawGrid)和测试假图按同一套摆位画,
 * 单测不用渲染文字就能核对刻度位置。左上角两组数字(上边 100、左边 100)各让一步,不叠在一起。
 */
object GridTicks {
    /** 刻度上的数字,按顺序。 */
    val VALUES: List<Int> = (100..900 step 100).toList()

    /** 网格坐标(0–999)映射到像素,和网格线同一套换算。 */
    fun toPx(n: Int, size: Int): Int = (n * (size - 1) / 999.0).roundToInt().coerceIn(0, size - 1)

    /** 字号:随图幅短边自适应,最小 10、最大 30 像素,大小图上都能一眼看清。 */
    fun fontSize(w: Int, h: Int): Int = (minOf(w, h) / 36).coerceIn(10, 30)

    /** 一个刻度数字:[x]、[y] 是画文字时的落点(上边沿为文字中心 x 与基线 y,左边沿为文字左 x 与基线 y)。 */
    data class Tick(val value: Int, val x: Int, val y: Int)

    /**
     * 上边沿 X 轴刻度:基线在顶下一条字高处;第一个数字右移一个字号、且中心不出左缘,避开左边沿的数字。
     */
    fun xLabels(w: Int, h: Int): List<Tick> {
        val fs = fontSize(w, h)
        return VALUES.map { n ->
            val cx = (toPx(n, w) + if (n == VALUES.first()) fs else 0).coerceIn(fs, maxOf(fs, w - fs))
            Tick(n, cx, fs + 2)
        }
    }

    /**
     * 左边沿 Y 轴刻度:基线略低于所在网格线(文字大致压在线上);第一个数字下移整条 X 轴字带,避开左上角。
     */
    fun yLabels(w: Int, h: Int): List<Tick> {
        val fs = fontSize(w, h)
        return VALUES.map { n ->
            val baseline = toPx(n, h) + fs / 3
            Tick(n, 2, if (n == VALUES.first()) maxOf(baseline, 2 * fs + 2) else baseline)
        }
    }
}