package blog.argosnewdreams.argo.live

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import blog.argosnewdreams.argo.audio.Audio
import blog.argosnewdreams.argo.trascrizione.TrascrittoreLocale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Il canale audio di Argo Live: microfono in modalità «comunicazione» (cancellazione dell'eco e del rumore
 * del telefono) e voce di Android sullo stesso percorso audio. Così il microfono resta aperto mentre Argo
 * parla e, se parli, lo interrompi senza che Argo senta sé stesso. In auto, con il telefono collegato in
 * Bluetooth, microfono e voce passano dall'impianto dell'auto come in una telefonata. L'audio non si salva mai.
 */
class CanaleAudioLive(private val context: Context) {

    private val audio = context.getSystemService(AudioManager::class.java)
    private var registro: AudioRecord? = null
    private var eco: AcousticEchoCanceler? = null
    private var rumore: NoiseSuppressor? = null
    private var lettura: Job? = null
    private var voceTts: TextToSpeech? = null
    private val inRiproduzione = AtomicInteger(0)
    private var contatore = 0
    private var modoPrecedente = AudioManager.MODE_NORMAL

    /** Chiamate dal thread della voce di Android (a ogni frase che parte, a voce finita): chi le usa torna sul thread principale. */
    var allaPrimaVoce: (() -> Unit)? = null
    var allaFineVoce: (() -> Unit)? = null

    val parla: Boolean get() = inRiproduzione.get() > 0

    /** Voce scelta per questa conversazione; null = predefinita della lingua. */
    var voce: Voice? = null

    /** Prepara la voce di Android (asincrona): false se il telefono non ha un motore di sintesi. */
    suspend fun preparaVoce(): Boolean {
        val pronto = CompletableDeferred<Boolean>()
        val tts = TextToSpeech(context) { stato -> pronto.complete(stato == TextToSpeech.SUCCESS) }
        val ok = withTimeoutOrNull(8_000) { pronto.await() } ?: false
        if (!ok) { tts.shutdown(); return false }
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                allaPrimaVoce?.invoke()
            }
            override fun onDone(utteranceId: String?) = finita()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finita()
            override fun onError(utteranceId: String?, errorCode: Int) = finita()
            override fun onStop(utteranceId: String?, interrupted: Boolean) = Unit
        })
        voceTts = tts
        return true
    }

    private fun finita() {
        val resta = inRiproduzione.updateAndGet { maxOf(0, it - 1) }
        if (resta == 0) allaFineVoce?.invoke()
    }

    /** Voci installate per una lingua, prima quelle che funzionano senza rete. */
    fun voci(lingua: String): List<Voice> {
        val prefisso = lingua.take(2)
        return runCatching { voceTts?.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == prefisso }
            .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality }.thenBy { it.name })
    }

    fun scegliVoce(lingua: String, nome: String) {
        voce = voci(lingua).firstOrNull { it.name == nome }
    }

    /** Microfono acceso: ogni blocco (32 ms, float 16 kHz) va ad [alBlocco], su un thread di sottofondo. */
    @SuppressLint("MissingPermission") // il permesso lo chiede la schermata prima di avviare
    fun avvia(ambito: CoroutineScope, alBlocco: (FloatArray) -> Unit) {
        modoPrecedente = audio.mode
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        scegliUscita()
        val minimo = AudioRecord.getMinBufferSize(Audio.CAMPIONAMENTO, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val nuovo = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, Audio.CAMPIONAMENTO,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimo, Audio.BYTE_AL_SECONDO),
        )
        check(nuovo.state == AudioRecord.STATE_INITIALIZED) { "Microfono non accessibile." }
        if (AcousticEchoCanceler.isAvailable()) eco = AcousticEchoCanceler.create(nuovo.audioSessionId)?.apply { enabled = true }
        if (NoiseSuppressor.isAvailable()) rumore = NoiseSuppressor.create(nuovo.audioSessionId)?.apply { enabled = true }
        registro = nuovo
        nuovo.startRecording()
        lettura = ambito.launch(Dispatchers.IO) {
            val blocco = ByteArray(FINESTRA * 2)
            while (isActive) {
                val letti = nuovo.read(blocco, 0, blocco.size)
                if (letti <= 0) { delay(10); continue }
                alBlocco(TrascrittoreLocale.pcmInFloat(blocco, letti))
            }
        }
    }

    /** In auto (Bluetooth) la voce va all'impianto; altrimenti all'altoparlante, non alla capsula. */
    private fun scegliUscita() {
        val dispositivi = audio.availableCommunicationDevices
        val preferito = dispositivi.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        } ?: dispositivi.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            ?: dispositivi.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        preferito?.let { audio.setCommunicationDevice(it) }
    }

    suspend fun ferma() {
        zittisci()
        lettura?.cancel()
        lettura?.join()
        lettura = null
        registro?.run { runCatching { stop() }; release() }
        registro = null
        eco?.release(); eco = null
        rumore?.release(); rumore = null
        audio.clearCommunicationDevice()
        audio.mode = modoPrecedente
        voceTts?.shutdown()
        voceTts = null
    }

    /** Legge una frase (si accoda alle precedenti). */
    fun pronuncia(testo: String, lingua: String) {
        val pulito = testo.replace("*", "").replace("#", "").replace("`", "").trim()
        val tts = voceTts ?: return
        if (pulito.isEmpty()) return
        val scelta = voce?.takeIf { it.locale.language == lingua.take(2) }
        if (scelta != null) tts.voice = scelta else tts.language = Locale.forLanguageTag(lingua)
        inRiproduzione.incrementAndGet()
        val esito = tts.speak(pulito, TextToSpeech.QUEUE_ADD, Bundle(), "argo-${contatore++}")
        if (esito != TextToSpeech.SUCCESS) finita()
    }

    fun zittisci() {
        voceTts?.stop()
        inRiproduzione.set(0)
    }

    companion object {
        /** Finestra del VAD di Silero (512 campioni a 16 kHz). */
        const val FINESTRA = 512
    }
}

/** Divide il testo che arriva a pezzi in frasi da leggere (come su iPhone). */
class DivisoreFrasi {
    private var resto = StringBuilder()

    fun aggiungi(pezzo: String): List<String> {
        resto.append(pezzo)
        val frasi = mutableListOf<String>()
        while (true) {
            val fine = resto.indexOfFirst { it in ".!?;:\n" }
            if (fine < 0) break
            val frase = resto.substring(0, fine + 1).trim()
            resto = StringBuilder(resto.substring(fine + 1))
            if (frase.length > 1) frasi += frase
        }
        return frasi
    }

    fun svuota(): String = resto.toString().trim().also { resto = StringBuilder() }
}
