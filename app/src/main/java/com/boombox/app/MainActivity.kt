package com.boombox.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var audioManager: AudioManager
    private lateinit var powerBtn: TextView
    private lateinit var statusBadge: TextView
    private lateinit var gainLabel: TextView
    private lateinit var gainSeek: SeekBar
    private lateinit var wideLabel: TextView
    private lateinit var wideSeek: SeekBar
    private lateinit var volLabel: TextView
    private lateinit var volSeek: SeekBar
    private lateinit var autoBootSwitch: Switch

    private val presetChips = mutableListOf<TextView>()
    private val modeChips = mutableListOf<TextView>()

    private val syncReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BoomSoundService.ACTION_STATE_CHANGED -> refreshUi()
                "android.media.VOLUME_CHANGED_ACTION" -> refreshVolumeSlider()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        window.statusBarColor = Color.parseColor("#0B0D14")
        window.navigationBarColor = Color.parseColor("#0B0D14")

        requestNotifPermissionIfNeeded()
        buildUi()
        refreshUi()
        refreshVolumeSlider()

        if (BoomPrefs.isEnabled(this) && !BoomSoundService.isRunning) {
            BoomSoundService.startOrUpdate(this)
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(BoomSoundService.ACTION_STATE_CHANGED)
            addAction("android.media.VOLUME_CHANGED_ACTION")
        }
        ContextCompat.registerReceiver(this, syncReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        refreshUi()
        refreshVolumeSlider()
    }

    override fun onStop() {
        runCatching { unregisterReceiver(syncReceiver) }
        super.onStop()
    }

    private fun requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B0D14"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(24))
        }

        // Header
        val title = TextView(this).apply {
            text = "BOOMBOX"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
        }
        val subtitle = TextView(this).apply {
            text = "Bộ xử lý BoomSound DSP toàn hệ thống"
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f)
            setPadding(0, dp(2), 0, dp(14))
        }
        root.addView(title)
        root.addView(subtitle)

        // Card công tắc chính
        val powerCard = makeCard().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(18), dp(16), dp(16))
        }

        powerBtn = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(20), dp(15), dp(20), dp(15))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                BoomSoundService.toggle(this@MainActivity)
                refreshUi()
            }
        }

        statusBadge = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f)
            setPadding(0, dp(10), 0, 0)
        }

        powerCard.addView(powerBtn)
        powerCard.addView(statusBadge)
        root.addView(powerCard)

        // Card cấu hình chất âm (Presets)
        val presetCard = makeCard()
        presetCard.addView(sectionTitle("CHẾ ĐỘ ÂM THANH"))

        val row1 = makeChipRow()
        val row2 = makeChipRow().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(8)
        }
        BoomPrefs.PRESET_NAMES.forEachIndexed { idx, label ->
            val chip = makeChip(label) {
                BoomPrefs.setPreset(this, idx)
                applyLiveChange()
            }
            presetChips.add(chip)
            if (idx < 2) row1.addView(chip) else row2.addView(chip)
        }
        presetCard.addView(row1)
        presetCard.addView(row2)
        root.addView(presetCard)

        // Card tinh chỉnh DSP
        val tuneCard = makeCard()
        tuneCard.addView(sectionTitle("TINH CHỈNH CHI TIẾT"))

        gainLabel = sliderHeader("Độ lực & khuếch đại (Pre-gain): +3.5 dB")
        gainSeek = SeekBar(this).apply {
            max = 100
            progress = BoomPrefs.getPreGainTenths(this@MainActivity)
            setOnSeekBarChangeListener(simpleSeekListener { p ->
                BoomPrefs.setPreGainTenths(this@MainActivity, p)
                gainLabel.text = "Độ lực & khuếch đại (Pre-gain): +${String.format("%.1f", p / 10f)} dB"
                applyLiveChange()
            })
        }

        wideLabel = sliderHeader("Mở rộng âm trường (Spatial): 55%")
        wideSeek = SeekBar(this).apply {
            max = 100
            progress = BoomPrefs.getWidening(this@MainActivity)
            setOnSeekBarChangeListener(simpleSeekListener { p ->
                BoomPrefs.setWidening(this@MainActivity, p)
                wideLabel.text = "Mở rộng âm trường (Spatial): $p%"
                applyLiveChange()
            })
        }

        volLabel = sliderHeader("Âm lượng Media")
        volSeek = SeekBar(this).apply {
            max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            setOnSeekBarChangeListener(simpleSeekListener { p ->
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0)
                val pct = if (max > 0) (p * 100) / max else 0
                volLabel.text = "Âm lượng Media: $pct% ($p/$max)"
            })
        }

        tuneCard.addView(gainLabel)
        tuneCard.addView(gainSeek)
        tuneCard.addView(spacer(10))
        tuneCard.addView(wideLabel)
        tuneCard.addView(wideSeek)
        tuneCard.addView(spacer(10))
        tuneCard.addView(volLabel)
        tuneCard.addView(volSeek)
        root.addView(tuneCard)

        // Card đầu ra Loa / Tai nghe & Khởi động
        val outCard = makeCard()
        outCard.addView(sectionTitle("CẤU HÌNH ĐẦU RA"))

        val modeRow = makeChipRow()
        val modes = listOf("Tự động", "Ép Loa ngoài", "Ép Tai nghe")
        modes.forEachIndexed { idx, label ->
            val chip = makeChip(label) {
                BoomPrefs.setOutputMode(this, idx)
                applyLiveChange()
            }
            modeChips.add(chip)
            modeRow.addView(chip)
        }
        outCard.addView(modeRow)

        val bootRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, dp(2))
        }
        val bootText = TextView(this).apply {
            text = "Tự bật BoomSound khi khởi động lại máy"
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        autoBootSwitch = Switch(this).apply {
            isChecked = BoomPrefs.isAutoBoot(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                BoomPrefs.setAutoBoot(this@MainActivity, checked)
            }
        }
        bootRow.addView(bootText)
        bootRow.addView(autoBootSwitch)
        outCard.addView(bootRow)
        root.addView(outCard)

        // Mẹo sử dụng gọn
        val tip = TextView(this).apply {
            text = "• Kéo thanh thông báo → bấm Sửa (✏️) để ghim ô 'BoomSound' bật/tắt 1 chạm.\n" +
                "• Nếu trên máy đang bật AudioFX hoặc ViPER4Android, hãy tắt trước để tránh chồng hiệu ứng gây rè tiếng."
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(4), dp(4), dp(4), dp(8))
        }
        root.addView(tip)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun applyLiveChange() {
        refreshUi()
        if (BoomPrefs.isEnabled(this)) {
            BoomSoundService.startOrUpdate(this)
        }
    }

    private fun refreshUi() {
        val enabled = BoomPrefs.isEnabled(this)
        val preset = BoomPrefs.getPreset(this)
        val mode = BoomPrefs.getOutputMode(this)
        val preGain = BoomPrefs.getPreGainTenths(this)
        val wide = BoomPrefs.getWidening(this)

        if (enabled) {
            powerBtn.text = "🔊  BOOMSOUND: ĐANG BẬT"
            powerBtn.background = rounded("#0891B2", "#38BDF8", 14)
        } else {
            powerBtn.text = "🔇  BOOMSOUND: ĐANG TẮT"
            powerBtn.background = rounded("#1E2433", "#334155", 14)
        }

        statusBadge.text = if (enabled) BoomSoundService.currentStatus else "Bấm nút trên để kích hoạt âm thanh toàn hệ thống"
        statusBadge.setTextColor(
            if (enabled) Color.parseColor("#38BDF8") else Color.parseColor("#94A3B8")
        )

        presetChips.forEachIndexed { idx, tv ->
            val selected = idx == preset
            tv.background = rounded(
                if (selected) "#1D4ED8" else "#161B26",
                if (selected) "#60A5FA" else "#2B3447",
                10
            )
            tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#CBD5E1"))
        }

        modeChips.forEachIndexed { idx, tv ->
            val selected = idx == mode
            tv.background = rounded(
                if (selected) "#BE123C" else "#161B26",
                if (selected) "#FB7185" else "#2B3447",
                10
            )
            tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#CBD5E1"))
        }

        gainLabel.text = "Độ lực & khuếch đại (Pre-gain): +${String.format("%.1f", preGain / 10f)} dB"
        if (gainSeek.progress != preGain) gainSeek.progress = preGain

        wideLabel.text = "Mở rộng âm trường (Spatial): $wide%"
        if (wideSeek.progress != wide) wideSeek.progress = wide
    }

    private fun refreshVolumeSlider() {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volSeek.max = max
        if (volSeek.progress != cur) volSeek.progress = cur
        val pct = if (max > 0) (cur * 100) / max else 0
        volLabel.text = "Âm lượng Media: $pct% ($cur/$max)"
    }

    private fun makeCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = rounded("#131722", "#1F2937", 14)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
    }

    private fun sectionTitle(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setPadding(0, 0, 0, dp(10))
        }
    }

    private fun sliderHeader(text: String): TextView {
        return TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(4))
        }
    }

    private fun makeChipRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun makeChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            maxLines = 1
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(10), dp(6), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply { setMargins(dp(3), 0, dp(3), 0) }
            setOnClickListener { onClick() }
        }
    }

    private fun spacer(heightDp: Int): View {
        return View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(heightDp))
        }
    }

    private fun rounded(fillHex: String, strokeHex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun simpleSeekListener(onChanged: (Int) -> Unit): SeekBar.OnSeekBarChangeListener {
        return object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) onChanged(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
// END MainActivity
