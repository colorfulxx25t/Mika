package com.wangzan101.mika.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.CoroutineContext

/**
 * 删掉一个对话会连带什么:有没有在跑或排队的任务(会被停掉),绑在它上面的定时任务有几条(会保留),
 * 它是前台对话时派活开的子对话有几个([keptChildren] 保留不动,[deletedChildren] 随它一并删掉)。
 */
data class DeleteImpact(val runningTask: Boolean, val schedules: Int, val keptChildren: Int = 0, val deletedChildren: Int = 0)

/** 一次批量删除的进度:一共 [total] 条,已经处理 [done] 条,其中 [failed] 条没删成。 */
data class DeleteBatch(val total: Int, val done: Int, val failed: Int) {
    /** 全部处理完了(不论成没成)。 */
    val finished: Boolean get() = done >= total
}

/**
 * 删掉一个对话:停掉它在跑、排队的任务并等它收尾(收尾时存进的那一轮也在删的范围里),
 * 然后删对话记录，再清理它的工作区(附件、用户发来的屏幕、任务写的文件)。
 * 定时任务有自己的管理页,不随历史对话删除;下次触发会在原对话编号下重新留下结果。
 * 运行记录(运行统计用)是全局的,不删。
 */
class ConversationDeleter(
    private val store: ConversationStore,
    /** 有任务在跑或排队的对话。 */
    private val active: StateFlow<List<String>>,
    /** 停掉这个对话所有在跑、排队的任务。 */
    private val cancelTasks: (conversationId: String) -> Unit,
    /** 绑在这个对话上的定时任务的编号;只用于删除前提示,计划本身保留。 */
    private val schedulesOf: (conversationId: String) -> List<String>,
    /** 删掉这个对话的工作区。 */
    private val deleteWorkspace: suspend (conversationId: String) -> Unit,
    /** 停任务后最多等它收尾这么久;过了照删。 */
    private val stopWaitMs: Long = 15_000,
    /** 读写定时任务和对话记录在哪儿做。 */
    private val io: CoroutineContext = Dispatchers.IO,
    private val forgetRemoteTasks: (String) -> Unit = {},
    private val isSharedWorkspace: (String) -> Boolean = { store.projectId(it) != null },
    private val onDeleted: suspend (String) -> Unit = {},
) {
    private fun cascadeTargets(conversationId: String): List<String> =
        (listOf(conversationId) + runCatching { store.deskChildrenAll(conversationId) }.getOrDefault(emptyList())).distinct()

    fun impact(conversationId: String): DeleteImpact {
        val targets = cascadeTargets(conversationId)
        val running = targets.any { it in active.value }
        val scheds = targets.sumOf { id -> runCatching { schedulesOf(id).size }.getOrDefault(0) }
        // 除它自己之外被级联删掉的子对话数
        val deletedChildren = (targets.size - 1).coerceAtLeast(0)
        return DeleteImpact(running, scheds, keptChildren = 0, deletedChildren = deletedChildren)
    }

    suspend fun delete(conversationId: String) {
        val targets = withContext(io) { cascadeTargets(conversationId) }
        val targetSet = targets.toSet()
        val activeTargets = active.value.filter { it in targetSet }
        if (activeTargets.isNotEmpty()) {
            activeTargets.forEach(cancelTasks)
            withTimeoutOrNull(stopWaitMs) { active.first { current -> current.none { it in targetSet } } }
        }
        val deletedWithShared = mutableListOf<Pair<String, Boolean>>()
        var childFailure: Throwable? = null
        withContext(io) {
            val allTargets = (targets + cascadeTargets(conversationId)).distinct()
            val sharedMain = isSharedWorkspace(conversationId)
            // 先删全部子对话,最后删父对话:任一子对话删除失败则中止,避免误删未成功移除对话的附件
            for (child in allTargets) {
                if (child == conversationId) continue
                val sharedChild = isSharedWorkspace(child)
                val deleted = runCatching {
                    forgetRemoteTasks(child)
                    store.delete(child)
                }
                if (deleted.isSuccess) {
                    deletedWithShared += child to sharedChild
                } else {
                    childFailure = deleted.exceptionOrNull()
                    break
                }
            }
            if (childFailure == null) {
                forgetRemoteTasks(conversationId)
                store.delete(conversationId)
                deletedWithShared += conversationId to sharedMain
            }
        }
        // Only clean up standalone attachments for conversations whose history was actually removed; shared project workspaces stay intact.
        for ((id, shared) in deletedWithShared) {
            if (!shared) {
                try { deleteWorkspace(id) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            }
            try { onDeleted(id) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
        childFailure?.let { throw it }
    }
}
