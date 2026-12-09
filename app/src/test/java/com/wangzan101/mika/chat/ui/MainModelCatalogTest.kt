package com.wangzan101.mika.chat.ui

import com.wangzan101.mika.core.model.Capabilities
import com.wangzan101.mika.core.model.ChatModel
import com.wangzan101.mika.core.model.ListedModel
import com.wangzan101.mika.core.model.Message
import com.wangzan101.mika.core.model.ModelReply
import com.wangzan101.mika.core.model.ModelRole
import com.wangzan101.mika.core.model.StopReason
import com.wangzan101.mika.core.model.ToolSpec
import com.wangzan101.mika.core.model.Usage
import com.wangzan101.mika.settings.AesGcmKeyCipher
import com.wangzan101.mika.settings.ModelChoice
import com.wangzan101.mika.settings.Provider
import com.wangzan101.mika.settings.ProviderConfig
import com.wangzan101.mika.settings.ProviderStore
import com.wangzan101.mika.settings.RoleChoice
import com.wangzan101.mika.settings.choose
import com.wangzan101.mika.settings.connect
import com.wangzan101.mika.settings.ensureConfigId
import com.wangzan101.mika.settings.removeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import javax.crypto.KeyGenerator

class MainModelCatalogTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun store() = ProviderStore(tmp.root, AesGcmKeyCipher { key }, userAgent = "Mika/test") { cfg, _, _, _ ->
        FakeModel(cfg.model, cfg.capabilities)
    }

    private fun ProviderStore.connectOne(name: String, vararg models: String): Provider =
        connect(name, ProviderConfig.Kind.OpenAiCompat, "https://${name.lowercase()}.test/v1", "k", models.map { ListedModel(it) })

    private fun cap(tools: Boolean = true) = Capabilities(toolCalls = tools, vision = false, contextTokens = 64_000, reasoning = false)

    @Test fun optionsOfferOnlyModelsNoGroups() {
        val s = store()
        val p = s.connectOne("P", "m1", "m2")
        val a = s.ensureConfigId(p.id, "m1", cap())!!
        s.ensureConfigId(p.id, "m2", cap())!!

        val options = ProviderMainModelCatalog(s).options()
        assertEquals(listOf("m1", "m2"), options.map { it.title })
        assertEquals(listOf(ModelChoice.Model(a)), options.take(1).map { it.choice })
        assertTrue(options.all { !it.group })
        assertEquals("P", options[0].subtitle)
    }

    @Test fun optionsOfferOnlyModelsThatSelectionAccepts() {
        val s = store()
        val p = s.connectOne("P", "zz-tool", "aa-plain")
        s.ensureConfigId(p.id, "zz-tool", cap(tools = true))
        s.ensureConfigId(p.id, "aa-plain", cap(tools = false))
        assertEquals(listOf("zz-tool"), ProviderMainModelCatalog(s).options().map { it.title })
    }


    @Test fun labelsCoverModelsAndFollowingSettings() {
        val s = store()
        val p = s.connectOne("P", "m1")
        val a = s.ensureConfigId(p.id, "m1", cap())!!
        s.choose(ModelRole.Main, RoleChoice.Model(a))
        val catalog = ProviderMainModelCatalog(s)

        assertEquals("m1", catalog.globalLabel())
        assertEquals("m1", catalog.label(ModelChoice.Model(a)))
        assertFalse(catalog.isGroup(ModelChoice.Model(a)))
        assertNull(catalog.label(ModelChoice.Model("gone")))
        assertNull(catalog.usable(ModelChoice.Model("gone")))
    }

    @Test fun followingASpecificMainModelUsesItsModelName() {
        val s = store()
        val p = s.connectOne("P", "m1")
        val a = s.ensureConfigId(p.id, "m1", cap())!!
        s.choose(ModelRole.Main, RoleChoice.Model(a))
        assertEquals("m1", ProviderMainModelCatalog(s).globalLabel())
    }

    @Test fun catalogReflectsProviderChangesWithoutRecreatingIt() {
        val s = store()
        val p = s.connectOne("P", "m1", "m2")
        s.ensureConfigId(p.id, "m1", cap())!!
        s.ensureConfigId(p.id, "m2", cap())!!
        val catalog = ProviderMainModelCatalog(s)
        assertEquals(2, catalog.options().size)
        assertEquals(listOf("m1", "m2"), catalog.options().map { it.title })
        s.removeProvider(p.id)
        assertTrue(catalog.options().isEmpty())
        assertNull(catalog.globalLabel())
    }

    private class FakeModel(override val name: String, override val capabilities: Capabilities) : ChatModel {
        override suspend fun complete(system: String, messages: List<Message>, tools: List<ToolSpec>): ModelReply =
            ModelReply(emptyList(), StopReason.EndTurn, Usage(1, 1))
    }
}
