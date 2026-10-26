package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatSeekBar
import com.RobinNotBad.BiliClient.ui.appearance.ColorScheme
import kotlin.math.min
import kotlin.math.pow

class HighEnergyProgressBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : AppCompatSeekBar(context, attrs, defStyleAttr) {

    private var highEnergyData: FloatArray? = null
    private var linePaint: Paint
    private var fillPaint: Paint
    private var stepSec = 10
    private var showHighEnergy = true

    /** 赞助片段在进度条上的标记区间（毫秒，闭区间）。null 表示没有标记。 */
    private var sponsorSegments: List<LongRange>? = null
    private var sponsorPaint: Paint

    init {
        // 高能进度条此前写死旧版 B站粉（#FB7299），切主题不跟着变；
        // 这里取当前主题主色，并保持原来的不透明度（线条 A8=66%、填充 33=20%）
        val accent = ColorScheme.PRIMARY
        val accentRgb = accent and 0x00FFFFFF

        linePaint = Paint()
        linePaint.isAntiAlias = true
        linePaint.color = 0xA8000000.toInt() or accentRgb
        linePaint.style = Paint.Style.STROKE
        linePaint.strokeWidth = 2f * context.resources.displayMetrics.density
        linePaint.strokeCap = Paint.Cap.ROUND
        linePaint.strokeJoin = Paint.Join.ROUND

        fillPaint = Paint()
        fillPaint.isAntiAlias = true
        fillPaint.color = 0x33000000 or accentRgb
        fillPaint.style = Paint.Style.FILL

        // 赞助片段用固定琥珀色，不跟主题走：它要表达「这一段是广告」，
        // 必须和主题主色画的高能波形、以及进度条自身的已播颜色一眼分得开。
        // 90% 不透明，压在轨道上仍能看见底下的进度边界。
        sponsorPaint = Paint()
        sponsorPaint.isAntiAlias = true
        sponsorPaint.color = 0xE6FFB300.toInt()
        sponsorPaint.style = Paint.Style.FILL
    }

    fun setHighEnergyData(data: FloatArray?, stepSec: Int) {
        this.highEnergyData = data
        this.stepSec = stepSec
        invalidate()
    }

    fun setShowHighEnergy(show: Boolean) {
        this.showHighEnergy = show
        invalidate()
    }

    fun clearHighEnergyData() {
        this.highEnergyData = null
        invalidate()
    }

    /**
     * 设置赞助片段的标记区间（毫秒，闭区间）。
     *
     * 只接受区间本身，不依赖播放页的数据类：[com.RobinNotBad.BiliClient.player.SponsorBlockSkip.Segment]
     * 属于播放逻辑，控件不该反过来依赖它。传 null 或空表等于清空。
     */
    fun setSponsorSegments(segments: List<LongRange>?) {
        this.sponsorSegments = segments
        invalidate()
    }

    fun clearSponsorSegments() {
        if (sponsorSegments == null) return
        sponsorSegments = null
        invalidate()
    }

    @Synchronized
    override fun onDraw(canvas: Canvas) {
        if (showHighEnergy && highEnergyData != null && highEnergyData!!.isNotEmpty()) {
            drawHighEnergy(canvas)
        }

        super.onDraw(canvas)

        // 放在 super 之后：这一段的轨道与已播颜色都要被琥珀色替换掉，
        // 用户扫一眼进度条就知道广告在哪一段。
        drawSponsorMarks(canvas)
    }

    /** 把每个赞助区间换算成 x 坐标，只染轨道那一条，不动整块背景。 */
    private fun drawSponsorMarks(canvas: Canvas) {
        val segments = sponsorSegments ?: return
        if (segments.isEmpty()) return
        val maxValue = max
        if (maxValue <= 0) return
        val usableWidth = width - paddingLeft - paddingRight
        if (usableWidth <= 0) return

        // 轨道高度取进度条 drawable 的固有高度；LayerDrawable 常返回 -1，回退到 4dp。
        val trackHeight = progressDrawable?.intrinsicHeight?.takeIf { it > 0 }?.toFloat()
            ?: (4f * resources.displayMetrics.density)
        val centerY = height / 2f
        val top = centerY - trackHeight / 2f
        val bottom = centerY + trackHeight / 2f
        val startX = paddingLeft.toFloat()

        for (range in segments) {
            val from = range.first.coerceIn(0L, maxValue.toLong())
            val to = range.last.coerceIn(0L, maxValue.toLong())
            if (to <= from) continue
            val left = startX + from.toFloat() / maxValue * usableWidth
            val right = startX + to.toFloat() / maxValue * usableWidth
            canvas.drawRect(left, top, right, bottom, sponsorPaint)
        }
    }

    private fun drawHighEnergy(canvas: Canvas) {
        val data = highEnergyData ?: return
        val width = width - paddingLeft - paddingRight
        val height = height - paddingTop - paddingBottom
        val max = max

        if (max <= 0 || width <= 0 || height <= 0) {
            return
        }

        var maxValue = 0f
        for (value in data) {
            if (value > maxValue) {
                maxValue = value
            }
        }

        if (maxValue <= 0) {
            return
        }

        val startX = paddingLeft.toFloat()
        val baselineY = (paddingTop + height).toFloat()
        val maxWaveHeight = height * 0.8f

        val linePath = Path()
        val fillPath = Path()
        var pathStarted = false

        for (i in data.indices) {
            val time = i * stepSec * 1000
            if (time > max)
                break

            val x = startX + time.toFloat() / max * width

            var density = data[i] / maxValue
            density = density.toDouble().pow(0.7).toFloat()
            val y = baselineY - maxWaveHeight * density

            if (!pathStarted) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, baselineY)
                fillPath.lineTo(x, y)
                pathStarted = true
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }

        if (pathStarted) {
            val lastIndex = min(data.size - 1, (max / (stepSec * 1000f)).toInt())
            val lastX = startX + min(lastIndex * stepSec * 1000, max).toFloat() / max * width
            fillPath.lineTo(lastX, baselineY)
            fillPath.close()

            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(linePath, linePaint)
        }
    }
}