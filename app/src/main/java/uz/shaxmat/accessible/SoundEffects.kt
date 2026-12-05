package uz.shaxmat.accessible

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/**
 * Low-latency SoundPool player backed by physically-modeled WAV assets in res/raw/
 * - wood_move.wav: Resonant wooden chess piece placed on a wooden board
 * - wood_capture.wav: Crisp double wooden knock
 * - timer_tick.wav: Metallic "ting" strike when the player's own clock is running
 * - pieces_pour.wav: Gentle wooden pieces settling onto the board at game start
 */
object SoundEffects {
    private var pool: SoundPool? = null
    private var idMove = 0
    private var idCapture = 0
    private var idTick = 0
    private var idPour = 0
    private val loadedIds = mutableSetOf<Int>()

    fun init(context: Context) {
        if (pool != null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()

        sp.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loadedIds.add(sampleId)
        }

        idMove = sp.load(context, R.raw.wood_move, 1)
        idCapture = sp.load(context, R.raw.wood_capture, 1)
        idTick = sp.load(context, R.raw.timer_tick, 1)
        idPour = sp.load(context, R.raw.pieces_pour, 1)
        pool = sp
    }

    fun playWoodMove() {
        if (loadedIds.contains(idMove)) pool?.play(idMove, 0.95f, 0.95f, 1, 0, 1.0f)
    }

    fun playWoodCapture() {
        if (loadedIds.contains(idCapture)) pool?.play(idCapture, 0.95f, 0.95f, 1, 0, 1.0f)
    }

    fun playClockTick() {
        if (loadedIds.contains(idTick)) pool?.play(idTick, 0.55f, 0.55f, 1, 0, 1.0f)
    }

    fun playPiecesPour() {
        if (loadedIds.contains(idPour)) pool?.play(idPour, 0.85f, 0.85f, 1, 0, 1.0f)
    }

    fun release() {
        pool?.release()
        pool = null
        loadedIds.clear()
    }
}
