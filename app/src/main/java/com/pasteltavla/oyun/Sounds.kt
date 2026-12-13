package com.pasteltavla.oyun

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** Kısa ses efektleri (res/raw içindeki WAV dosyaları). */
class Sounds(context: Context) {

    enum class Fx { TAP, DICE, MOVE, HIT, OFF, ILLEGAL, WIN, LOSE, NOTIFY }

    var enabled = true

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = HashMap<Fx, Int>()

    init {
        ids[Fx.TAP] = pool.load(context, R.raw.tap, 1)
        ids[Fx.DICE] = pool.load(context, R.raw.dice, 1)
        ids[Fx.MOVE] = pool.load(context, R.raw.move, 1)
        ids[Fx.HIT] = pool.load(context, R.raw.hit, 1)
        ids[Fx.OFF] = pool.load(context, R.raw.off, 1)
        ids[Fx.ILLEGAL] = pool.load(context, R.raw.illegal, 1)
        ids[Fx.WIN] = pool.load(context, R.raw.win, 1)
        ids[Fx.LOSE] = pool.load(context, R.raw.lose, 1)
        ids[Fx.NOTIFY] = pool.load(context, R.raw.notify, 1)
    }

    fun play(fx: Fx, volume: Float = 1f, rate: Float = 1f) {
        if (!enabled) return
        val id = ids[fx] ?: return
        pool.play(id, volume, volume, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    fun release() = pool.release()
}
