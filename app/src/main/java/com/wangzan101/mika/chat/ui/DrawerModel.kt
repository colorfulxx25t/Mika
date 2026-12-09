package com.wangzan101.mika.chat.ui


import com.wangzan101.mika.R
import com.wangzan101.mika.i18n.tr
import com.wangzan101.mika.chat.Project
import com.wangzan101.mika.i18n.trPlural

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.wangzan101.mika.chat.ConversationHit
import com.wangzan101.mika.chat.ConversationSummary
import com.wangzan101.mika.settings.Prerequisites
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.TemporalAdjusters
import com.wangzan101.mika.i18n.uiLocale

/** 侧栏里的一条对话。[id] 为 null 是还没存进对话列表的当前对话。 */
data class DrawerConversation(
    val id: String?,
    val title: String,
    val subtitle: String,
    val running: Boolean,
    val current: Boolean,
    val enabled: Boolean,
    /** 最后改动的时间(写在标题右边);还没存进对话列表的为空。 */
    val time: String = "",
    /** 置顶了:标题前一个小图钉,长按菜单里是「取消置顶」。 */
    val pinned: Boolean = false,
    /** 在浏览器页上对着一页开始的对话:那个网站(主机名),标题后面一个「网页」小标签;不是为 null。 */
    val site: String? = null,
    /** 从另一个对话分支出来的:标题前一个小分支图标。 */
    val branch: Boolean = false,
    /** 归档了:标题前一个小盒子图标,长按菜单里是「取消归档」。 */
    val archived: Boolean = false,
    /** 已经存进对话列表(有对话文件);还没说过话的草稿为 false,不能归档。 */
    val saved: Boolean = true,
    /** 归档的时间;归档视图里按它分组、算「归档于几天前」。 */
    val archivedAt: Long? = null,
    /** 搜索结果命中了正文:打开对话后跳到这条消息;只有标题命中时为 null。 */
    val target: ChatTarget? = null,
    /** 所属项目分组 id;未归属项目时为 null。 */
    val projectId: String? = null,
    /** 所属项目分组名称(用于在已归档、搜索和进行中列表里直接标明归属)。 */
    val projectName: String? = null,
    /** 挂在这条父对话下的子对话(后台派活子任务与归属定时任务记录),侧栏支持折叠/展开。 */
    val children: List<DrawerConversation> = emptyList(),
    /** 是否是展开在父对话下级的子对话行。 */
    val isChild: Boolean = false,
    /** 来源徽标(例如「微信」「计划」)。 */
    val badge: String? = null,
    /** 若为子对话,记录其所属父对话编号。 */
    val deskParentId: String? = null,
)

/** 一次批量归档的结果:归档了几个、几个因为在跑任务或是当前对话没动。 */
data class ArchiveBatch(val archived: Int, val skipped: Int)

/** 刚归档的那一条:底部给几秒钟的「撤销」。 */
data class ArchiveUndo(val id: String, val title: String)

/** 归档视图里的时间段:本周归档的、本月早些时候的、更早的。 */
enum class ArchivePeriod { ThisWeek, ThisMonth, Earlier }

/** 归档视图里的一组。[rows] 保持传进来的顺序(按归档时间倒序)。 */
data class ArchiveGroup(val period: ArchivePeriod, val rows: List<DrawerConversation>)

/** 侧栏里的一个项目分组及其成员对话。 */
data class DrawerProjectGroup(val project: Project, val rows: List<DrawerConversation>)

/** 侧栏里的对话分段:进行中(仅未归属项目的独立对话)、项目分组(项目内对话原地标运行态)、置顶、最近。 */
data class DrawerSections(
    val running: List<DrawerConversation>,
    val recent: List<DrawerConversation>,
    val pinned: List<DrawerConversation> = emptyList(),
    val projects: List<DrawerProjectGroup> = emptyList(),
) {
    /** 是否有归属项目的对话正在运行(用于在项目段头显示「后台屏」入口)。 */
    val hasProjectRunning: Boolean get() = projects.any { g -> g.rows.any { it.running } }
}

/** 多选能勾的对话:普通侧栏是此刻列出来的;归档视图里是收起来的那些。没有编号的行勾不了。
 * 展开着的父对话,其展开在下级的子对话也一并可勾,免得展开后勾不到、计数对不上。 */
fun drawerSelectableIds(
    sections: DrawerSections,
    archived: List<DrawerConversation>,
    archivedView: Boolean,
    expandedParents: Set<String> = emptySet(),
): Set<String> =
    if (archivedView) archived.mapNotNull { it.id }.toSet()
    else buildSet {
        (sections.running + sections.pinned + sections.recent + sections.projects.flatMap { it.rows }).forEach { row ->
            row.id?.let { add(it) }
            if (row.id != null && row.id in expandedParents) row.children.mapNotNull { it.id }.forEach { add(it) }
        }
    }

internal const val DRAWER_END_KEY = "end"

/** 普通侧栏列表最上面一项的键;没有内容时只剩末尾占位。 */
internal fun drawerNormalFirstKey(
    sections: DrawerSections,
    showProjectsSection: Boolean,
    hasArchiveEntry: Boolean = false,
): String = when {
    sections.running.isNotEmpty() -> "h-running"
    showProjectsSection -> "h-projects"
    sections.pinned.isNotEmpty() -> "h-pinned"
    sections.recent.isNotEmpty() -> "h-recent"
    hasArchiveEntry -> "archive-entry"
    else -> DRAWER_END_KEY
}

/**
 * 普通列表顶部段键变化时是否该回到顶上:
 * 首次进入或从状态恢复时不强行回顶;从空列表首次加载出内容时必须回顶,避免按末尾占位键跳到底部;
 * 原本停在旧首项最顶上、而新段插在它前面时也回顶把新段露出来,已经往下翻则保持当前位置。
 */
internal fun shouldResetDrawerScrollToTop(
    previousFirstKey: String?,
    currentFirstKey: String,
    firstVisibleKey: Any?,
    firstVisibleScrollOffset: Int,
): Boolean {
    if (previousFirstKey == null || previousFirstKey == currentFirstKey) return false
    if (previousFirstKey == DRAWER_END_KEY) return true
    return firstVisibleKey == previousFirstKey && firstVisibleScrollOffset == 0
}

/** 搜索候选:删掉的当场不搜;再按归档状态筛,全部时归档的也搜(结果行带归档标记)。 */
internal fun drawerSearchCandidates(
    all: List<ConversationSummary>,
    deleted: Set<String>,
    filter: SearchArchiveFilter,
): List<ConversationSummary> =
    all.asSequence()
        .filter { it.id !in deleted }
        .filter {
            when (filter) {
                SearchArchiveFilter.All -> true
                SearchArchiveFilter.Active -> it.archivedAt == null
                SearchArchiveFilter.Archived -> it.archivedAt != null
            }
        }
        .map { it.copy(title = ChatCopy.plainTitle(it.title)) }
        .toList()

/** 搜索拿到的原始命中;显示前再按此刻的置顶、运行、时间换成侧栏里的行。 */
internal data class SearchOutcome(
    val query: String,
    val hits: List<ConversationHit>,
    val searching: Boolean,
    val truncated: Boolean = false,
)

/** 当前对话在侧栏里的样子:有没有任务在跑、标题、副标题(在做什么)、所属项目(刚启动还没落盘时用)。 */
data class CurrentConversation(
    val id: String?,
    val running: Boolean,
    val title: String,
    val subtitle: String,
    val projectId: String? = null,
)

/**
 * 侧栏的三段:「进行中」是当前对话(有任务时)和别的有任务在跑的对话;「置顶」是其余置顶了的对话,最近置顶的在前;
 * 「最近」是剩下的对话,最近改过的在前。每个对话只出现在一段里:置顶的对话有任务在跑时列在进行中(带图钉),跑完回到置顶。
 * 归档的对话不进置顶和最近,但仍然在跑任务时列在进行中;当前正在看的那个即使归档了也留着,方便知道自己在哪。
 */
fun drawerSections(
    all: List<ConversationSummary>,
    current: CurrentConversation,
    others: List<String>,
    otherTitle: (String) -> String?,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    projects: List<Project> = emptyList(),
    wechatThreadId: String? = null,
    planThreadIds: Set<String> = emptySet(),
    parentResolver: (String) -> String? = { null },
    wechatBadge: String = "",
    planBadge: String = "",
): DrawerSections {
    val byId = all.associateBy { it.id }
    val projectNames = projects.associate { it.id to it.name }
    fun timeOf(id: String?) = byId[id]?.takeIf { it.updatedAt != 0L }?.let { conversationTime(it.updatedAt, now, zone) }.orEmpty()
    fun pinned(id: String?) = byId[id]?.pinnedAt != null
    fun archived(id: String?) = byId[id]?.archivedAt != null
    fun saved(id: String?) = byId[id]?.updatedAt?.let { it != 0L } ?: false
    fun badgeOf(id: String?): String? = when {
        id == null -> null
        id == wechatThreadId && wechatBadge.isNotBlank() -> wechatBadge
        id in planThreadIds && planBadge.isNotBlank() -> planBadge
        else -> null
    }
    // 解析父对话链,把后台派活子对话稳定挂回其顶层父对话(避免多层嵌套或环路)
    fun rootParentOf(id: String): String? {
        var cur: String? = byId[id]?.deskParentId ?: parentResolver(id)
        var lastValid: String? = null
        val seen = mutableSetOf(id)
        while (cur != null && seen.add(cur)) {
            if (cur in byId || cur == current.id) lastValid = cur
            cur = byId[cur]?.deskParentId ?: parentResolver(cur)
        }
        return lastValid
    }
    fun projectOf(id: String?): String? {
        if (id == null) return current.projectId?.takeIf { current.id == null && it in projectNames }
        val direct = byId[id]?.projectId?.takeIf { it in projectNames }
        if (direct != null) return direct
        // 刚启动、还没落盘进对话列表的项目任务:兜底用当前对话自带的项目归属
        if (byId[id] == null && id == current.id) return current.projectId?.takeIf { it in projectNames }
        val p = rootParentOf(id)
        return p?.let { byId[it]?.projectId?.takeIf { pid -> pid in projectNames } }
    }

    // 所有直接运行中的对话编号(含后台子对话)
    val directRunningIds = buildSet {
        if (current.running && current.id != null) add(current.id)
        others.forEach { add(it) }
    }
    // 将子对话归类到各自父对话下
    val savedChildrenByParent = mutableMapOf<String, MutableList<ConversationSummary>>()
    val childIdSet = mutableSetOf<String>()
    all.forEach { s ->
        val parent = rootParentOf(s.id)
        if (parent != null && parent != s.id) {
            childIdSet += s.id
            if (s.archivedAt == null || s.id == current.id || s.id in directRunningIds) {
                savedChildrenByParent.getOrPut(parent) { mutableListOf() }.add(s)
            }
        }
    }
    // 正在跑、但尚未落盘进 all 的子对话也归并到其父对话下
    val runningUnsavedChildrenByParent = mutableMapOf<String, MutableList<String>>()
    val runningChildParents = mutableSetOf<String>()
    directRunningIds.forEach { rid ->
        val parent = rootParentOf(rid)
        if (parent != null && parent != rid) {
            childIdSet += rid
            runningChildParents += parent
            if (rid !in byId) {
                runningUnsavedChildrenByParent.getOrPut(parent) { mutableListOf() }.add(rid)
            }
        }
    }

    fun buildChildren(parentId: String): List<DrawerConversation> {
        val savedRows = savedChildrenByParent[parentId].orEmpty()
            .sortedWith(compareByDescending<ConversationSummary> { it.id in directRunningIds }.thenByDescending { it.updatedAt })
            .map { cs ->
                val isRun = cs.id in directRunningIds
                drawerEntry(
                    cs, current.id, running = isRun,
                    time = timeOf(cs.id),
                    subtitle = if (isRun) tr(R.string.drawer_running) else "",
                    projectName = projectOf(cs.id)?.let(projectNames::get),
                    isChild = true,
                    badge = badgeOf(cs.id),
                    deskParentId = parentId,
                )
            }
        val unsavedRows = runningUnsavedChildrenByParent[parentId].orEmpty().distinct().map { cid ->
            val title = otherTitle(cid)?.let(ChatCopy::plainTitle)?.ifBlank { null } ?: tr(R.string.drawer_running_task)
            DrawerConversation(
                id = cid, title = title, subtitle = tr(R.string.drawer_running),
                running = true, current = cid == current.id, enabled = true,
                time = "", projectId = projectOf(parentId), projectName = projectOf(parentId)?.let(projectNames::get),
                isChild = true, badge = badgeOf(cid), deskParentId = parentId,
            )
        }
        return unsavedRows + savedRows
    }

    val effectiveRunningParents = (directRunningIds.filter { it !in childIdSet } + runningChildParents).toSet()

    fun makeParentEntry(s: ConversationSummary): DrawerConversation {
        val kids = buildChildren(s.id)
        val isRun = s.id in effectiveRunningParents
        val sub = when {
            s.id == current.id && current.running && current.subtitle.isNotBlank() -> current.subtitle
            isRun -> kids.firstOrNull { it.running }?.title?.takeIf { it.isNotBlank() } ?: tr(R.string.drawer_running)
            else -> ""
        }
        val pid = s.projectId?.takeIf { it in projectNames }
        return drawerEntry(
            s, current.id, running = isRun, time = timeOf(s.id),
            subtitle = sub, projectName = pid?.let(projectNames::get),
            children = kids, badge = badgeOf(s.id),
        )
    }

    // 顶层可见对话(不含子对话;归档对话仅当前正在看或在跑时露出)
    val topSummaries = all.filter { it.id !in childIdSet && (it.archivedAt == null || it.id == current.id || it.id in effectiveRunningParents) }
    val topById = topSummaries.associateBy { it.id }

    // 尚未落盘、也没有归属任何项目的运行中对话 -> 放进顶部「进行中」
    // 已归属项目的对话(不论是否在跑)原地留在所属项目分组里高亮运行态,彻底避免「项目 + 进行中」重复出现两条
    val running = buildList {
        if (current.running && (current.id == null || current.id !in childIdSet)) {
            val pid = projectOf(current.id)
            if (pid == null) {
                val kids = current.id?.let(::buildChildren).orEmpty()
                add(DrawerConversation(
                    current.id, current.title.ifBlank { tr(R.string.chat_new) }, current.subtitle,
                    true, true, true, time = timeOf(current.id), pinned = pinned(current.id),
                    site = byId[current.id]?.page?.host, branch = byId[current.id]?.branchOf != null,
                    archived = archived(current.id), saved = saved(current.id),
                    projectId = null, projectName = null, children = kids, badge = badgeOf(current.id),
                ))
            }
        }
        val alreadyInRunning = mapNotNull { it.id }.toMutableSet()
        // 其余未归属项目的运行中父对话
        effectiveRunningParents.forEach { rid ->
            if (rid in alreadyInRunning) return@forEach
            if (projectOf(rid) != null) return@forEach
            val existing = topById[rid]
            if (existing != null) {
                add(makeParentEntry(existing))
                alreadyInRunning += rid
            } else {
                val title = (byId[rid]?.title ?: otherTitle(rid))?.let(ChatCopy::plainTitle)?.ifBlank { null } ?: tr(R.string.drawer_running_task)
                add(DrawerConversation(
                    rid, title, tr(R.string.drawer_running), running = true, current = rid == current.id, enabled = true,
                    time = timeOf(rid), pinned = pinned(rid), site = byId[rid]?.page?.host,
                    branch = byId[rid]?.branchOf != null, archived = archived(rid), saved = saved(rid),
                    children = buildChildren(rid), badge = badgeOf(rid),
                ))
                alreadyInRunning += rid
            }
        }
    }
    val topRunningIds = running.mapNotNull { it.id }.toSet()

    // 项目分组:项目内正在跑的对话排在最前原地亮圆点,不再抽到顶部重复显示
    val grouped = topSummaries.filter { it.projectId != null && it.projectId in projectNames }.groupBy { it.projectId!! }
    val projectGroups = projects.map { project ->
        val savedRows = grouped[project.id].orEmpty()
            .sortedWith(
                compareByDescending<ConversationSummary> { it.id in effectiveRunningParents }
                    .thenByDescending { it.pinnedAt != null }
                    .thenByDescending { it.pinnedAt ?: 0L }
                    .thenByDescending { it.updatedAt },
            )
            .map(::makeParentEntry)
        // 属于该项目、正在跑但尚未落盘的对话补进分组顶部,免得刚启动的项目任务短暂隐身
        val extra = buildList {
            val added = mutableSetOf<String?>()
            if (current.running && (current.id == null || current.id !in childIdSet) &&
                projectOf(current.id) == project.id && (current.id == null || current.id !in topById)
            ) {
                add(DrawerConversation(
                    current.id, current.title.ifBlank { tr(R.string.chat_new) }, current.subtitle,
                    true, true, true, time = timeOf(current.id), pinned = pinned(current.id),
                    site = byId[current.id]?.page?.host, branch = byId[current.id]?.branchOf != null,
                    archived = archived(current.id), saved = saved(current.id),
                    projectId = project.id, projectName = project.name,
                    children = current.id?.let(::buildChildren).orEmpty(), badge = badgeOf(current.id),
                ))
                added += current.id
            }
            effectiveRunningParents.forEach { rid ->
                if (rid in topById || rid in added) return@forEach
                if (projectOf(rid) != project.id) return@forEach
                val title = (byId[rid]?.title ?: otherTitle(rid))?.let(ChatCopy::plainTitle)?.ifBlank { null } ?: tr(R.string.drawer_running_task)
                add(DrawerConversation(
                    rid, title, tr(R.string.drawer_running), running = true, current = rid == current.id, enabled = true,
                    time = timeOf(rid), pinned = pinned(rid), site = byId[rid]?.page?.host,
                    branch = byId[rid]?.branchOf != null, archived = archived(rid), saved = saved(rid),
                    projectId = project.id, projectName = project.name,
                    children = buildChildren(rid), badge = badgeOf(rid),
                ))
                added += rid
            }
        }
        DrawerProjectGroup(project, extra + savedRows)
    }

    val standalone = topSummaries.filter { it.id !in topRunningIds && (it.projectId == null || it.projectId !in projectNames) }
    val pinnedRows = standalone.filter { it.pinnedAt != null }.sortedByDescending { it.pinnedAt }.map(::makeParentEntry)
    val recent = standalone.asSequence().filter { it.pinnedAt == null }.take(MAX_RECENT).map(::makeParentEntry).toList()
    return DrawerSections(running, recent, pinnedRows, projectGroups)
}

/** 一条对话在侧栏里的样子:侧栏列表和搜索结果共用，免得两处规则走岔。 */
internal fun drawerEntry(
    s: ConversationSummary,
    currentId: String?,
    running: Boolean,
    time: String,
    subtitle: String = "",
    target: ChatTarget? = null,
    projectName: String? = null,
    children: List<DrawerConversation> = emptyList(),
    isChild: Boolean = false,
    badge: String? = null,
    deskParentId: String? = s.deskParentId,
): DrawerConversation {
    val isCurrent = s.id == currentId
    return DrawerConversation(
        s.id, ChatCopy.plainTitle(s.title), subtitle, running, isCurrent, true, time,
        pinned = s.pinnedAt != null, site = s.page?.host, branch = s.branchOf != null,
        archived = s.archivedAt != null, saved = s.updatedAt != 0L, archivedAt = s.archivedAt, target = target,
        projectId = s.projectId, projectName = projectName,
        children = children, isChild = isChild, badge = badge, deskParentId = deskParentId,
    )
}

/** 对话的时间:今天写时刻,昨天写「昨天」,一周内写星期几,今年写几月几日,更早带年份。 */
fun conversationTime(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(at).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val day: LocalDate = t.toLocalDate()
    val days = today.toEpochDay() - day.toEpochDay()
    return when {
        days <= 0L -> "%d:%02d".format(t.hour, t.minute)
        days == 1L -> tr(R.string.drawer_yesterday)
        days < 7L -> t.dayOfWeek.getDisplayName(DateTextStyle.SHORT, uiLocale())
        day.year == today.year -> tr(R.string.date_month_day, day.monthValue, day.month.getDisplayName(DateTextStyle.SHORT, uiLocale()), day.dayOfMonth)
        else -> tr(R.string.date_year_month_day, day.year, day.monthValue, day.month.getDisplayName(DateTextStyle.SHORT, uiLocale()), day.dayOfMonth)
    }
}

/** 归档的时间落在哪一段:本周(周一起算)、本月早些时候、更早。 */
fun archivePeriod(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): ArchivePeriod {
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    return when {
        !day.isBefore(weekStart) -> ArchivePeriod.ThisWeek
        day.year == today.year && day.month == today.month -> ArchivePeriod.ThisMonth
        else -> ArchivePeriod.Earlier
    }
}

/** 归档视图按时间段分组;没记归档时间的归到「更早」,不会漏掉。空组不出现。 */
fun archiveGroups(
    rows: List<DrawerConversation>,
    now: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): List<ArchiveGroup> =
    ArchivePeriod.values().mapNotNull { period ->
        val group = rows.filter {
            (it.archivedAt?.let { at -> archivePeriod(at, now, zone) } ?: ArchivePeriod.Earlier) == period
        }
        if (group.isEmpty()) null else ArchiveGroup(period, group)
    }

/** 分组标题:本周 / 本月 / 更早。 */
fun archivePeriodLabel(period: ArchivePeriod): String = tr(
    when (period) {
        ArchivePeriod.ThisWeek -> R.string.drawer_archive_this_week
        ArchivePeriod.ThisMonth -> R.string.drawer_archive_this_month
        ArchivePeriod.Earlier -> R.string.drawer_archive_earlier
    }
)

/** 「归档于 3 天前」;当天归档的说「今天归档」。 */
fun archivedAgo(at: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val days = (today.toEpochDay() - day.toEpochDay()).coerceAtLeast(0L).toInt()
    return if (days == 0) tr(R.string.drawer_archived_today)
    else trPlural(R.plurals.drawer_archived_days_ago, days, days)
}

/** 侧栏顶上 Mika 名字下面那行状态,和它是不是好的(绿点)还是要处理(橙点)。 */
fun readiness(check: Prerequisites.Check): Pair<String, Boolean> = when {
    !check.canStartTask -> tr(R.string.chat_cannot_start) to false
    !check.phoneReady -> tr(R.string.drawer_phone_not_ready) to false
    else -> tr(R.string.all_ready) to true
}

private const val MAX_RECENT = 50
