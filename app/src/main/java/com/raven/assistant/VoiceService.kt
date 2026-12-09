package com.raven.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import java.util.Locale

class VoiceService : Service() {

    companion object {
        @Volatile var isRunning = false
        private const val CHANNEL = "raven"
    }

    private enum class State { IDLE, WAIT_COMMAND, WAIT_CHOICE }

    private val handler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var speaking = false
    private var afterSpeak: (() -> Unit)? = null
    private var state = State.IDLE
    private var choices: List<ContactFinder.Match> = emptyList()
    private var silentCount = 0

    private val listenRunnable = Runnable { startListening() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        startAsForeground()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ar")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { handler.post { finishSpeaking() } }
                    @Deprecated("deprecated") override fun onError(id: String?) { handler.post { finishSpeaking() } }
                })
                ttsReady = true
                speak("ريفن جاهز")
            } else {
                scheduleListen(0)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "ريفن", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("ريفن يستمع")
            .setContentText("قل: ريفن")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
    }

    // ---------- الكلام ----------
    private fun speak(text: String, after: (() -> Unit)? = null) {
        if (!ttsReady) { if (after != null) after() else scheduleListen(0); return }
        speaking = true
        afterSpeak = after
        recognizer?.cancel()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
    }

    private fun finishSpeaking() {
        speaking = false
        val a = afterSpeak
        afterSpeak = null
        if (a != null) a() else scheduleListen(200)
    }

    // ---------- الاستماع ----------
    private fun scheduleListen(delay: Long) {
        handler.removeCallbacks(listenRunnable)
        handler.postDelayed(listenRunnable, delay)
    }

    private fun startListening() {
        if (!isRunning || speaking) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(listener)
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        recognizer?.startListening(i)
    }

    private val listener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            silentCount = 0
            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: emptyList()
            if (list.isNotEmpty()) handle(list)
            if (!speaking) scheduleListen(200)
        }

        override fun onError(error: Int) {
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { stopSelf(); return }
            if (state != State.IDLE && !speaking && ++silentCount >= 2) {
                silentCount = 0
                state = State.IDLE
                speak("لم أسمع شيئاً. قل ريفن عندما تحتاجني.")
                return
            }
            val d = if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500L else 300L
            scheduleListen(d)
        }

        override fun onReadyForSpeech(p: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(p: Bundle?) {}
        override fun onEvent(t: Int, p: Bundle?) {}
    }

    // ---------- فهم الأوامر ----------
    private fun handle(results: List<String>) {
        when (state) {
            State.IDLE -> {
                val hit = results.firstOrNull { ArabicText.wakeIndex(it) >= 0 } ?: return
                val rest = ArabicText.afterWake(hit)
                if (rest.isBlank()) {
                    state = State.WAIT_COMMAND
                    speak("كيف يمكنني مساعدتك؟")
                } else runCommand(rest)
            }
            State.WAIT_COMMAND -> runCommand(results.first())
            State.WAIT_CHOICE -> {
                val c = results.firstNotNullOfOrNull { ArabicText.parseChoice(it) }
                when {
                    c == null -> speak("لم أفهم. قل الأول أو الثاني، أو قل لا للإلغاء.")
                    c < 0 || c >= choices.size -> { state = State.IDLE; speak("حسنا، تم الإلغاء.") }
                    else -> { state = State.IDLE; callContact(choices[c].contact) }
                }
            }
        }
    }

    private fun runCommand(text: String) {
        state = State.IDLE
        val name = ArabicText.extractCallName(text)
        if (name == null) {
            speak("لم أفهم الطلب. قل مثلاً: ريفن اتصل على فلان.")
            return
        }
        speak("حسنا") // رد فوري ثم نبحث
        val matches = try { ContactFinder.search(this, name) } catch (e: SecurityException) {
            speak("لا أملك صلاحية جهات الاتصال."); return
        }
        if (matches.isEmpty()) { speak("لم أجد اسم $name في جهات الاتصال."); return }

        val top = matches[0].score
        val gap = if (matches.size > 1) top - matches[1].score else 1.0
        if ((top >= 0.85 || matches.size == 1) && gap >= 0.12) {
            callContact(matches[0].contact)
        } else {
            choices = matches.take(3)
            val ord = listOf("الأول", "الثاني", "الثالث")
            val msg = "وجدت ${choices.size} أسماء. " +
                choices.mapIndexed { i, m -> "${ord[i]}: ${m.contact.name}" }.joinToString("، ") +
                ". أيهم تقصد؟"
            state = State.WAIT_CHOICE
            speak(msg)
        }
    }

    private fun callContact(c: ContactFinder.Contact) {
        speak("أتصل بـ ${c.name} الآن") {
            try {
                val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.placeCall(Uri.fromParts("tel", c.number, null), null)
            } catch (e: SecurityException) {
                speak("لا أملك صلاحية الاتصال.")
            }
            scheduleListen(20000) // نترك الميكروفون للمكالمة
        }
    }
}
