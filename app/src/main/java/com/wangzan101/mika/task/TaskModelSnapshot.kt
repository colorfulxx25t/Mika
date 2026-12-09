package com.wangzan101.mika.task

import com.wangzan101.mika.core.agent.RetryingChatModel
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.core.model.ModelSession
import com.wangzan101.mika.settings.ModelChoice
import com.wangzan101.mika.settings.Provider
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.settings.effectiveRoles
import com.wangzan101.mika.settings.mainFallbackChain
import com.wangzan101.mika.settings.mainProviderId
import com.wangzan101.mika.settings.primaryModelFor
import com.wangzan101.mika.settings.untestedMainProvider
import com.wangzan101.mika.settings.usableMainChoice

/** 一次任务不可变的模型快照；任务开始后设置或对话覆盖再变也不会改这份实例。 */
data class TaskModelSnapshot(
    val main: ChatModel?,
    val mainFallbacks: List<ChatModel> = emptyList(),
    val mainProviderIds: List<String?> = emptyList(),
    val retestProvider: Provider? = null,
    val conversationChoice: ModelChoice? = null,
) {
    /**
     * 任务主循环之外的一次性调用(起标题、收尾交代、结局判定、记忆提取……)用的模型:自带这个用途的备援链和重试,
     * 和 [com.wangzan101.mika.settings.modelFor] 同一套。主循环自己管备援,用 [main] 本身。
     */
    val oneShotMain: ChatModel? get() = main?.let { RetryingChatModel(listOf(it) + mainFallbacks) }

    companion object {
        /** 在同一个 ProviderStore 锁内解析一次完整路由，避免设置写入拼出半新半旧的快照。 */
        fun capture(
            store: ProviderStore,
            session: ModelSession,
            mainOverride: ModelChoice? = null,
            mainEffort: String? = null,
        ): TaskModelSnapshot =
            synchronized(store) {
                val (mainFallbacks, fallbackProviders) = store.mainFallbackChain(session, mainOverride, mainEffort)
                TaskModelSnapshot(
                    main = store.primaryModelFor(ModelRole.Main, session, mainOverride, mainEffort),
                    mainFallbacks = mainFallbacks.toList(),
                    mainProviderIds = (listOf(store.mainProviderId(mainOverride)) + fallbackProviders).toList(),
                    retestProvider = store.untestedMainProvider(mainOverride),
                    conversationChoice = store.usableMainChoice(mainOverride),
                )
            }
    }
}
