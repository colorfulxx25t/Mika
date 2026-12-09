package com.wangzan101.mika.chat.ui

import com.wangzan101.mika.chat.ConversationSummary
import com.wangzan101.mika.chat.Project
import com.wangzan101.mika.i18n.ChineseTexts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.ZoneOffset

class DrawerTreeTest {
    @get:Rule val texts = ChineseTexts()
    @Test
    fun projectConversationRunningStaysInProjectWithoutDuplicatingRunningSection() {
        val proj = Project("p-daily", "日常使用", createdAt = 1L)
        val parent = ConversationSummary("parent-1", "日常主对话", updatedAt = 100L, projectId = proj.id)
        val child = ConversationSummary("child-1", "后台查天气", updatedAt = 110L, projectId = proj.id, deskParentId = "parent-1")
        val sections = drawerSections(
            all = listOf(parent, child),
            current = CurrentConversation("parent-1", running = false, title = "日常主对话", subtitle = ""),
            others = listOf("child-1"),
            otherTitle = { "后台查天气" },
            now = 200L,
            zone = ZoneOffset.UTC,
            projects = listOf(proj),
            wechatThreadId = "parent-1",
            wechatBadge = "微信",
        )
        // 顶部「进行中」不重复显示归属项目的父/子对话
        assertTrue(sections.running.isEmpty())
        assertTrue(sections.hasProjectRunning)
        assertEquals(1, sections.projects.size)
        val rows = sections.projects.single().rows
        assertEquals(1, rows.size)
        val pRow = rows.single()
        assertEquals("parent-1", pRow.id)
        assertTrue(pRow.running)
        assertEquals("微信", pRow.badge)
        assertEquals(1, pRow.children.size)
        assertEquals("child-1", pRow.children.single().id)
        assertTrue(pRow.children.single().isChild)
        assertTrue(pRow.children.single().running)
    }

    @Test
    fun standaloneRunningConversationAppearsOnceInRunningWithChildrenNested() {
        val parent = ConversationSummary("solo-1", "独立对话", updatedAt = 100L)
        val child = ConversationSummary("solo-child", "子任务", updatedAt = 120L, deskParentId = "solo-1")
        val sections = drawerSections(
            all = listOf(parent, child),
            current = CurrentConversation(null, running = false, title = "", subtitle = ""),
            others = listOf("solo-child"),
            otherTitle = { "子任务" },
            now = 200L,
            zone = ZoneOffset.UTC,
        )
        assertEquals(1, sections.running.size)
        assertTrue(sections.recent.isEmpty())
        assertFalse(sections.hasProjectRunning)
        assertEquals("solo-1", sections.running.single().id)
        assertEquals(listOf("solo-child"), sections.running.single().children.map { it.id })
    }

    /** 刚启动、尚未落盘的项目对话不隐身:出现在所属项目分组顶部并亮运行态。 */
    @Test
    fun freshlyStartedProjectConversationAppearsInItsProjectGroup() {
        val proj = Project("p-daily", "日常使用", createdAt = 1L)
        val sections = drawerSections(
            all = emptyList(),
            current = CurrentConversation("new-1", running = true, title = "新任务", subtitle = "正在做", projectId = proj.id),
            others = emptyList(),
            otherTitle = { null },
            now = 200L,
            zone = ZoneOffset.UTC,
            projects = listOf(proj),
        )
        // 不再抽到顶部「进行中」,而是原地落在项目分组里
        assertTrue(sections.running.isEmpty())
        assertTrue(sections.recent.isEmpty())
        assertTrue(sections.pinned.isEmpty())
        val rows = sections.projects.single().rows
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals("new-1", row.id)
        assertTrue(row.running)
        assertEquals(proj.id, row.projectId)
        assertEquals("日常使用", row.projectName)
    }

    /** 多选勾选:父对话展开时其子对话 ID 可勾;折叠时只勾父对话本身。 */
    @Test
    fun drawerSelectableIdsIncludesExpandedChildrenOnly() {
        val parent = ConversationSummary("p1", "父对话", updatedAt = 100L)
        val child = ConversationSummary("c1", "子对话", updatedAt = 110L, deskParentId = "p1")
        val sections = drawerSections(
            all = listOf(parent, child),
            current = CurrentConversation("p1", running = false, title = "父对话", subtitle = ""),
            others = emptyList(),
            otherTitle = { null },
            now = 200L,
            zone = ZoneOffset.UTC,
        )
        assertEquals(setOf("p1"), drawerSelectableIds(sections, emptyList(), archivedView = false))
        val expanded = drawerSelectableIds(sections, emptyList(), archivedView = false, expandedParents = setOf("p1"))
        assertEquals(setOf("p1", "c1"), expanded)
        // 展开集合里没这个父对话时,子对话依旧不计入
        assertEquals(setOf("p1"), drawerSelectableIds(sections, emptyList(), archivedView = false, expandedParents = setOf("other")))
    }
}
