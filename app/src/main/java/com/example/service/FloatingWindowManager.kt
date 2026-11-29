package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.DspRepository
import com.example.model.DspPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingWindowManager(
    private val context: Context,
    private val onCloseRequested: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var uiScope: CoroutineScope? = null
    private var isCollapsed = false
    private var isUpdatingSeekBarsFromState = false

    val isShowing: Boolean
        get() = rootView != null

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    fun show(): Boolean {
        if (rootView != null) return true
        if (!Settings.canDrawOverlays(context)) return false

        val inflated = LayoutInflater.from(context).inflate(R.layout.floating_mixer_overlay, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 180
        }

        val collapsedPill = inflated.findViewById<LinearLayout>(R.id.collapsedPill)
        val expandedContainer = inflated.findViewById<LinearLayout>(R.id.expandedContainer)
        val floatingHeader = inflated.findViewById<LinearLayout>(R.id.floatingHeader)
        val tvLiveStatus = inflated.findViewById<TextView>(R.id.tvLiveStatus)
        val btnBypass = inflated.findViewById<Button>(R.id.btnBypass)
        val btnCollapse = inflated.findViewById<ImageButton>(R.id.btnCollapse)
        val btnClose = inflated.findViewById<ImageButton>(R.id.btnClose)

        val progressMeterL = inflated.findViewById<ProgressBar>(R.id.progressMeterL)
        val progressMeterR = inflated.findViewById<ProgressBar>(R.id.progressMeterR)

        val btnPresetPop = inflated.findViewById<Button>(R.id.btnPresetPop)
        val btnPresetDangdut = inflated.findViewById<Button>(R.id.btnPresetDangdut)
        val btnPresetMc = inflated.findViewById<Button>(R.id.btnPresetMc)

        val seekMasterGain = inflated.findViewById<SeekBar>(R.id.seekMasterGain)
        val tvGainVal = inflated.findViewById<TextView>(R.id.tvGainVal)
        val seekReverb = inflated.findViewById<SeekBar>(R.id.seekReverb)
        val tvReverbVal = inflated.findViewById<TextView>(R.id.tvReverbVal)

        val tvLyricsCurrent = inflated.findViewById<TextView>(R.id.tvLyricsCurrent)
        val tvLyricsNext = inflated.findViewById<TextView>(R.id.tvLyricsNext)
        val btnLyricPrev = inflated.findViewById<ImageButton>(R.id.btnLyricPrev)
        val btnLyricPlayPause = inflated.findViewById<ImageButton>(R.id.btnLyricPlayPause)
        val btnLyricNext = inflated.findViewById<ImageButton>(R.id.btnLyricNext)

        attachDragListener(floatingHeader, params, inflated, onTap = null)
        attachDragListener(collapsedPill, params, inflated) {
            isCollapsed = false
            collapsedPill.visibility = View.GONE
            expandedContainer.visibility = View.VISIBLE
        }

        btnCollapse.setOnClickListener {
            isCollapsed = true
            expandedContainer.visibility = View.GONE
            collapsedPill.visibility = View.VISIBLE
        }

        btnClose.setOnClickListener {
            hide()
            onCloseRequested()
        }

        btnBypass.setOnClickListener { DspRepository.toggleBypass() }

        btnPresetPop.setOnClickListener { DspRepository.applyPreset(DspPreset.POP_BALLAD) }
        btnPresetDangdut.setOnClickListener { DspRepository.applyPreset(DspPreset.DANGDUT_KOPLO) }
        btnPresetMc.setOnClickListener { DspRepository.applyPreset(DspPreset.MC_TALK) }

        seekMasterGain.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || isUpdatingSeekBarsFromState) return
                val gain = progress / 100f
                val current = DspRepository.parameters.value
                DspRepository.updateParameters(
                    current.copy(masterGain = gain, activePreset = DspPreset.CUSTOM)
                )
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        seekReverb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || isUpdatingSeekBarsFromState) return
                val mix = progress / 100f
                val current = DspRepository.parameters.value
                DspRepository.updateParameters(
                    current.copy(reverbMix = mix, activePreset = DspPreset.CUSTOM)
                )
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        btnLyricPrev.setOnClickListener { DspRepository.previousLyricLine() }
        btnLyricPlayPause.setOnClickListener { DspRepository.toggleLyricsPlayPause() }
        btnLyricNext.setOnClickListener { DspRepository.nextLyricLine() }

        windowManager.addView(inflated, params)
        rootView = inflated
        layoutParams = params

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        uiScope = scope

        scope.launch {
            DspRepository.parameters.collectLatest { dsp ->
                isUpdatingSeekBarsFromState = true
                seekMasterGain.progress = (dsp.masterGain * 100f).roundToInt().coerceIn(0, 200)
                tvGainVal.text = "${(dsp.masterGain * 100f).roundToInt()}%"

                val revPct = (dsp.reverbMix * 100f).roundToInt().coerceIn(0, 40)
                seekReverb.progress = revPct
                tvReverbVal.text = "$revPct%"

                btnPresetPop.isSelected = dsp.activePreset == DspPreset.POP_BALLAD
                btnPresetDangdut.isSelected = dsp.activePreset == DspPreset.DANGDUT_KOPLO
                btnPresetMc.isSelected = dsp.activePreset == DspPreset.MC_TALK

                btnBypass.isSelected = dsp.bypass
                tvLiveStatus.text = if (dsp.bypass) {
                    context.getString(R.string.floating_status_bypass)
                } else {
                    context.getString(R.string.floating_status_live)
                }
                val statusColor = if (dsp.bypass) {
                    ContextCompat.getColor(context, R.color.studio_amber)
                } else {
                    ContextCompat.getColor(context, R.color.studio_emerald)
                }
                tvLiveStatus.setTextColor(statusColor)
                isUpdatingSeekBarsFromState = false
            }
        }

        scope.launch {
            DspRepository.metrics.collectLatest { m ->
                progressMeterL.progress = (m.leftPeak * 100f).roundToInt().coerceIn(0, 100)
                progressMeterR.progress = (m.rightPeak * 100f).roundToInt().coerceIn(0, 100)
            }
        }

        scope.launch {
            DspRepository.lyrics.collectLatest { lyrics ->
                if (lyrics.lines.isEmpty()) {
                    tvLyricsCurrent.text = context.getString(R.string.floating_lyrics_empty)
                    tvLyricsNext.text = ""
                } else {
                    tvLyricsCurrent.text = lyrics.currentLineText
                    tvLyricsNext.text = lyrics.nextLineText
                }
                val iconRes = if (lyrics.isPlaying) {
                    android.R.drawable.ic_media_pause
                } else {
                    android.R.drawable.ic_media_play
                }
                btnLyricPlayPause.setImageResource(iconRes)
            }
        }

        DspRepository.setFloatingVisible(true)
        return true
    }

    fun hide() {
        uiScope?.cancel()
        uiScope = null
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        layoutParams = null
        DspRepository.setFloatingVisible(false)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(
        target: View,
        params: WindowManager.LayoutParams,
        container: View,
        onTap: (() -> Unit)?
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        target.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).roundToInt()
                    val dy = (event.rawY - initialTouchY).roundToInt()
                    if (abs(dx) > 6 || abs(dy) > 6) {
                        moved = true
                    }
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTap?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
    }
}
