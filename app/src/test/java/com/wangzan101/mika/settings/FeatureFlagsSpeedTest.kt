package com.wangzan101.mika.settings

import com.wangzan101.mika.core.agent.SpeedFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureFlagsSpeedTest {
    @Test fun freshInstallTurnsOnDefaultsButNotAdaptiveVision() {
        val f = FeatureFlags(FeatureFlagsCapsuleTest.MemoryPrefs()).speedFlags()
        // 单模型瘦身版:默认每步直接把截图发给主模型,按需看图默认关(v6)
        assertTrue(f.inlineScreen && f.batchSteps && f.replay && f.lightSteps && f.tablesAtBirth)
        assertFalse(f.adaptiveVision)
    }

    @Test fun earlierUpgradeOnlyAddsReplayOnce() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        // 上一版升级过、用户又关掉了连续操作:这次只加上回放、大小模型分工和界面压表,不动别的
        prefs.edit().putString("speed_flags", "inlineScreen,adaptiveVision").putBoolean("speed_defaults_applied_v2", true).commit()
        val flags = FeatureFlags(prefs)
        // 按需看图被 v6 关掉,其余照旧;升级之后用户手动关掉回放就保持关闭
        assertEquals(SpeedFlags(inlineScreen = true, replay = true, lightSteps = true, tablesAtBirth = true), flags.speedFlags())
        flags.setSpeed(flags.speedFlags().copy(replay = false))
        assertFalse(FeatureFlags(prefs).speedFlags().replay)
    }

    @Test fun existingDeviceSwitchesAdaptiveVisionOffOnceAndKeepsLaterManualChoice() {
        val prefs = FeatureFlagsCapsuleTest.MemoryPrefs()
        // 存量设备已跑过 v2–v5、按需看图还开着
        prefs.edit().putString("speed_flags", "inlineScreen,batchSteps,adaptiveVision,replay,lightSteps,tablesAtBirth")
            .putBoolean("speed_defaults_applied_v2", true).putBoolean("speed_defaults_applied_v3", true)
            .putBoolean("speed_defaults_applied_v4", true).putBoolean("speed_defaults_applied_v5", true).commit()
        val flags = FeatureFlags(prefs)
        // v6 把它一次性切到关,其余不动
        assertEquals(SpeedFlags(inlineScreen = true, batchSteps = true, replay = true, lightSteps = true, tablesAtBirth = true), flags.speedFlags())
        // 用户之后在开发者选项手动再开:不会再被 v6 反复覆盖
        flags.setSpeed(flags.speedFlags().copy(adaptiveVision = true))
        assertTrue(FeatureFlags(prefs).speedFlags().adaptiveVision)
    }
}