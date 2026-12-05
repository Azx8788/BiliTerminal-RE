package com.RobinNotBad.BiliClient.player

import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 应用独立音量：0 是静音，1~100 按 -60~0 dB 映射到播放器增益。
 *
 * 为什么需要它：手表的系统媒体音量通常只有很少几档（`AudioManager.getStreamMaxVolume` 返回值很小），
 * 只靠 `setStreamVolume` 一档一档加减，会出现「20% 直接跳到 33%」的手感，调不出 30% 这种需求；
 * 只调用播放器 `setVolume(left, right)`，不修改系统媒体音量；Android 5 及更早的支持版本均可用。
 * 百分比表示滑条位置，不是采样幅度百分比。低音量区提供更多可调档位。
 *
 * 这里只放纯计算与边界钳制，不碰 Android API，方便直接在 JVM 上单测（见 `PlayerVolumePolicyTest`）。
 */
object PlayerVolumePolicy {

    /** 旧版线性增益键，只用于迁移，不再写入（新存档见 `AppVolume`）。 */
    const val KEY_GAIN_PERCENT = "player_volume_gain_percent"

    /** 上游 24 dB 曲线写下的版本戳；读旧存档时用来区分「线性」与「24 dB」两套口径。 */
    const val KEY_LEGACY_CURVE_VERSION = "player_volume_gain_curve_version"

    /**
     * 默认增益：100%（满格）。
     *
     * 选 100 而不是 50 作为默认值，是为了让「没动过这个功能」的用户听感与改造前完全一致：
     * 增益 1.0 时 ijk 只做直通乘算，实际音量仍由系统媒体音量决定。
     */
    const val DEFAULT_PERCENT = 100

    /** 增益下限：0% 才是真静音（采样乘 0），不是把播放器暂停。 */
    const val MIN_PERCENT = 0

    /** 增益上限：100%，不放大，避免超过满刻度后削波失真。 */
    const val MAX_PERCENT = 100

    /** 滑条/细调时 1% 一档。 */
    const val FINE_STEP_PERCENT = 1

    /** 按钮也逐档调节，避免低音量设备从静音一步跳到较大音量。 */
    const val COARSE_STEP_PERCENT = 1

    /** 1% 档位对应的分贝跨度；1 → 10^(-3) = -60 dB。 */
    private const val DECADES = 3.0

    /** 滑条从 1 到 100 共 99 档。 */
    private const val STEP_SPAN = (MAX_PERCENT - 1).toDouble()

    /** 上游 24 dB 曲线的动态范围，仅用于迁移旧存档。 */
    private const val LEGACY_DYNAMIC_RANGE_DB = 24.0

    /** 把任意整数百分比钳到 [MIN_PERCENT]..[MAX_PERCENT]。 */
    fun clampPercent(percent: Int): Int = percent.coerceIn(MIN_PERCENT, MAX_PERCENT)

    /**
     * 读取存档时用：存档可能是旧版本写的负数、被手改过的 999，直接交给 `setVolume` 会静音或爆音，
     * 所以钳制放在读取侧（与 [PlayerDefaults.clampSubtitleSize] 同一套思路），不要信任落盘值。
     */
    fun sanitize(storedPercent: Int): Int = clampPercent(storedPercent)

    /** 1 → 0.001（-60 dB），100 → 1.0；0 单独处理为精确静音。 */
    fun percentToGain(percent: Int): Float {
        val value = clampPercent(percent)
        if (value == MIN_PERCENT) return 0f
        return 10.0.pow((value - MAX_PERCENT) * DECADES / STEP_SPAN).toFloat()
    }

    /**
     * 采样级增益 → 滑条档位，向下取整，迁移旧设置时绝不能增大输出。
     * 非法的 NaN 按静音处理，避免异常值把低音量恢复为满格。
     */
    fun gainToPercent(gain: Float): Int {
        if (gain.isNaN() || gain < percentToGain(1)) return 0
        if (gain >= 1f) return MAX_PERCENT
        // +1e-6 抵消 Float/Double 的末位误差：percentToGain(2) 反解回来必须还是 2，不能掉到 1。
        var percent = floor(MAX_PERCENT + log10(gain.toDouble()) * STEP_SPAN / DECADES + 1e-6)
            .toInt().coerceIn(1, MAX_PERCENT)
        // 浮点舍入不能让「向下取整」反而超过原增益。
        while (percent > 0 && percentToGain(percent) > gain) percent--
        return percent
    }

    /**
     * 旧线性曲线（`百分比/100`）→ 当前曲线的档位，保证不更响。
     *
     * 旧实现把百分比直接当采样幅度，1% 一档只有 0.45 dB，用户会以为按键没反应（#326）。
     * 迁移按响度换算后向下取整：宁可略轻一点，也不能让升级后的第一声突然变大。
     */
    fun fromLegacyPercent(percent: Int): Int = gainToPercent(clampPercent(percent) / 100f)

    /**
     * 上游 24 dB 曲线 → 当前 -60 dB 曲线，保持响度不增。
     *
     * 26.11.30 上游把线性曲线改成 24 dB 分贝曲线，并把版本戳写成 2。随后切到本分支的用户，
     * 存档里是 24 dB 口径的百分比；若按线性迁移会算响 6 dB 左右，所以必须先还原成增益再取档。
     */
    fun fromLegacyDbCurvePercent(percent: Int): Int {
        val legacy = clampPercent(percent)
        if (legacy == MIN_PERCENT) return MIN_PERCENT
        if (legacy == MAX_PERCENT) return MAX_PERCENT
        val gain = 10.0.pow(
            -LEGACY_DYNAMIC_RANGE_DB * (MAX_PERCENT - legacy) / MAX_PERCENT / 20.0
        ).toFloat()
        return gainToPercent(gain)
    }

    /** 步长钳制：0 或负数步长会退化成 [FINE_STEP_PERCENT]，避免「按了没反应」。 */
    fun coerceStep(step: Int): Int = step.coerceIn(FINE_STEP_PERCENT, MAX_PERCENT)

    /**
     * 按方向步进，并在边界处停住（不绕回对侧）。
     *
     * [direction] 大于 0 加、小于 0 减、等于 0 原样返回；[step] 走 [coerceStep]。
     */
    fun step(percent: Int, direction: Int, step: Int = COARSE_STEP_PERCENT): Int {
        val dir = when {
            direction > 0 -> 1
            direction < 0 -> -1
            else -> return clampPercent(percent)
        }
        return clampPercent(clampPercent(percent) + dir * coerceStep(step))
    }

    /** 只有 0% 才算静音。 */
    fun isMuted(percent: Int): Boolean = clampPercent(percent) == MIN_PERCENT

    /** 左右声道用同一个增益；返回 Pair 方便直接 `setVolume(pair.first, pair.second)`。 */
    fun gainPair(percent: Int): Pair<Float, Float> {
        val gain = percentToGain(percent)
        return gain to gain
    }

    /**
     * 系统媒体音量的档位步进（反馈 #191）。
     *
     * [current] 与 [max] 都来自 AudioManager 的 getStreamVolume / getStreamMaxVolume，
     * 方向语义与 [step] 一致：大于 0 加一档、小于 0 减一档、等于 0 原样返回。边界处停住，
     * 不绕回对侧——手表上系统音量常常只有十几档，绕回会变成「按到最大再按一下就静音」。
     *
     * [max] 非法（小于等于 0，个别设备的 STREAM_MUSIC 会返回 0）时按 0 处理，调用方据此跳过。
     */
    fun stepStream(current: Int, max: Int, direction: Int): Int {
        if (max <= 0) return 0
        val dir = when {
            direction > 0 -> 1
            direction < 0 -> -1
            else -> return current.coerceIn(0, max)
        }
        return (current + dir).coerceIn(0, max)
    }

    /** 系统媒体音量档位 → 百分比（0~100，四舍五入），只用于回显。 */
    fun streamPercent(current: Int, max: Int): Int {
        if (max <= 0) return MIN_PERCENT
        return clampPercent((current.toFloat() / max * MAX_PERCENT).roundToInt())
    }

    /**
     * 系统音量写入被 ROM 吞掉、改用 App 内增益补偿时，按「不叠加应用增益」的两层模式
     * 计算补偿的**起算百分比**（控制台 #373）。
     *
     * 用户按音量键时看到的是「系统档位换算出来的百分比」（[streamPercent] 的回显值），
     * 所以补偿必须从同一个数起算：从别处起算，用户看到的 87% 与听到的响度就对不上。
     *
     * 两个退化情形退回 [fallbackPercent]（存档里的 App 增益），它们都没有可换算的档位可依：
     * [maxStream] 非法（个别设备的 STREAM_MUSIC 返回 0）；[appliedStream] 为 0（系统那头已静音，
     * 这时改 App 增益也发不出声）。
     *
     * 注意：本分支的短视频系统音量模式**仍叠加应用独立音量**，所以页面上的补偿改从
     * `AppVolume.percent()` 起算，不走本函数；这里保留给以后切回「系统模式固定满格」时用。
     */
    fun blockedFallbackBase(appliedStream: Int, maxStream: Int, fallbackPercent: Int): Int {
        if (maxStream <= 0) return clampPercent(fallbackPercent)
        val shown = streamPercent(appliedStream, maxStream)
        return if (shown <= MIN_PERCENT) clampPercent(fallbackPercent) else shown
    }
}
