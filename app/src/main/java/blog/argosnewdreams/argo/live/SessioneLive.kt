package blog.argosnewdreams.argo.live

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import blog.argosnewdreams.argo.R
import blog.argosnewdreams.argo.Testi
import blog.argosnewdreams.argo.audio.Audio
import blog.argosnewdreams.argo.modello.Archivio
import blog.argosnewdreams.argo.trascrizione.Motore
import blog.argosnewdreams.argo.trascrizione.ModelloLocale
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Argo Live su Android: conversazione continua a voce, tutta sul telefono. Come su iPhone, Argo ascolta sempre,
 * capisce che hai finito da una pausa, risponde a voce e, se parli mentre risponde, si zittisce e ti ascolta.
 *
 * - Ascolto: Silero VAD taglia i turni nelle pause, Parakeet (Argo locale) li trascrive.
 * - Risposta: Gemma 4 E2B con LiteRT-LM, a pezzi; ogni frase va subito alla voce di Android.
 * - Peppino (Taccuino Plus): se attivo, la conversazione la guida [RegiaPeppino] e le azioni finiscono in coda.
 *
 * Una sola sessione per l'app (in [blog.argosnewdreams.argo.ArgoApp]): sopravvive alla schermata, non al processo.
 */
class SessioneLive(
    private val context: Context,
    private val archivio: Archivio,
    val modello: ModelloLive,
    private val modelloAscolto: ModelloLocale,
    private val ambito: CoroutineScope,
) {
    enum class Fase { SPENTA, CARICO, IN_ASCOLTO, SENTENDO, PENSO, PARLO }

    data class Scambio(val id: String = UUID.randomUUID().toString(), val domanda: String, val risposta: String)

    data class Misure(
        val caricamento: Double? = null,
        val trascrizione: Double? = null,
        val primaParola: Double? = null,
        val primaVoce: Double? = null,
        val memoriaDisponibileMB: Long = 0,
    )

    private val _fase = MutableStateFlow(Fase.SPENTA)
    val fase: StateFlow<Fase> = _fase.asStateFlow()
    private val _scambi = MutableStateFlow<List<Scambio>>(emptyList())
    val scambi: StateFlow<List<Scambio>> = _scambi.asStateFlow()
    private val _misure = MutableStateFlow(Misure())
    val misure: StateFlow<Misure> = _misure.asStateFlow()
    private val _errore = MutableStateFlow<String?>(null)
    val errore: StateFlow<String?> = _errore.asStateFlow()
    private val _peppino = MutableStateFlow(false)
    /** La conversazione in corso è guidata da Peppino. */
    val peppino: StateFlow<Boolean> = _peppino.asStateFlow()

    private val motore = MotoreLive(modello)
    private var canale: CanaleAudioLive? = null
    private var ascolto: Motore.Locale? = null
    private var audio: Channel<FloatArray>? = null
    private var lavoroAscolto: Job? = null
    private var rispostaInCorso: Job? = null
    private var regia: RegiaPeppino? = null
    private var chiudiDopoSalvataggio = false
    private var generazioneFinita = true
    private var lingua = "it-IT"
    private var fineTurno = 0L

    init { aggiornaMemoria() }

    private fun aggiornaMemoria() {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
        _misure.update { it.copy(memoriaDisponibileMB = info.availMem / 1_048_576) }
    }

    private fun imposta(f: Fase) { _fase.value = f }

    // Conversazione

    /** Voci di Android per la lingua (la voce si prepara all'avvio; prima dell'avvio la lista è vuota). */
    suspend fun voci(lingua: String): List<android.speech.tts.Voice> {
        canale?.let { return it.voci(lingua) }
        val prova = CanaleAudioLive(context)
        if (!prova.preparaVoce()) return emptyList()
        return prova.voci(lingua).also { prova.ferma() }
    }

    /** Fa sentire una voce: per scegliere quella di Peppino o di Argo nelle impostazioni. */
    fun provaVoce(lingua: String, nome: String, testo: String) {
        ambito.launch {
            val prova = CanaleAudioLive(context)
            if (!prova.preparaVoce()) return@launch
            prova.scegliVoce(lingua, nome)
            prova.pronuncia(testo, lingua)
            delay(500)
            while (prova.parla) delay(200)
            prova.ferma()
        }
    }

    fun inizia(lingua: String, gpu: Boolean, conPeppino: Boolean, voce: String) {
        if (_fase.value != Fase.SPENTA) return
        _errore.value = null
        this.lingua = lingua
        _peppino.value = conPeppino
        ambito.launch {
            try {
                if (!modelloAscolto.pronto) throw IllegalStateException(Testi.t(R.string.live_serve_locale, ModelloLocale.MEGABYTE))
                imposta(Fase.CARICO)
                if (!motore.caricato || motore.gpu != gpu) {
                    val secondi = try {
                        motore.carica(gpu)
                    } catch (e: Exception) {
                        if (!gpu) throw e
                        // GPU non disponibile su questo telefono: si riprova sul processore
                        Log.w(TAG, "LiteRT-LM su GPU non riuscito, provo la CPU", e)
                        motore.carica(false)
                    }
                    _misure.update { it.copy(caricamento = secondi) }
                    aggiornaMemoria()
                }
                motore.nuovaConversazione(lingua)
                avviaAscolto(voce)
                ServizioLive.avvia(context)
                imposta(Fase.IN_ASCOLTO)
                if (conPeppino) avviaPeppino()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Argo Live non avviato", e)
                chiudiSubito()
                _errore.value = e.message ?: e.javaClass.simpleName
            }
        }
    }

    fun chiudi() {
        ambito.launch { chiudiSubito() }
    }

    private suspend fun chiudiSubito() {
        interrompiRisposta()
        audio?.close()
        audio = null
        lavoroAscolto?.cancel()
        lavoroAscolto?.join()
        lavoroAscolto = null
        canale?.ferma()
        canale = null
        ascolto?.close()
        ascolto = null
        regia = null
        chiudiDopoSalvataggio = false
        ServizioLive.ferma(context)
        imposta(Fase.SPENTA)
        aggiornaMemoria()
    }

    fun nuovaConversazione() {
        ambito.launch {
            val attiva = _fase.value != Fase.SPENTA
            interrompiRisposta()
            _scambi.value = emptyList()
            runCatching { motore.nuovaConversazione(lingua) }
            if (attiva) {
                imposta(Fase.IN_ASCOLTO)
                if (_peppino.value) avviaPeppino()
            }
        }
    }

    /** Zittisce Argo senza chiudere la conversazione. */
    fun zitto() {
        interrompiRisposta()
        if (_fase.value == Fase.PARLO || _fase.value == Fase.PENSO) imposta(Fase.IN_ASCOLTO)
    }

    /** Libera la memoria del modello (cambio GPU/CPU, eliminazione). */
    fun scaricaMotore() {
        ambito.launch {
            chiudiSubito()
            motore.scarica()
            _misure.value = Misure()
            aggiornaMemoria()
        }
    }

    // Ascolto: VAD per i turni, Parakeet per le parole

    private suspend fun avviaAscolto(voce: String) {
        val nuovoCanale = CanaleAudioLive(context)
        if (!nuovoCanale.preparaVoce()) throw IllegalStateException(Testi.t(R.string.live_senza_voce))
        nuovoCanale.scegliVoce(lingua, voce)
        nuovoCanale.allaPrimaVoce = {
            ambito.launch {
                if (_misure.value.primaVoce == null) _misure.update { it.copy(primaVoce = secondiDa(fineTurno)) }
            }
        }
        nuovoCanale.allaFineVoce = {
            ambito.launch { if (generazioneFinita && _fase.value == Fase.PARLO) imposta(Fase.IN_ASCOLTO) }
        }
        val motoreAscolto = Motore.Locale(modelloAscolto, context.assets)
        val riconoscitore = motoreAscolto.riconoscitore()
        ascolto = motoreAscolto
        val coda = Channel<FloatArray>(Channel.UNLIMITED)
        audio = coda
        nuovoCanale.avvia(ambito) { coda.trySend(it) }
        canale = nuovoCanale
        lavoroAscolto = ambito.launch(Dispatchers.Default) { ascolta(coda, riconoscitore) }
    }

    private suspend fun ascolta(coda: Channel<FloatArray>, riconoscitore: OfflineRecognizer) {
        // Con Peppino si detta in più frasi: la pausa che chiude il turno è più lunga, così non parla sopra
        val pausa = if (_peppino.value) PAUSA_FINE_TURNO_PEPPINO else PAUSA_FINE_TURNO
        val vad = Vad(
            context.assets,
            VadModelConfig().apply {
                sileroVadModelConfig = SileroVadModelConfig().apply {
                    model = "silero_vad.onnx"
                    threshold = 0.5f
                    minSilenceDuration = pausa
                    minSpeechDuration = 0.25f
                    windowSize = CanaleAudioLive.FINESTRA
                    maxSpeechDuration = 25f
                }
                sampleRate = Audio.CAMPIONAMENTO
                numThreads = 1
            },
        )
        try {
            var finestreConVoce = 0
            for (blocco in coda) {
                vad.acceptWaveform(blocco)
                val voce = vad.isSpeechDetected()
                finestreConVoce = if (voce) finestreConVoce + 1 else 0
                if (voce && finestreConVoce == 1) withContext(Dispatchers.Main) { iniziaVoce() }
                if (finestreConVoce == FINESTRE_INTERRUZIONE) withContext(Dispatchers.Main) { interrompiSeParla() }
                while (!vad.empty()) {
                    val pezzo = vad.front()
                    vad.pop()
                    val inizio = System.nanoTime()
                    val testo = trascrivi(riconoscitore, pezzo.samples)
                    val secondi = (System.nanoTime() - inizio) / 1e9
                    withContext(Dispatchers.Main) {
                        _misure.update { it.copy(trascrizione = secondi) }
                        fineTurno(testo)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Ascolto di Argo Live interrotto", e)
            withContext(Dispatchers.Main) { _errore.value = e.message ?: e.javaClass.simpleName }
        } finally {
            vad.release()
        }
    }

    private fun trascrivi(riconoscitore: OfflineRecognizer, campioni: FloatArray): String {
        val flusso = riconoscitore.createStream()
        try {
            flusso.acceptWaveform(campioni, Audio.CAMPIONAMENTO)
            riconoscitore.decode(flusso)
            return riconoscitore.getResult(flusso).text.trim()
        } finally {
            flusso.release()
        }
    }

    private fun iniziaVoce() {
        if (_fase.value == Fase.IN_ASCOLTO) imposta(Fase.SENTENDO)
    }

    /** Parli da un po' mentre Argo risponde: si zittisce e ti ascolta. */
    private fun interrompiSeParla() {
        val attuale = _fase.value
        if (attuale == Fase.PENSO || attuale == Fase.PARLO) {
            interrompiRisposta()
            imposta(Fase.SENTENDO)
        }
    }

    private fun fineTurno(detto: String) {
        if (_fase.value == Fase.SPENTA || _fase.value == Fase.CARICO) return
        if (detto.isEmpty()) {
            if (_fase.value == Fase.SENTENDO) imposta(Fase.IN_ASCOLTO)
            return
        }
        fineTurno = System.nanoTime()
        val regia = regia
        if (RegiaPeppino.comandoChiusura(detto)) {
            // Con Peppino, prima di chiudere si mette in coda quello che è stato dettato
            if (regia != null && regia.passo == RegiaPeppino.Passo.DIALOGO && regia.dialogoAperto) {
                chiudiDopoSalvataggio = true
                esegui(regia.ascolta(detto), detto)
                return
            }
            chiudi()
            return
        }
        if (regia != null) esegui(regia.ascolta(detto), detto) else rispondi(detto)
    }

    // Peppino (Taccuino Plus)

    private fun avviaPeppino() {
        val nuova = RegiaPeppino(lingua, archivio.incontri.value)
        regia = nuova
        val saluto = nuova.benvenuto()
        if (nuova.partenzaLibera) {
            val libero = nuova.avviaDialogoLibero() as RegiaPeppino.Mossa.NuovoDialogo
            esegui(libero.copy(poi = saluto), "")
        } else {
            dici(saluto)
        }
    }

    /** Una frase fissa di Peppino, detta a voce e scritta nella conversazione. */
    private fun dici(testo: String, domanda: String = "") {
        if (testo.isEmpty()) {
            if (_fase.value == Fase.PENSO || _fase.value == Fase.SENTENDO) imposta(Fase.IN_ASCOLTO)
            return
        }
        _scambi.update { it + Scambio(domanda = domanda, risposta = testo) }
        generazioneFinita = true
        canale?.pronuncia(testo, lingua)
        imposta(Fase.PARLO)
    }

    private fun esegui(mossa: RegiaPeppino.Mossa, domanda: String) {
        val regia = regia ?: return
        when (mossa) {
            is RegiaPeppino.Mossa.Di -> dici(mossa.testo, domanda)
            is RegiaPeppino.Mossa.Modello -> rispondi(mossa.testo, regia.istruzioniConMemoria(escludiUltimo = true)) { regia.risposta(it) }
            is RegiaPeppino.Mossa.NuovoDialogo -> {
                imposta(Fase.PENSO)
                inCoda {
                    try {
                        motore.nuovaConversazione(lingua, mossa.istruzioni, MAX_PEPPINO)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _errore.value = e.message
                    }
                    if (mossa.domanda != null) rispondi(mossa.domanda) { regia.risposta(it) } else dici(mossa.poi, domanda)
                }
            }
            is RegiaPeppino.Mossa.Suggerisci -> {
                dici(regia.frase(RegiaPeppino.Frase.GUARDO), domanda)
                generazioneFinita = false
                inCoda {
                    try {
                        val risposta = motore.completa(regia.richiestaSuggerimenti(), mossa.istruzioni, massimo = 500)
                        val frase = regia.leggiSuggerimenti(risposta)
                        motore.nuovaConversazione(lingua, regia.istruzioniConMemoria(), MAX_PEPPINO)
                        while (canale?.parla == true) delay(150)
                        dici(frase)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _errore.value = e.message
                        generazioneFinita = true
                        dici(regia.leggiSuggerimenti("[]"))
                    }
                }
            }
            RegiaPeppino.Mossa.Estrai -> {
                dici(regia.frase(RegiaPeppino.Frase.ESTRAGGO), domanda)
                generazioneFinita = false
                inCoda {
                    try {
                        // Solo azioni suggerite e accettate, niente dettato: non serve il modello
                        val risposta = if (regia.dettatoVuoto) "[]"
                        else motore.completa(regia.richiestaEstrazione(), RegiaPeppino.ISTRUZIONI_ESTRAZIONE, massimo = 600)
                        val riepilogo = regia.leggiEstrazione(risposta)
                        motore.nuovaConversazione(lingua, regia.istruzioniConMemoria(), MAX_PEPPINO)
                        while (canale?.parla == true) delay(150)
                        dici(riepilogo)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _errore.value = e.message
                        generazioneFinita = true
                        if (_fase.value == Fase.PENSO) imposta(Fase.IN_ASCOLTO)
                    }
                }
            }
            is RegiaPeppino.Mossa.Salva -> {
                val incontro = regia.salva()
                ambito.launch { archivio.salva(incontro) }
                dici(mossa.testo, domanda)
                if (chiudiDopoSalvataggio) {
                    ambito.launch {
                        delay(500)
                        while (canale?.parla == true) delay(200)
                        chiudiSubito()
                    }
                }
            }
        }
    }

    // Risposte del modello

    /** Esegue il lavoro dopo la risposta precedente (una alla volta, come su iPhone). */
    private fun inCoda(lavoro: suspend () -> Unit) {
        val precedente = rispostaInCorso
        rispostaInCorso = ambito.launch {
            precedente?.join()
            lavoro()
        }
    }

    /** [istruzioni]: con Peppino, conversazione nuova con la memoria del dialogo prima di rispondere. */
    private fun rispondi(domanda: String, istruzioni: String? = null, alTermine: ((String) -> Unit)? = null) {
        val scambio = Scambio(domanda = domanda, risposta = "")
        _scambi.update { it + scambio }
        _misure.update { it.copy(primaParola = null, primaVoce = null) }
        generazioneFinita = false
        imposta(Fase.PENSO)
        inCoda {
            val divisore = DivisoreFrasi()
            val risposta = StringBuilder()
            try {
                if (istruzioni != null) motore.nuovaConversazione(lingua, istruzioni, MAX_PEPPINO)
                motore.rispondi(domanda, lingua).collect { pezzo ->
                    if (_misure.value.primaParola == null) _misure.update { it.copy(primaParola = secondiDa(fineTurno)) }
                    risposta.append(pezzo)
                    _scambi.update { lista -> lista.map { if (it.id == scambio.id) it.copy(risposta = risposta.toString()) else it } }
                    for (frase in divisore.aggiungi(pezzo)) parla(frase)
                }
                divisore.svuota().takeIf { it.isNotEmpty() }?.let { parla(it) }
                alTermine?.invoke(risposta.toString())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Risposta di Argo Live non riuscita", e)
                _errore.value = e.message ?: e.javaClass.simpleName
            } finally {
                generazioneFinita = true
                if (_fase.value == Fase.PENSO || (_fase.value == Fase.PARLO && canale?.parla != true)) imposta(Fase.IN_ASCOLTO)
                aggiornaMemoria()
            }
        }
    }

    private fun parla(frase: String) {
        canale?.pronuncia(frase, lingua)
        if (_fase.value == Fase.PENSO) imposta(Fase.PARLO)
    }

    private fun interrompiRisposta() {
        rispostaInCorso?.cancel()
        rispostaInCorso = null
        motore.interrompi()
        canale?.zittisci()
        generazioneFinita = true
    }

    private fun secondiDa(inizio: Long) = (System.nanoTime() - inizio) / 1e9

    companion object {
        private const val TAG = "Argo"
        /** Pausa che chiude il turno (secondi), come su iPhone. */
        const val PAUSA_FINE_TURNO = 0.9f
        /** Con Peppino si detta in più frasi: pausa più lunga prima che risponda. */
        const val PAUSA_FINE_TURNO_PEPPINO = 1.8f
        /** Voce continua (finestre da 32 ms) che serve per interrompere Argo mentre parla: circa 0,8 secondi. */
        const val FINESTRE_INTERRUZIONE = 25
        /** Token delle risposte di Peppino: più corte di quelle di Argo. */
        const val MAX_PEPPINO = 80
    }
}
