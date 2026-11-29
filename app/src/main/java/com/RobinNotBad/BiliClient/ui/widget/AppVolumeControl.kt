package com.RobinNotBad.BiliClient.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.player.AppVolume

/** 小屏竖向排列，使用基础 SeekBar，兼容 Android 5.0/5.1。 */
class AppVolumeControl @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
    private val slider: SeekBar
    private val value: TextView
    private var unsubscribe: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        View.inflate(context, R.layout.view_app_volume, this)
        slider = findViewById(R.id.app_volume_slider)
        value = findViewById(R.id.app_volume_value)
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) AppVolume.setPercent(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
        findViewById<View>(R.id.app_volume_down).setOnClickListener { AppVolume.step(-1) }
        findViewById<View>(R.id.app_volume_up).setOnClickListener { AppVolume.step(1) }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unsubscribe = AppVolume.observe { percent ->
            slider.progress = percent
            value.text = context.getString(R.string.text_app_volume_percent, percent)
        }
    }

    override fun onDetachedFromWindow() {
        unsubscribe?.invoke()
        unsubscribe = null
        super.onDetachedFromWindow()
    }
}
