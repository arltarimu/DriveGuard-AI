package ai.driveguard

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import ai.driveguard.core.Visibility
import java.util.Locale

class VisibilityVoice(context: Context, onAvailability: (Boolean) -> Unit) {
    private var engine: TextToSpeech? = null
    private var ready = false
    private var enteredAt: Long? = null
    private var lastAlert: Long? = null

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            val tts = engine
            val korean = if (status == TextToSpeech.SUCCESS) tts?.voices?.firstOrNull {
                it.locale.language == Locale.KOREAN.language && !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            } else null
            ready = korean != null && tts != null && tts.setVoice(korean) == TextToSpeech.SUCCESS
            if (ready) {
                tts?.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            }
            onAvailability(ready)
        }
    }

    fun update(visibility: Visibility) {
        if (!ready) return
        if (visibility != Visibility.LIMITED) {
            enteredAt = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        val start = enteredAt ?: now.also { enteredAt = it }
        val cooldownPassed = lastAlert?.let { now - it >= 45_000 } ?: true
        if (now - start >= 2_000 && cooldownPassed) {
            if (engine?.speak("카메라 시야가 제한되었습니다.", TextToSpeech.QUEUE_FLUSH, null,
                    "visibility") == TextToSpeech.SUCCESS) lastAlert = now
        }
    }

    fun stop() {
        enteredAt = null
        engine?.stop()
    }

    fun close() {
        stop()
        ready = false
        engine?.shutdown()
        engine = null
    }
}
