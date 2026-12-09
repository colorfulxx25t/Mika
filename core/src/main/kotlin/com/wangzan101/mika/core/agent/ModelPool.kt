package com.wangzan101.mika.core.agent

import com.wangzan101.mika.core.model.ModelErrors

import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.MemberKey
import com.wangzan101.mika.core.model.ModelError
import com.wangzan101.mika.core.model.ModelNeed
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.Part
import com.wangzan101.mika.core.model.Role
import com.wangzan101.mika.core.net.ProxyFailure

/** 一次调用的失败该不该换下一个模型、这个模型该冷却多久。 */
object FailoverPolicy {
    /**
     * 换模型能不能解决问题。限流、5xx、网络、鉴权、额度、模型不存在/不可用、不支持工具、登录失效都换;
     * 内容拒绝、上下文超长、请求本身不对、整份回复解析失败不换(流式途中的坏内容换,同流断开)(见 [ModelErrors.transient] 的重试分类)。
     */
    fun canFailover(e: Throwable): Boolean = when (e) {
        is ModelError.RateLimited, is ModelError.Network, is ModelError.StreamCut -> true
        // 流式途中读不懂的内容和流断开同一类;整份回复格式不符的换了也一样
        is ModelError.BadResponse -> ModelErrors.streamFault(e)
        is ModelError.Proxy -> e.failure == ProxyFailure.Unreachable
        is ModelError.Server -> e.status >= 500 || e.status == 429
        is ModelError.Auth, is ModelError.QuotaExceeded, is ModelError.ModelNotFound, is ModelError.ModelNotAvailable,
        is ModelError.ToolsUnsupported, is ModelError.ChatGptLimitReached, is ModelError.ChatGptNotEligible,
        is ModelError.SignInExpired, is ModelError.AccountPlanNotAllowed, is ModelError.DailyBudgetExceeded -> true
        else -> false
    }

    /** 这个模型出 [e] 后冷却多久。连续失败翻倍;限流按 Retry-After;鉴权/额度类久一点。 */
    fun cooldownMs(e: Throwable, failures: Int): Long = when (e) {
        is ModelError.RateLimited -> (e.retryAfterMs ?: 30_000L).coerceIn(5_000L, 30 * 60_000L)
        is ModelError.Auth, is ModelError.QuotaExceeded, is ModelError.SignInExpired,
        is ModelError.ChatGptLimitReached, is ModelError.ChatGptNotEligible, is ModelError.AccountPlanNotAllowed,
        is ModelError.DailyBudgetExceeded ->
            5 * 60_000L
        else -> (30_000L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(10 * 60_000L)
    }
}

/** 池里的一个成员:真实模型 + 选择用的元数据。单模型架构下池里只有一个成员(主模型)加备援链。 */
data class PoolMember(
    val key: MemberKey,
    val model: ChatModel,
    val priority: Int = 0,
    val weight: Int = 1,
    val costRank: Int? = null,
    /** 服务商在界面上的名字;只用于运行记录,不参与选择。 */
    val providerName: String = "",
) {
    /** 运行记录里的称呼:服务商 · 模型。 */
    val label: String get() = if (providerName.isEmpty()) key.model else "$providerName · ${key.model}"
}

/**
 * 一次调用可以选的一组模型。单模型架构下总是只有一个成员(主模型),备援由 [ModelCaller] 的主模型链负责;
 * 包成池是为了 [ModelCaller] 只有一条路径。
 */
interface ModelPool {
    val members: List<PoolMember>
    val groupName: String?

    /** 池作为整体对调用方承诺的能力;不经过 ModelCaller 的调用方用它。 */
    val capabilities: Capabilities

    /** 按这次请求的要求和策略排出尝试顺序;空列表表示没有可用成员。 */
    fun ordered(need: ModelNeed): List<PoolMember>

    /** 一次尝试的结果:成功 [error] 为 null;单模型池不记健康。 */
    fun noteResult(member: PoolMember, latencyMs: Long?, error: Throwable?)

    /** [model] 是不是这个池里的成员。 */
    fun owns(model: ChatModel): Boolean
}

/** 单成员池:主模型(和它的备援由 [ModelCaller] 的链管理)。 */
class SingleMemberPool(override val members: List<PoolMember>) : ModelPool {
    constructor(model: ChatModel) : this(listOf(PoolMember(MemberKey("", model.name), model)))

    override val groupName: String? = null
    override val capabilities: Capabilities get() = members.first().model.capabilities

    override fun ordered(need: ModelNeed): List<PoolMember> = members

    override fun noteResult(member: PoolMember, latencyMs: Long?, error: Throwable?) = Unit

    override fun owns(model: ChatModel): Boolean = members.any { it.model === model }
}

/** 任何 ChatModel 都能当池用;单模型架构下总是包成 [SingleMemberPool]。 */
fun ChatModel.asPool(): ModelPool = if (this is ModelPool) this else SingleMemberPool(this)

/** 换模型时去掉别的模型给的思考内容和工具调用私有字段;它们只能原样回给产生它的模型。 */
internal fun stripForeignPrivate(messages: List<Message>): List<Message> = messages.map { m ->
    if (m.role != Role.Assistant || m.parts.none { it is Part.Thinking || (it is Part.ToolCall && it.opaque != null) }) m
    else m.copy(parts = m.parts.mapNotNull { p ->
        when {
            p is Part.Thinking -> null
            p is Part.ToolCall && p.opaque != null -> p.copy(opaque = null)
            else -> p
        }
    })
}