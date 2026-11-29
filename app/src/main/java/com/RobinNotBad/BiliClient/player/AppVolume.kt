package com.RobinNotBad.BiliClient.player

import android.content.SharedPreferences
import com.RobinNotBad.BiliClient.util.SettingsKeys
import com.RobinNotBad.BiliClient.util.SharedPreferencesUtil

/** 内置播放器共用的音量存档。仅使用 Android 5 已支持的 SharedPreferences 与播放器增益。 */
object AppVolume {
    fun percent(): Int {
        val prefs = SharedPreferencesUtil.getSharedPreferences() ?: return PlayerVolumePolicy.DEFAULT_PERCENT
        if (prefs.contains(SettingsKeys.APP_VOLUME_PERCENT)) {
            return PlayerVolumePolicy.sanitize(
                SharedPreferencesUtil.getInt(SettingsKeys.APP_VOLUME_PERCENT, 0)
            )
        }
        // 单独用新键标识曲线，升级时把旧线性幅度换算成不更响的档位，保留旧静音。
        val value = PlayerVolumePolicy.fromLegacyPercent(
            SharedPreferencesUtil.getInt(PlayerVolumePolicy.KEY_GAIN_PERCENT, PlayerVolumePolicy.DEFAULT_PERCENT)
        )
        setPercent(value)
        return value
    }

    fun gain(): Float = PlayerVolumePolicy.percentToGain(percent())

    fun setPercent(percent: Int) {
        SharedPreferencesUtil.putInt(SettingsKeys.APP_VOLUME_PERCENT, PlayerVolumePolicy.clampPercent(percent))
    }

    fun step(direction: Int): Int {
        val next = PlayerVolumePolicy.step(percent(), direction)
        setPercent(next)
        return next
    }

    /**
     * 订阅后立即同步，后续 SharedPreferences 在主线程通知。
     * 返回的取消函数必须在播放器释放或控件离开窗口时调用，也负责强引用监听器。
     */
    fun observe(onChange: (Int) -> Unit): () -> Unit {
        val initial = percent()
        val prefs = SharedPreferencesUtil.getSharedPreferences()
        var active = true
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (active && (key == null || key == SettingsKeys.APP_VOLUME_PERCENT)) onChange(percent())
        }
        prefs?.registerOnSharedPreferenceChangeListener(listener)
        onChange(initial)
        return {
            active = false
            prefs?.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
}
