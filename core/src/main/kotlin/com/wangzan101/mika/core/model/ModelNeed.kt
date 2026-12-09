package com.wangzan101.mika.core.model

/** 成员的稳定身份:按服务商 + 模型名,不按配置 id(配置删了重建会变)。 */
data class MemberKey(val providerId: String, val model: String) {
    override fun toString(): String = if (providerId.isEmpty()) model else "$providerId/$model"
}

/** 这一次请求对模型的要求;由 ModelCaller 按实际请求算。 */
data class ModelNeed(
    val toolCalls: Boolean = false,
    val vision: Boolean = false,
    val images: Int = 0,
    /** 估算的整份请求 token(消息 + 固定开销),用来筛掉窗口太小的模型。 */
    val estimatedTokens: Int = 0,
)