package com.RobinNotBad.BiliClient.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log10

/**
 * 「应用独立音量」纯逻辑：只测百分比与采样级增益的换算、步进和边界钳制，
 * 不把 Android/ijk 桩当作实际播放测试（真机听感仍要装机验证）。
 */
class PlayerVolumePolicyTest {

    private val delta = 1e-6f

    @Test
    fun 默认增益是满格一百且键名稳定() {
        assertEquals(100, PlayerVolumePolicy.DEFAULT_PERCENT)
        assertEquals("player_volume_gain_percent", PlayerVolumePolicy.KEY_GAIN_PERCENT)
    }

    @Test
    fun 零与一百分别对应静音和不放大() {
        assertEquals(0f, PlayerVolumePolicy.percentToGain(0), delta)
        assertEquals(1f, PlayerVolumePolicy.percentToGain(100), delta)
    }

    @Test
    fun 低音量比旧版最小非零档再降低二十分贝() {
        assertEquals(0.001f, PlayerVolumePolicy.percentToGain(1), delta)
        assertEquals(0.01f, PlayerVolumePolicy.percentToGain(34), delta)
        assertEquals(0.1f, PlayerVolumePolicy.percentToGain(67), delta)
    }

    @Test
    fun 每个非静音档位都严格递增且不放大() {
        for (percent in 1..100) {
            val gain = PlayerVolumePolicy.percentToGain(percent)
            assertTrue(gain > PlayerVolumePolicy.percentToGain(percent - 1))
            assertTrue(gain <= 1f)
        }
    }

    @Test
    fun 每一档约零点六分贝() {
        // -60 dB 摊在 99 档上：每档 20·log10(gain(99)/gain(98)) = 60/99 ≈ 0.606 dB。
        // 旧线性曲线 1% 只有 0.45 dB，手表小扬声器上听不出，按键看着像坏的（#326）。
        val db = 20f * log10(
            PlayerVolumePolicy.percentToGain(99) / PlayerVolumePolicy.percentToGain(98)
        )
        assertEquals(60f / 99f, db, 1e-3f)
        assertTrue("每档要大于 0.5 dB 才听得出（实际 $db dB）", db > 0.5f)
    }

    @Test
    fun 增益与百分比互为反函数() {
        // 反向换算要能还原每一个档位，否则回显滑条会「点一下跳两格」
        for (percent in 1..PlayerVolumePolicy.MAX_PERCENT) {
            assertEquals(
                "percent=$percent",
                percent,
                PlayerVolumePolicy.gainToPercent(PlayerVolumePolicy.percentToGain(percent))
            )
        }
    }

    @Test
    fun 旧线性存档迁移到新曲线时不更响() {
        // 旧线性 40%（-8 dB）在新曲线上要到 86% 才是同一响度；按线性直读会算响 6 dB。
        assertEquals(86, PlayerVolumePolicy.fromLegacyPercent(40))
        assertEquals(90, PlayerVolumePolicy.fromLegacyPercent(50))
        assertEquals(34, PlayerVolumePolicy.fromLegacyPercent(1))
        assertEquals(100, PlayerVolumePolicy.fromLegacyPercent(100))
        assertEquals(0, PlayerVolumePolicy.fromLegacyPercent(0))
        for (legacy in 1..100) {
            val actualGain = PlayerVolumePolicy.percentToGain(
                PlayerVolumePolicy.fromLegacyPercent(legacy)
            )
            assertTrue("迁移放大了旧档位 $legacy", actualGain <= legacy / 100f)
            assertTrue("迁移衰减超过一档 $legacy", actualGain >= legacy / 100f * 0.93f)
        }
    }

    @Test
    fun 上游二十四分贝曲线存档迁移后响度不增() {
        // 上游 #326 把线性曲线改成 24 dB 曲线并写了版本戳 2。切到本分支时若按线性迁移，
        // 40% 会被当成 -8 dB（实际是 -14.4 dB），升级后就会突然变响。
        assertEquals(76, PlayerVolumePolicy.fromLegacyDbCurvePercent(40))
        assertEquals(80, PlayerVolumePolicy.fromLegacyDbCurvePercent(50))
        assertEquals(100, PlayerVolumePolicy.fromLegacyDbCurvePercent(100))
        assertEquals(0, PlayerVolumePolicy.fromLegacyDbCurvePercent(0))
        for (legacy in 1..100) {
            val oldGain = Math.pow(10.0, -24.0 * (100 - legacy) / 100 / 20.0).toFloat()
            val actualGain = PlayerVolumePolicy.percentToGain(
                PlayerVolumePolicy.fromLegacyDbCurvePercent(legacy)
            )
            assertTrue("迁移放大了上游档位 $legacy", actualGain <= oldGain + 1e-6f)
            assertTrue("迁移衰减过大 $legacy", actualGain >= oldGain * 0.92f)
        }
    }

    @Test
    fun 越界百分比在读取侧被钳制() {
        assertEquals(0, PlayerVolumePolicy.sanitize(-1))
        assertEquals(0, PlayerVolumePolicy.sanitize(-999))
        assertEquals(100, PlayerVolumePolicy.sanitize(101))
        assertEquals(100, PlayerVolumePolicy.sanitize(999))
        assertEquals(50, PlayerVolumePolicy.sanitize(50))
    }

    @Test
    fun 越界百分比换算增益时同样被钳制() {
        assertEquals(0f, PlayerVolumePolicy.percentToGain(-20), delta)
        assertEquals(1f, PlayerVolumePolicy.percentToGain(300), delta)
    }

    @Test
    fun 增益反向换算向下取整() {
        assertEquals(0, PlayerVolumePolicy.gainToPercent(0f))
        // 0.42 ≈ -7.5 dB → 87%；0.5 正好 -6.03 dB → 90%
        assertEquals(87, PlayerVolumePolicy.gainToPercent(0.42f))
        assertEquals(20, PlayerVolumePolicy.gainToPercent(0.004f))
        assertEquals(90, PlayerVolumePolicy.gainToPercent(0.5f))
        assertEquals(100, PlayerVolumePolicy.gainToPercent(1f))
    }

    @Test
    fun 越界增益反向换算被钳制而不是绕回() {
        assertEquals(0, PlayerVolumePolicy.gainToPercent(-1f))
        assertEquals(100, PlayerVolumePolicy.gainToPercent(2f))
    }

    @Test
    fun 非数字增益不恢复成满格() {
        assertEquals(0, PlayerVolumePolicy.gainToPercent(Float.NaN))
    }

    @Test
    fun 步进会在上下界停住() {
        assertEquals(0, PlayerVolumePolicy.step(0, -1))
        assertEquals(100, PlayerVolumePolicy.step(100, 1))
        assertEquals(100, PlayerVolumePolicy.step(99, 1))
        assertEquals(0, PlayerVolumePolicy.step(1, -1))
    }

    @Test
    fun 步进逐档加减() {
        assertEquals(51, PlayerVolumePolicy.step(50, 1))
        assertEquals(49, PlayerVolumePolicy.step(50, -1))
        assertEquals(1, PlayerVolumePolicy.step(0, 1))
        assertEquals(51, PlayerVolumePolicy.step(50, 1, PlayerVolumePolicy.FINE_STEP_PERCENT))
        assertEquals(49, PlayerVolumePolicy.step(50, -1, PlayerVolumePolicy.FINE_STEP_PERCENT))
    }

    @Test
    fun 零或负数步长退化成最小步长() {
        assertEquals(51, PlayerVolumePolicy.step(50, 1, 0))
        assertEquals(51, PlayerVolumePolicy.step(50, 1, -5))
        assertEquals(49, PlayerVolumePolicy.step(50, -1, 0))
    }

    @Test
    fun 过大步长不会绕圈而是贴边() {
        assertEquals(100, PlayerVolumePolicy.step(95, 1, 1000))
        assertEquals(0, PlayerVolumePolicy.step(5, -1, 1000))
    }

    @Test
    fun 方向为零时不动() {
        assertEquals(50, PlayerVolumePolicy.step(50, 0))
    }

    @Test
    fun 只有零个百分点算静音() {
        assertTrue(PlayerVolumePolicy.isMuted(0))
        assertFalse(PlayerVolumePolicy.isMuted(1))
        assertFalse(PlayerVolumePolicy.isMuted(100))
    }

    @Test
    fun 双声道增益一致() {
        val pair = PlayerVolumePolicy.gainPair(30)
        assertEquals(PlayerVolumePolicy.percentToGain(30), pair.first, delta)
        assertEquals(pair.first, pair.second, delta)
    }

    @Test
    fun 系统音量步进按一档加减并在两端停住() {
        assertEquals(6, PlayerVolumePolicy.stepStream(5, 15, 1))
        assertEquals(4, PlayerVolumePolicy.stepStream(5, 15, -1))
        // 到顶再按 + 不绕回 0：手表系统音量只有十几档，绕回等于「按一下静音」
        assertEquals(15, PlayerVolumePolicy.stepStream(15, 15, 1))
        assertEquals(0, PlayerVolumePolicy.stepStream(0, 15, -1))
    }

    @Test
    fun 系统音量步进方向为零时原样返回且不越界() {
        assertEquals(5, PlayerVolumePolicy.stepStream(5, 15, 0))
        assertEquals(15, PlayerVolumePolicy.stepStream(99, 15, 0))
    }

    @Test
    fun 系统音量上限非法时按零处理() {
        // 个别设备的 STREAM_MUSIC 会返回 0，调用方据此跳过，不能算出负数档位
        assertEquals(0, PlayerVolumePolicy.stepStream(3, 0, 1))
        assertEquals(0, PlayerVolumePolicy.stepStream(3, -1, -1))
    }

    @Test
    fun 系统音量档位换算成百分比用于回显() {
        assertEquals(0, PlayerVolumePolicy.streamPercent(0, 15))
        assertEquals(100, PlayerVolumePolicy.streamPercent(15, 15))
        assertEquals(33, PlayerVolumePolicy.streamPercent(5, 15))
        // 上限非法时不显示「0/0」算出的垃圾值，直接按 0% 回显
        assertEquals(0, PlayerVolumePolicy.streamPercent(3, 0))
    }

    @Test
    fun 系统音量被吞时补偿从用户看到的百分比起算() {
        // 手表系统音量 15 档、读到 13 档 → 界面显示 87%，补偿也必须从 87% 起算（控制台 #373）：
        // 从 App 增益存档（比如 30%）起算会一下跳到 40%，用户看到的 87% 与听到的响度对不上
        assertEquals(87, PlayerVolumePolicy.blockedFallbackBase(13, 15, 30))
        assertEquals(100, PlayerVolumePolicy.blockedFallbackBase(15, 15, 30))
        // 起算点算出来后再走一档，结果落在相邻档位，不会越过满格
        assertEquals(
            88,
            PlayerVolumePolicy.step(
                PlayerVolumePolicy.blockedFallbackBase(13, 15, 30),
                1,
                PlayerVolumePolicy.COARSE_STEP_PERCENT
            )
        )
    }

    @Test
    fun 系统音量被吞且档位不可用时退回存档增益() {
        // 上限非法：没有可换算的档位，只能退回用户存档的 App 增益
        assertEquals(30, PlayerVolumePolicy.blockedFallbackBase(3, 0, 30))
        // 系统那头已经是 0：改 App 增益也发不出声，起算点回到存档值，不去算 0%
        assertEquals(30, PlayerVolumePolicy.blockedFallbackBase(0, 15, 30))
        // 存档本身越界（被手改过的脏数据）照样钳到 0~100
        assertEquals(100, PlayerVolumePolicy.blockedFallbackBase(0, 15, 999))
        assertEquals(0, PlayerVolumePolicy.blockedFallbackBase(0, 15, -5))
    }
}
