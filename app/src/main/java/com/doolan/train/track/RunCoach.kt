package com.doolan.train.track

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.doolan.train.training.RunPaces
import com.doolan.train.training.RunTarget
import com.doolan.train.training.RunType
import java.util.Locale

/** What to tell the runner about their pace. */
enum class PaceAdvice { SPEED_UP, ON_PACE, SLOW_DOWN }

/**
 * The words spoken during a run: a summary every kilometre, and a nudge at each half kilometre
 * only when you're off pace. Pure text, so it can be tested.
 */
object RunCoach {
    /** Seconds per km of leeway either side of the target before we say anything. */
    const val LEEWAY_SEC = 5

    /**
     * The pace range (fast, slow) in seconds per km to coach to, or null when a run isn't run at one steady pace
     * (tempo and intervals have a warm-up and hard parts, hills go by effort).
     */
    fun target(type: RunType?, goal: RunTarget, knownKm: Double?, knownSec: Int?): Pair<Int, Int>? {
        if (type == null || knownKm == null || knownSec == null) return null
        val steadyPace = when (type) {
            RunType.EASY, RunType.RECOVERY, RunType.LONG, RunType.TIME_TRIAL, RunType.RACE -> true
            RunType.STEADY -> goal != RunTarget.MARATHON
            else -> false
        }
        return if (steadyPace) RunPaces.range(type, goal, knownKm, knownSec) else null
    }

    fun advice(paceSec: Int, range: Pair<Int, Int>?): PaceAdvice? {
        val (fast, slow) = range ?: return null
        return when {
            paceSec > slow + LEEWAY_SEC -> PaceAdvice.SPEED_UP
            paceSec < fast - LEEWAY_SEC -> PaceAdvice.SLOW_DOWN
            else -> PaceAdvice.ON_PACE
        }
    }

    /** "3 kilometres. Time 17 minutes 5 seconds. Last kilometre 5 41. Right on pace." */
    fun kmLine(km: Int, totalSec: Int, splitSec: Int, range: Pair<Int, Int>?): String {
        val head = "$km ${if (km == 1) "kilometre" else "kilometres"}. " +
            "Time ${spokenDuration(totalSec)}. Last kilometre ${spokenPace(splitSec)}."
        val tail = when (advice(splitSec, range)) {
            PaceAdvice.SPEED_UP -> " Pick up the pace. Aim for ${spokenPace(range!!.second)} or quicker."
            PaceAdvice.SLOW_DOWN -> " Ease off. Aim for ${spokenPace(range!!.first)} or slower."
            PaceAdvice.ON_PACE -> " Right on pace."
            null -> ""
        }
        return head + tail
    }

    /** Said halfway through a kilometre, only when you're off pace; null means stay quiet. */
    fun halfLine(paceSec: Int, range: Pair<Int, Int>?): String? = when (advice(paceSec, range)) {
        PaceAdvice.SPEED_UP -> "Running ${spokenPace(paceSec)}. Speed up a little."
        PaceAdvice.SLOW_DOWN -> "Running ${spokenPace(paceSec)}. Slow down a little."
        else -> null
    }

    fun startLine(range: Pair<Int, Int>?): String =
        if (range == null) "Run started." else "Run started. Aim for ${spokenPace(range.first)} to ${spokenPace(range.second)} per kilometre."

    fun finishLine(km: Double, totalSec: Int): String =
        "Run finished. ${"%.2f".format(Locale.ROOT, km)} kilometres in ${spokenDuration(totalSec)}."

    /** 341 -> "5 41", 305 -> "5 oh 5", 300 -> "5 minutes": how a pace reads aloud. */
    fun spokenPace(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return when {
            s == 0 -> "$m minutes"
            s < 10 -> "$m oh $s"
            else -> "$m $s"
        }
    }

    /** 1025 -> "17 minutes 5 seconds", 3725 -> "1 hour 2 minutes 5 seconds". */
    fun spokenDuration(totalSec: Int): String {
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        fun part(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"
        return listOfNotNull(
            part(h, "hour").takeIf { h > 0 },
            part(m, "minute").takeIf { m > 0 || h > 0 },
            part(s, "second"),
        ).joinToString(" ")
    }
}

/**
 * Speaks coaching lines with the phone's own text-to-speech (free, works offline). Music and Google Maps
 * dip while it talks. Turned on or off with [setEnabled].
 */
object Speaker {
    private const val PREFS = "run_prefs"
    private const val KEY = "voice"
    private const val END = "end"

    private var tts: TextToSpeech? = null
    private var ready = false
    private val pending = mutableListOf<String>()
    private var focus: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())

    fun enabled(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        if (!on) tts?.stop()
    }

    fun prepare(context: Context) {
        if (tts != null) return
        val app = context.applicationContext
        tts = TextToSpeech(app) { status ->
            val engine = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) return@TextToSpeech
            val lang = engine.setLanguage(Locale("en", "AU"))
            if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) engine.setLanguage(Locale.UK)
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    main.post { done(app, utteranceId) }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    main.post { done(app, utteranceId) }
                }
            })
            ready = true
            pending.forEach { speak(app, it, null) }
            pending.clear()
        }
    }

    fun say(context: Context, text: String) {
        if (!enabled(context)) return
        prepare(context)
        if (ready) speak(context.applicationContext, text, null) else pending += text
    }

    /** Says the last line, then lets the speech engine go. */
    fun sayAndFinish(context: Context, text: String) {
        if (!enabled(context) || !ready) {
            shutdown()
            return
        }
        speak(context.applicationContext, text, END)
    }

    private fun speak(context: Context, text: String, id: String?) {
        val engine = tts ?: return
        val audio = context.getSystemService(AudioManager::class.java)
        if (focus == null && audio != null) {
            focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .build()
                .also { audio.requestAudioFocus(it) }
        }
        engine.speak(text, TextToSpeech.QUEUE_ADD, null, id ?: "line${System.nanoTime()}")
    }

    private fun done(context: Context, id: String?) {
        val engine = tts
        if (engine != null && engine.isSpeaking && id != END) return
        focus?.let { context.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        focus = null
        if (id == END) shutdown()
    }

    private fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
        pending.clear()
    }
}
