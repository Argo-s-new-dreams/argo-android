package blog.argosnewdreams.argo.live

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Gemma 4 E2B con LiteRT-LM (API Kotlin): carica il modello, tiene una conversazione e risponde a pezzi,
 * così la voce parte alle prime parole. Pensiero (thinking) spento: per la voce serve la risposta subito.
 * Stessa logica di `MotoreLive` su iPhone; qui il massimo di token è della conversazione, non della domanda.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MotoreLive(private val modello: ModelloLive) {

    /** LiteRT-LM non va usato da più thread insieme: un thread solo per caricare e rispondere. */
    private val filo = Dispatchers.Default.limitedParallelism(1)
    private var motore: Engine? = null
    private var conversazione: Conversation? = null
    var gpu = true
        private set

    val caricato: Boolean get() = motore != null

    /** Carica il modello (qualche secondo; la prima volta LiteRT compila e mette in cache). Ritorna i secondi. */
    suspend fun carica(gpu: Boolean): Double = withContext(filo) {
        val inizio = System.nanoTime()
        scaricaSubito()
        val configurazione = EngineConfig(
            modelPath = modello.file.path,
            backend = if (gpu) Backend.GPU() else Backend.CPU(),
            maxNumTokens = MAX_TOKEN,
            cacheDir = modello.cache.path,
        )
        val nuovo = Engine(configurazione)
        nuovo.initialize()
        motore = nuovo
        this@MotoreLive.gpu = gpu
        (System.nanoTime() - inizio) / 1e9
    }

    suspend fun scarica() = withContext(filo) { scaricaSubito() }

    private fun scaricaSubito() {
        runCatching { conversazione?.close() }
        conversazione = null
        runCatching { motore?.close() }
        motore = null
    }

    private var istruzioniAttuali: String? = null
    private var massimoAttuale = MAX_RISPOSTA

    /**
     * Nuova conversazione (dimentica le domande precedenti).
     * `istruzioni`: messaggio di sistema diverso da quello di Argo (Peppino); null = Argo.
     * `massimo`: token di ogni risposta.
     */
    suspend fun nuovaConversazione(lingua: String, istruzioni: String? = null, massimo: Int = MAX_RISPOSTA) = withContext(filo) {
        val motore = motore ?: throw IllegalStateException("Il modello non è caricato.")
        runCatching { conversazione?.close() }
        istruzioniAttuali = istruzioni
        massimoAttuale = massimo
        conversazione = motore.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(istruzioni ?: istruzioniArgo(lingua)),
                maxOutputToken = massimo,
                thinkingConfig = ThinkingConfig(false),
            )
        )
    }

    /** Risposta a pezzi di testo. */
    suspend fun rispondi(domanda: String, lingua: String): Flow<String> {
        if (conversazione == null) nuovaConversazione(lingua, istruzioniAttuali, massimoAttuale)
        val attuale = conversazione ?: throw IllegalStateException("Il modello non è caricato.")
        return attuale.sendMessageAsync(domanda).map { it.toString() }.flowOn(filo)
    }

    /** Ferma la risposta in corso (chiamabile da qualunque thread). */
    fun interrompi() {
        runCatching { conversazione?.cancelProcess() }
    }

    /**
     * Risposta intera in una conversazione nuova e a sé (estrazione delle azioni di Peppino).
     * Sostituisce la conversazione in corso: chi la usa ne riapre una dopo.
     */
    suspend fun completa(testo: String, istruzioni: String, massimo: Int = 700): String {
        nuovaConversazione("", istruzioni, massimo)
        val risposta = StringBuilder()
        rispondi(testo, "").collect { risposta.append(it) }
        return risposta.toString()
    }

    companion object {
        /** Contesto di Gemma 4 E2B sul telefono, come su iPhone. */
        const val MAX_TOKEN = 2048
        const val MAX_RISPOSTA = 300

        fun istruzioniArgo(lingua: String): String = when (lingua.take(2)) {
            "en" -> "You are Argo, a voice assistant. Answer in English, briefly and conversationally: at most three sentences, no lists, no markdown and no emoji, because your answer is read aloud."
            "es" -> "Eres Argo, un asistente de voz. Responde en español, de forma breve y coloquial: como máximo tres frases, sin listas, sin markdown y sin emojis, porque la respuesta se lee en voz alta."
            "de" -> "Du bist Argo, ein Sprachassistent. Antworte auf Deutsch, kurz und im Gesprächston: höchstens drei Sätze, keine Listen, kein Markdown und keine Emojis, denn die Antwort wird vorgelesen."
            else -> "Sei Argo, un assistente vocale. Rispondi in italiano, in modo breve e colloquiale: al massimo tre frasi, senza elenchi, senza markdown e senza emoji, perché la risposta viene letta ad alta voce."
        }
    }
}
