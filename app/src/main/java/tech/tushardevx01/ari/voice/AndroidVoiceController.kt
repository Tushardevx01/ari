package tech.tushardevx01.ari.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.tushardevx01.ari.domain.model.AssistantState
import java.util.Locale
import java.util.UUID

object SpeechErrorMapper {
    fun toUserMessage(errorCode: Int): String = when (errorCode) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording failed. Check microphone availability."
        SpeechRecognizer.ERROR_CLIENT -> "Voice capture stopped."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            "Microphone permission is required for voice input."
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Speech recognition network unavailable. Check connection or type your message."
        SpeechRecognizer.ERROR_NO_MATCH -> "No clear speech detected. Tap the microphone to try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy. Try again in a moment."
        SpeechRecognizer.ERROR_SERVER -> "Speech recognition service error. Please try again."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out before speech was detected."
        else -> "Voice input encountered an unexpected error (code $errorCode)."
    }

    fun normalizeSpokenText(rawText: String): String =
        rawText
            .replace(Regex("`{1,3}"), "")
            .replace(Regex("\\*{1,2}([^*]+)\\*{1,2}"), "$1")
            .replace(Regex("#+\\s*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
}

/**
 * Real Android Speech-to-Text and Text-to-Speech controller.
 * - Requires explicit runtime RECORD_AUDIO permission triggered strictly by user tap.
 * - Does NOT run background recording or wake-word detection.
 * - Never logs spoken transcripts or audio contents.
 */
class AndroidVoiceController(
    context: Context,
) : VoiceController {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateMachine = VoiceStateMachine()

    private val _assistantState = MutableStateFlow(AssistantState.IDLE)
    override val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

    private val _partialTranscript = MutableStateFlow<String?>(null)
    override val partialTranscript: StateFlow<String?> = _partialTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    override val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    override val isMicrophoneActive: Boolean
        get() = _assistantState.value == AssistantState.LISTENING

    override val isSpeechRecognitionAvailable: Boolean
        get() = runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var pendingUtterance: Triple<String, Float, Float>? = null

    override fun onPrimaryButtonTap() {
        if (isMicrophoneActive) {
            stopListening()
        } else if (_assistantState.value == AssistantState.SPEAKING) {
            stopSpeaking()
        } else {
            _assistantState.value = stateMachine.nextPreviewState(_assistantState.value)
        }
    }

    override fun setState(state: AssistantState) {
        _assistantState.value = state
    }

    override fun reset() {
        _partialTranscript.value = null
        _assistantState.value = AssistantState.IDLE
    }

    override fun clearVoiceError() {
        _voiceError.value = null
    }

    override fun startListening(onTranscriptReady: (String) -> Unit) {
        runOnMainThread {
            _voiceError.value = null
            _partialTranscript.value = null

            val hasPermission = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasPermission) {
                _voiceError.value = "Microphone permission is required for voice input."
                _assistantState.value = AssistantState.IDLE
                return@runOnMainThread
            }

            if (!isSpeechRecognitionAvailable) {
                _voiceError.value =
                    "Speech recognition service is unavailable on this device. Text input remains active."
                _assistantState.value = AssistantState.IDLE
                return@runOnMainThread
            }

            stopSpeakingInternal()
            destroyRecognizerInternal()

            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }.getOrElse {
                _voiceError.value = "Unable to initialize speech recognition on this device."
                _assistantState.value = AssistantState.IDLE
                return@runOnMainThread
            }

            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _assistantState.value = AssistantState.LISTENING
                }

                override fun onBeginningOfSpeech() {
                    _assistantState.value = AssistantState.LISTENING
                }

                override fun onRmsChanged(rmsdB: Float) = Unit

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _assistantState.value = AssistantState.THINKING
                }

                override fun onError(error: Int) {
                    destroyRecognizerInternal()
                    _partialTranscript.value = null
                    _assistantState.value = AssistantState.IDLE
                    if (error != SpeechRecognizer.ERROR_CLIENT) {
                        _voiceError.value = SpeechErrorMapper.toUserMessage(error)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    destroyRecognizerInternal()
                    _partialTranscript.value = null
                    _assistantState.value = AssistantState.IDLE
                    if (best.isNotEmpty()) {
                        onTranscriptReady(best)
                    } else {
                        _voiceError.value = SpeechErrorMapper.toUserMessage(SpeechRecognizer.ERROR_NO_MATCH)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!partial.isNullOrEmpty()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }

            _assistantState.value = AssistantState.LISTENING
            runCatching {
                recognizer.startListening(intent)
            }.onFailure {
                destroyRecognizerInternal()
                _assistantState.value = AssistantState.IDLE
                _voiceError.value = "Failed to start voice capture."
            }
        }
    }

    override fun stopListening() {
        runOnMainThread {
            destroyRecognizerInternal()
            _partialTranscript.value = null
            if (_assistantState.value == AssistantState.LISTENING) {
                _assistantState.value = AssistantState.IDLE
            }
        }
    }

    override fun speak(text: String, speechRate: Float, speechPitch: Float) {
        val cleanText = SpeechErrorMapper.normalizeSpokenText(text)
        if (cleanText.isEmpty()) return

        runOnMainThread {
            if (isMicrophoneActive) return@runOnMainThread

            val tts = textToSpeech
            if (tts == null) {
                pendingUtterance = Triple(cleanText, speechRate, speechPitch)
                textToSpeech = TextToSpeech(appContext) { status ->
                    runOnMainThread {
                        if (status == TextToSpeech.SUCCESS) {
                            ttsReady = true
                            textToSpeech?.language = Locale.getDefault()
                            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) {
                                    _assistantState.value = AssistantState.SPEAKING
                                }

                                override fun onDone(utteranceId: String?) {
                                    if (_assistantState.value == AssistantState.SPEAKING) {
                                        _assistantState.value = AssistantState.IDLE
                                    }
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(utteranceId: String?) {
                                    if (_assistantState.value == AssistantState.SPEAKING) {
                                        _assistantState.value = AssistantState.IDLE
                                    }
                                }

                                override fun onError(utteranceId: String?, errorCode: Int) {
                                    if (_assistantState.value == AssistantState.SPEAKING) {
                                        _assistantState.value = AssistantState.IDLE
                                    }
                                }
                            })
                            val queued = pendingUtterance
                            pendingUtterance = null
                            if (queued != null) {
                                performSpeak(queued.first, queued.second, queued.third)
                            }
                        } else {
                            ttsReady = false
                            pendingUtterance = null
                        }
                    }
                }
            } else if (!ttsReady) {
                pendingUtterance = Triple(cleanText, speechRate, speechPitch)
            } else {
                performSpeak(cleanText, speechRate, speechPitch)
            }
        }
    }

    override fun stopSpeaking() {
        runOnMainThread {
            stopSpeakingInternal()
            if (_assistantState.value == AssistantState.SPEAKING) {
                _assistantState.value = AssistantState.IDLE
            }
        }
    }

    override fun release() {
        runOnMainThread {
            destroyRecognizerInternal()
            pendingUtterance = null
            runCatching {
                textToSpeech?.stop()
                textToSpeech?.shutdown()
            }
            textToSpeech = null
            ttsReady = false
            _assistantState.value = AssistantState.IDLE
        }
    }

    private fun performSpeak(text: String, speechRate: Float, speechPitch: Float) {
        val tts = textToSpeech ?: return
        tts.setSpeechRate(speechRate.coerceIn(0.6f, 1.6f))
        tts.setPitch(speechPitch.coerceIn(0.7f, 1.4f))
        _assistantState.value = AssistantState.SPEAKING
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
        if (result == TextToSpeech.ERROR) {
            _assistantState.value = AssistantState.IDLE
        }
    }

    private fun stopSpeakingInternal() {
        pendingUtterance = null
        runCatching { textToSpeech?.stop() }
    }

    private fun destroyRecognizerInternal() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
