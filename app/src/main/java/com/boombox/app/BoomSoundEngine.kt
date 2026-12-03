package com.boombox.app

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import kotlin.math.ln

object BoomPrefs {
    private const val FILE = "boombox_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PRESET = "preset"
    private const val KEY_PREGAIN = "pregain_tenths"
    private const val KEY_WIDENING = "widening"
    private const val KEY_OUTPUT_MODE = "output_mode"
    private const val KEY_AUTO_BOOT = "auto_boot"

    const val MODE_AUTO = 0
    const val MODE_SPEAKER = 1
    const val MODE_HEADPHONE = 2

    val PRESET_NAMES = arrayOf(
        "BoomSound Gốc",
        "Bass Đầm",
        "Vocal Sáng",
        "Phim & Game"
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_ENABLED, false)
    fun setEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_ENABLED, v).apply()

    fun getPreset(ctx: Context): Int = sp(ctx).getInt(KEY_PRESET, 0).coerceIn(0, 3)
    fun setPreset(ctx: Context, v: Int) = sp(ctx).edit().putInt(KEY_PRESET, v.coerceIn(0, 3)).apply()

    // 0..100 tương ứng 0.0 dB .. +10.0 dB
    fun getPreGainTenths(ctx: Context): Int = sp(ctx).getInt(KEY_PREGAIN, 35).coerceIn(0, 100)
    fun setPreGainTenths(ctx: Context, v: Int) = sp(ctx).edit().putInt(KEY_PREGAIN, v.coerceIn(0, 100)).apply()

    // 0..100 (%)
    fun getWidening(ctx: Context): Int = sp(ctx).getInt(KEY_WIDENING, 55).coerceIn(0, 100)
    fun setWidening(ctx: Context, v: Int) = sp(ctx).edit().putInt(KEY_WIDENING, v.coerceIn(0, 100)).apply()

    fun getOutputMode(ctx: Context): Int = sp(ctx).getInt(KEY_OUTPUT_MODE, MODE_AUTO).coerceIn(0, 2)
    fun setOutputMode(ctx: Context, v: Int) = sp(ctx).edit().putInt(KEY_OUTPUT_MODE, v.coerceIn(0, 2)).apply()

    fun isAutoBoot(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_AUTO_BOOT, false)
    fun setAutoBoot(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_AUTO_BOOT, v).apply()
}

class BoomSoundEngine(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    // Tầng 1: DynamicsProcessing (Android 9+ hỗ trợ trong audio_effects.xml)
    private var dynamics: DynamicsProcessing? = null

    // Tầng 2: Fallback tương thích mọi ROM LineageOS cũ
    private var equalizer: Equalizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var bassBoost: BassBoost? = null

    // Dùng chung cho cả 2 tầng
    private var virtualizer: Virtualizer? = null

    private var effectsReady = false
    private var usingFallback = false

    @Volatile
    var lastStatus: String = "Đang tắt"
        private set

    @Volatile
    var isHeadphoneActive: Boolean = false
        private set

    // 10 dải tần chuẩn BoomSound (Hz)
    private val eqFreqs = floatArrayOf(
        31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    )

    // Profile Loa ngoài: cắt siêu trầm chống rè, đẩy lực mid-bass + vocal + độ thoáng
    private val speakerPresets = arrayOf(
        floatArrayOf(-9.0f, -4.0f, 4.5f, 3.5f, 0.5f, 1.5f, 3.5f, 4.0f, 4.5f, 3.5f),   // BoomSound Gốc
        floatArrayOf(-7.0f, -1.5f, 6.5f, 5.0f, 1.0f, 0.5f, 2.0f, 2.5f, 3.0f, 2.0f),   // Bass Đầm
        floatArrayOf(-10.0f, -5.0f, 1.5f, 1.5f, 2.0f, 3.5f, 5.0f, 4.5f, 3.0f, 2.0f),  // Vocal Sáng
        floatArrayOf(-8.0f, -3.0f, 5.5f, 3.5f, -0.5f, 1.5f, 4.0f, 5.0f, 5.5f, 4.5f)   // Phim & Game
    )

    // Profile Tai nghe: mở sâu dải sub-bass, giữ trung âm tự nhiên và dải cao sạch
    private val headphonePresets = arrayOf(
        floatArrayOf(4.0f, 5.0f, 3.5f, 1.5f, 0.0f, 1.0f, 2.5f, 3.0f, 4.0f, 3.5f),     // BoomSound Gốc
        floatArrayOf(6.5f, 7.0f, 5.0f, 2.5f, 0.5f, 0.0f, 1.5f, 2.0f, 2.5f, 2.0f),     // Bass Đầm
        floatArrayOf(1.0f, 1.5f, 1.0f, 1.5f, 2.5f, 4.0f, 4.5f, 3.5f, 2.5f, 2.0f),     // Vocal Sáng
        floatArrayOf(5.5f, 5.5f, 3.5f, 1.0f, -1.0f, 1.0f, 3.5f, 4.5f, 5.0f, 4.5f)     // Phim & Game
    )

    private val speakerBassStrength = shortArrayOf(220, 420, 80, 320)
    private val headphoneBassStrength = shortArrayOf(450, 750, 180, 550)

    fun detectHeadphoneConnected(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        for (dev in outputs) {
            when (dev.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_LINE_ANALOG,
                AudioDeviceInfo.TYPE_LINE_DIGITAL -> return true
            }
        }
        return false
    }

    private fun resolveHeadphoneState(): Boolean {
        return when (BoomPrefs.getOutputMode(context)) {
            BoomPrefs.MODE_SPEAKER -> false
            BoomPrefs.MODE_HEADPHONE -> true
            else -> detectHeadphoneConnected()
        }
    }

    @Synchronized
    fun applyFromPrefs(yieldedByAudioBox: Boolean = false) {
        isHeadphoneActive = resolveHeadphoneState()
        val enabled = BoomPrefs.isEnabled(context)

        if (!enabled) {
            release()
            lastStatus = "Đang tắt"
            return
        }

        if (yieldedByAudioBox) {
            setEffectsEnabled(false)
            lastStatus = "Tạm nghỉ (AudioBox đang xử lý riêng)"
            return
        }

        if (!effectsReady) {
            if (!initEffects()) {
                return
            }
        }

        val preset = BoomPrefs.getPreset(context)
        val preGainDb = BoomPrefs.getPreGainTenths(context) / 10.0f
        val widening = BoomPrefs.getWidening(context)
        val gains = if (isHeadphoneActive) headphonePresets[preset] else speakerPresets[preset]

        val ok = if (!usingFallback && dynamics != null) {
            applyDynamics(dynamics!!, preGainDb, gains)
        } else {
            applyLegacyEffects(preset, preGainDb, gains)
        }

        if (ok) {
            applyVirtualizer(widening)
            val outName = if (isHeadphoneActive) "Tai nghe" else "Loa ngoài"
            val tag = if (usingFallback) "EQ+Boost" else "DSP Pro"
            lastStatus = "Đang chạy ($tag) • $outName • ${BoomPrefs.PRESET_NAMES[preset]}"
        }
    }

    private fun applyDynamics(dp: DynamicsProcessing, preGainDb: Float, gains: FloatArray): Boolean {
        return runCatching {
            dp.setInputGainAllChannelsTo(preGainDb)

            val preEq = DynamicsProcessing.Eq(true, true, eqFreqs.size)
            for (i in eqFreqs.indices) {
                preEq.setBand(i, DynamicsProcessing.EqBand(true, eqFreqs[i], gains[i]))
            }
            dp.setPreEqAllChannelsTo(preEq)

            val mbc = DynamicsProcessing.Mbc(true, true, 3)
            if (isHeadphoneActive) {
                mbc.setBand(0, DynamicsProcessing.MbcBand(true, 250f, 12f, 110f, 2.0f, -22f, 6f, -90f, 1.0f, 0.5f, 1.0f))
                mbc.setBand(1, DynamicsProcessing.MbcBand(true, 2500f, 8f, 90f, 1.8f, -22f, 6f, -90f, 1.0f, 0.0f, 1.0f))
                mbc.setBand(2, DynamicsProcessing.MbcBand(true, 20000f, 5f, 70f, 1.8f, -22f, 6f, -90f, 1.0f, 0.5f, 1.0f))
            } else {
                mbc.setBand(0, DynamicsProcessing.MbcBand(true, 250f, 10f, 100f, 3.0f, -18f, 6f, -90f, 1.0f, 1.5f, 2.0f))
                mbc.setBand(1, DynamicsProcessing.MbcBand(true, 2500f, 5f, 80f, 2.5f, -20f, 6f, -90f, 1.0f, 1.0f, 2.5f))
                mbc.setBand(2, DynamicsProcessing.MbcBand(true, 20000f, 3f, 60f, 2.5f, -20f, 6f, -90f, 1.0f, 1.0f, 2.0f))
            }
            dp.setMbcAllChannelsTo(mbc)

            val limiter = DynamicsProcessing.Limiter(
                true, true, 0,
                1.0f, 60.0f, 10.0f, -1.0f, 0.0f
            )
            dp.setLimiterAllChannelsTo(limiter)
            dp.enabled = true
            true
        }.getOrElse { e ->
            lastStatus = "Lỗi áp dụng DSP: ${e.message ?: e.javaClass.simpleName}"
            false
        }
    }

    private fun applyLegacyEffects(preset: Int, preGainDb: Float, gains: FloatArray): Boolean {
        var anyApplied = false

        equalizer?.let { eq ->
            runCatching {
                val range = eq.bandLevelRange
                val minMb = range[0].toInt()
                val maxMb = range[1].toInt()
                val numBands = eq.numberOfBands.toInt()
                for (b in 0 until numBands) {
                    val bandIdx = b.toShort()
                    val centerHz = eq.getCenterFreq(bandIdx) / 1000f
                    val targetDb = interpolateGainDb(centerHz, gains)
                    val targetMb = (targetDb * 100f).toInt().coerceIn(minMb, maxMb)
                    eq.setBandLevel(bandIdx, targetMb.toShort())
                }
                eq.enabled = true
                anyApplied = true
            }
        }

        loudness?.let { ld ->
            runCatching {
                val gainMb = (preGainDb * 100f).toInt().coerceIn(0, 1000)
                ld.setTargetGain(gainMb)
                ld.enabled = gainMb > 0
                anyApplied = true
            }
        }

        bassBoost?.let { bb ->
            runCatching {
                val strength = if (isHeadphoneActive) headphoneBassStrength[preset] else speakerBassStrength[preset]
                if (bb.strengthSupported && strength > 0) {
                    bb.setStrength(strength)
                    bb.enabled = true
                } else {
                    bb.enabled = false
                }
                anyApplied = true
            }
        }

        if (!anyApplied) {
            lastStatus = "Không thể kích hoạt bộ EQ/Boost trên ROM này"
        }
        return anyApplied
    }

    private fun applyVirtualizer(widening: Int) {
        virtualizer?.let { virt ->
            runCatching {
                val effective = if (isHeadphoneActive) widening else (widening * 0.45f).toInt()
                if (effective > 0 && virt.strengthSupported) {
                    virt.setStrength((effective * 10).coerceIn(0, 1000).toShort())
                    virt.enabled = true
                } else {
                    virt.enabled = false
                }
            }
        }
    }

    private fun interpolateGainDb(freqHz: Float, gains: FloatArray): Float {
        if (freqHz <= eqFreqs.first()) return gains.first()
        if (freqHz >= eqFreqs.last()) return gains.last()
        for (i in 0 until eqFreqs.size - 1) {
            val f0 = eqFreqs[i]
            val f1 = eqFreqs[i + 1]
            if (freqHz in f0..f1) {
                val t = (ln(freqHz) - ln(f0)) / (ln(f1) - ln(f0))
                return gains[i] + (gains[i + 1] - gains[i]) * t
            }
        }
        return 0f
    }

    private fun initEffects(): Boolean {
        // Thử Tầng 1: DynamicsProcessing
        val dpOk = runCatching {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true, 10,
                true, 3,
                false, 0,
                true
            ).build()
            dynamics = DynamicsProcessing(0, 0, config)
            true
        }.getOrDefault(false)

        virtualizer = runCatching { Virtualizer(0, 0) }.getOrNull()

        if (dpOk && dynamics != null) {
            usingFallback = false
            effectsReady = true
            return true
        }

        // Tự chuyển Tầng 2: Equalizer + LoudnessEnhancer + BassBoost
        equalizer = runCatching { Equalizer(0, 0) }.getOrNull()
        loudness = runCatching { LoudnessEnhancer(0) }.getOrNull()
        bassBoost = runCatching { BassBoost(0, 0) }.getOrNull()

        if (equalizer != null || loudness != null || bassBoost != null || virtualizer != null) {
            usingFallback = true
            effectsReady = true
            return true
        }

        release()
        lastStatus = "ROM chặn hoàn toàn hiệu ứng Session 0 (hãy tắt AudioFX/ViPER rồi thử lại)"
        return false
    }

    private fun setEffectsEnabled(enabled: Boolean) {
        runCatching { dynamics?.enabled = enabled }
        runCatching { equalizer?.enabled = enabled }
        runCatching { loudness?.enabled = enabled }
        runCatching { bassBoost?.enabled = enabled }
        runCatching { virtualizer?.enabled = enabled }
    }

    @Synchronized
    fun release() {
        effectsReady = false
        usingFallback = false
        runCatching { dynamics?.enabled = false; dynamics?.release() }
        dynamics = null
        runCatching { equalizer?.enabled = false; equalizer?.release() }
        equalizer = null
        runCatching { loudness?.enabled = false; loudness?.release() }
        loudness = null
        runCatching { bassBoost?.enabled = false; bassBoost?.release() }
        bassBoost = null
        runCatching { virtualizer?.enabled = false; virtualizer?.release() }
        virtualizer = null
    }
}
// END BoomSoundEngine
