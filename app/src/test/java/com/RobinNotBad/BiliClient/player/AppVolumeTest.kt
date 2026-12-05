package com.RobinNotBad.BiliClient.player

import com.RobinNotBad.BiliClient.util.FakeSharedPreferences
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppVolumeTest {
    @Before fun setUp() {
        SharedPreferencesUtil.sharedPreferences = FakeSharedPreferences()
    }

    @After fun tearDown() {
        SharedPreferencesUtil.sharedPreferences = null
    }

    @Test fun 旧低音量迁移一次以后不再覆盖新设置() {
        SharedPreferencesUtil.putInt(PlayerVolumePolicy.KEY_GAIN_PERCENT, 1)
        assertTrue(AppVolume.gain() <= 0.01f)
        assertTrue(AppVolume.percent() > 0)
        AppVolume.setPercent(3)
        SharedPreferencesUtil.putInt(PlayerVolumePolicy.KEY_GAIN_PERCENT, 100)
        assertEquals(3, AppVolume.percent())
    }

    @Test fun 上游二十四分贝存档按响度迁移而不是按线性() {
        // 版本戳 2 表示上游已用 24 dB 曲线；40% 那里是 -14.4 dB，按线性会当成 -8 dB 而突然变响。
        SharedPreferencesUtil.putInt(PlayerVolumePolicy.KEY_GAIN_PERCENT, 40)
        SharedPreferencesUtil.putInt(PlayerVolumePolicy.KEY_LEGACY_CURVE_VERSION, 2)
        assertEquals(76, AppVolume.percent())
        assertTrue(AppVolume.gain() <= 0.1906f)
        assertTrue(AppVolume.gain() >= 0.187f)
    }

    @Test fun 旧静音保留而音量加只恢复第一档() {
        SharedPreferencesUtil.putInt(PlayerVolumePolicy.KEY_GAIN_PERCENT, 0)
        assertEquals(0, AppVolume.percent())
        assertEquals(1, AppVolume.step(1))
        assertEquals(0.001f, AppVolume.gain(), 0.000001f)
    }

    @Test fun 系统音量模式不能清除应用衰减() {
        AppVolume.setPercent(7)
        SharedPreferencesUtil.putBoolean(SettingsKeys.SHORTVIDEO_SYSTEM_VOLUME, true)
        assertEquals(7, AppVolume.percent())
        assertTrue(AppVolume.gain() < 0.01f)
    }

    @Test fun 写入越界值仍可静音且不超过满格() {
        AppVolume.setPercent(-10)
        assertEquals(0f, AppVolume.gain(), 0f)
        AppVolume.setPercent(200)
        assertEquals(1f, AppVolume.gain(), 0f)
    }

    @Test fun 所有播放器同步且回收页面不再收到回调() {
        AppVolume.setPercent(15)
        val longVideo = mutableListOf<Int>()
        val shortVideo = mutableListOf<Int>()
        val stopLong = AppVolume.observe { longVideo.add(it) }
        val stopShort = AppVolume.observe { shortVideo.add(it) }
        AppVolume.setPercent(2)
        stopShort()
        AppVolume.setPercent(0)
        stopLong()
        assertEquals(listOf(15, 2, 0), longVideo)
        assertEquals(listOf(15, 2), shortVideo)
        val recreated = mutableListOf<Int>()
        val stopRecreated = AppVolume.observe { recreated.add(it) }
        assertEquals(listOf(0), recreated)
        stopRecreated()
    }
}
