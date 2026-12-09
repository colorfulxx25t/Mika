package com.wangzan101.mika.settings

import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.core.model.OpenAiServiceTier
import com.wangzan101.mika.core.model.usage.TokenBudgetLimits
import kotlinx.serialization.json.add
import java.io.IOException

// 服务商存储:主模型选择、备援链与各模型设置
/**
 * 定一个用途:用户选什么就是什么,不看能力标记。选具体模型当主模型时把工具调用标记记为 true(运行时据此发工具定义);
 * 看图标记不改存着的,在 [configFor] 里按当下的选择推出来,换走了就跟着回去。之后没人用的配置删掉。
 * 配置不存在、模型名为空或这个用途不接受这种选择(见 [RoleChoices.with])时返回 false。
 */
fun ProviderStore.choose(role: ModelRole, choice: RoleChoice): Boolean {
    return synchronized(this) {
        if (choice is RoleChoice.Model && configById(choice.configId)?.canUseForChat() != true) return false
        val next = _roles.value.with(role, choice) ?: return false
        if (choice is RoleChoice.Model) {
            _configs.value = _configs.value.map { c ->
                if (c.id != choice.configId) c
                else if (role == ModelRole.Main) c.copy(capabilities = c.capabilities.copy(toolCalls = true))
                else c
            }
        }
        _roles.value = next
        dropMainFromFallbacks()
        prune()
        writeConfig()
        return true
    }
}

/**
 * 把服务商 [providerId] 下的 [model] 备成一条配置(没有就按 [caps] 建;已有这条就原样返回它的配置 id,能力标记不动)。
 * 返回配置 id;不派给任何用途。服务商不存在返回 null。
 */
fun ProviderStore.ensureConfigId(providerId: String, model: String, caps: Capabilities): String? {
    return synchronized(this) {
        val p = provider(providerId) ?: return null
        val name = model.trim()
        if (name.isEmpty()) return null
        _configs.value.firstOrNull { it.providerId == p.id && it.model == name }?.let { return it.id }
        val id = newId()
        save(ProviderConfig(id, p.kind, p.baseUrl, name, caps, p.name, p.id), null)
        return id
    }
}

/** 备援链里混进的角色自身配置清掉。 */
internal fun ProviderStore.dropRoleFromFallbacks(role: ModelRole) {
    val roleId = _roles.value.resolve(role) ?: return
    val current = _roles.value.fallbacks(role)
    if (roleId !in current) return
    _roles.value = _roles.value.withFallbacks(role, current.filter { it != roleId })
}

internal fun ProviderStore.dropMainFromFallbacks() {
    dropRoleFromFallbacks(ModelRole.Main)
}

/** [providerId] 下的 [model] 是不是当前主模型(备援手填时挡下用,MK-1 D1)。 */
fun ProviderStore.isMainModel(providerId: String, model: String): Boolean =
    configFor(ModelRole.Main)?.let { it.providerId == providerId && it.model == model } == true

/**
 * 改指定角色备援链的第 [slot] 位: [configId] 为 null 是撤掉这一位(后面的往前补);
 * 已在链里的配置是移动到目标位(不重复占位);新配置在目标位有空位时替换、链未满时接在末尾
 * (中间有空槽也照接,不留空位)。链最长 [MAX_FALLBACKS]。
 */
fun ProviderStore.setFallback(role: ModelRole, slot: Int, configId: String?): Boolean {
    return synchronized(this) {
        if (slot < 0 || slot >= MAX_FALLBACKS) return false
        if (configId != null && configById(configId)?.canUseForChat() != true) return false
        val current = _roles.value.fallbacks(role)
        val next = when {
            configId == null -> if (slot in current.indices) current.toMutableList().apply { removeAt(slot) } else return true
            configId in current -> {
                val rest = current.filter { it != configId }
                rest.toMutableList().apply { add(minOf(slot, rest.size), configId) }
            }
            slot in current.indices -> current.toMutableList().apply { this[slot] = configId }
            current.size < MAX_FALLBACKS -> current + configId
            else -> return false
        }
        if (next == current) return true
        _roles.value = _roles.value.withFallbacks(role, next)
        dropRoleFromFallbacks(role)
        prune()
        writeConfig()
        return true
    }
}

/** 保持旧方法签名完全兼容 */
fun ProviderStore.setMainFallback(slot: Int, configId: String?): Boolean = synchronized(this) { setFallback(ModelRole.Main, slot, configId) }

/**
 * 备援链里第 [from] 位挪到第 [to] 位,其余按原来的先后排;越界为 null,原地不动返回原链。
 * 纯函数,[ProviderStore.moveFallback]、语音备援链(`VoiceFallbacks.moved`)和界面的上移/下移都按它算。
 */
internal fun <T> movedFallbacks(chain: List<T>, from: Int, to: Int): List<T>? {
    if (from !in chain.indices || to !in chain.indices) return null
    if (from == to) return chain
    return chain.toMutableList().apply { add(to, removeAt(from)) }
}

/**
 * 在 [role] 的备援链里把第 [from] 位挪到第 [to] 位(上移/下移是相邻两位),只改这一个用途的链。
 * 越界返回 false、什么也不改;和 [setFallback] 一样在锁里改、写同一个配置文件。
 */
fun ProviderStore.moveFallback(role: ModelRole, from: Int, to: Int): Boolean {
    return synchronized(this) {
        val current = _roles.value.fallbacks(role)
        val next = movedFallbacks(current, from, to) ?: return false
        if (next == current) return true
        _roles.value = _roles.value.withFallbacks(role, next)
        writeConfig()
        return true
    }
}

/** 只改这个用途;不支持的协议、跟随主模型的用途或列表明确不支持的档位不接受。 */
fun ProviderStore.setReasoningEffort(role: ModelRole, effort: String?): Boolean {
    return synchronized(this) {
        if (_roles.value[role] !is RoleChoice.Model) return false
        val cfgs = listOfNotNull(configFor(role))
        if (cfgs.isEmpty()) return false
        if (effort != null && cfgs.none { cfg ->
                val options = ReasoningOptions.of(cfg, listedOf(cfg))
                options != null && effort in options.levels
            }) return false
        _roles.value = _roles.value.copy(reasoningEfforts =
            if (effort == null) _roles.value.reasoningEfforts - role else _roles.value.reasoningEfforts + (role to effort))
        writeConfig()
        return true
    }
}

fun ProviderStore.setModelContext(configId: String, settings: ModelContextSettings): Boolean {
    return synchronized(this) {
        val cfg = _configs.value.firstOrNull { it.id == configId } ?: return false
        val p = provider(cfg.providerId) ?: return false
        if (!settings.validFor(cfg.capabilities.contextTokens)) return false
        val saved = if (settings == ModelContextSettings()) p.contextSettings - cfg.model
            else p.contextSettings + (cfg.model to settings)
        return saveProviderSettings(p.copy(contextSettings = saved))
    }
}

fun ProviderStore.setModelServiceTier(providerId: String, model: String, tier: OpenAiServiceTier?): Boolean {
    return synchronized(this) {
        val p = provider(providerId) ?: return false
        if (model.isBlank() || !p.supportsServiceTier(model)) return false
        val tiers = if (tier == null) p.serviceTiers - model else p.serviceTiers + (model to tier)
        return saveProviderSettings(p.copy(serviceTiers = tiers))
    }
}

/** 修改这家每日 Token 预算；写盘失败时保留内存和盘上原值。 */
fun ProviderStore.setDailyTokenBudget(providerId: String, limit: Long?): Boolean {
    return synchronized(this) {
        if (limit != null && !TokenBudgetLimits.valid(limit)) return false
        val p = provider(providerId) ?: return false
        return saveProviderSettings(p.copy(dailyTokenBudget = limit))
    }
}

internal fun ProviderStore.saveProviderSettings(p: Provider): Boolean {
    val updated = _providers.value.map { if (it.id == p.id) p else it }
    try {
        writeAtomically(configFile, configJson(updated))
    } catch (_: Exception) {
        return false
    }
    _providers.value = updated
    return true
}

/** 记下用户说的 [model] 能不能看图(见 [Provider.visionOverrides]);服务商不存在时返回 false。 */
fun ProviderStore.setModelVision(providerId: String, model: String, sees: Boolean): Boolean {
    return synchronized(this) {
        val p = provider(providerId) ?: return false
        _providers.value = _providers.value.map { if (it.id == p.id) p.copy(visionOverrides = p.visionOverrides + (model to sees)) else it }
        writeConfig()
        return true
    }
}

internal fun ProviderStore.saveRoleSelection(
    providers: List<Provider>, configs: List<ProviderConfig>, roles: RoleChoices,
): Boolean {
    try {
        writeAtomically(configFile, configJson(providers, configs, roles))
    } catch (_: IOException) {
        return false
    }
    _providers.value = providers
    _configs.value = configs
    _roles.value = roles
    return true
}

/** 主模型的「看图定位已验证」(开发者选项里改);主模型没选时不动。 */
fun ProviderStore.setVisionGroundingVerified(verified: Boolean) {
    synchronized(this) {
        val ids = _roles.value.resolveConfig(ModelRole.Main)?.let { setOf(it) } ?: return
        _configs.value = _configs.value.map { c ->
            if (c.id in ids) c.copy(capabilities = c.capabilities.copy(groundingVerified = verified)) else c
        }
        writeConfig()
    }
}
