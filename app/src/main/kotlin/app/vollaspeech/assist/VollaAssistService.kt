package app.vollaspeech.assist

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import app.vollaspeech.recognizer.RecognizeActivity

/**
 * Makes Volla Speech selectable as the "digital assistant app".
 *
 * Many Android versions (Android 16 on the Volla Phone among them) no longer have a separate "voice input" picker:
 * the system speech recognizer is whatever the chosen assistant declares. Choosing Volla Speech there makes
 * [app.vollaspeech.recognizer.VollaRecognitionService] the system recognizer; the assist gesture opens dictation.
 * The service itself does nothing in the background: no hotword, no screen reading.
 */
class VollaAssistService : VoiceInteractionService()

class VollaAssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = DictationSession(this)
}

/** The assist gesture: open the dictation sheet; the result goes to the clipboard. */
private class DictationSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        startAssistantActivity(
            Intent(context, RecognizeActivity::class.java)
                .putExtra(RecognizeActivity.EXTRA_TO_CLIPBOARD, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        hide()
    }
}
