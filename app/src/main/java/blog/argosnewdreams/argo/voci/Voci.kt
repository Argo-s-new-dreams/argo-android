package blog.argosnewdreams.argo.voci

import android.content.Context
import android.content.res.AssetManager
import blog.argosnewdreams.argo.modello.Segmento
import blog.argosnewdreams.argo.ponte.Cassaforte
import com.k2fsa.sherpa.onnx.FastClusteringConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarization
import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationModelConfig
import com.k2fsa.sherpa.onnx.OfflineSpeakerSegmentationPyannoteModelConfig
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Chi ha parlato e quando, sul telefono, e chi è (con le voci note scelte su Argo desktop).
 *
 * Divisione delle voci: pyannote segmentation 3.0 + raggruppamento delle impronte (sherpa-onnx).
 * Impronte: WeSpeaker ResNet34-LM, la stessa rete di pyannote community-1 usata dal computer, con la
 * sottrazione della media nel tempo aggiunta al modello ONNX (`strumenti/voci/prepara_modello_impronte.py`):
 * senza, le impronte del telefono non si confrontano con quelle del computer (somiglianza 0,1-0,3 sullo
 * stesso audio); con, 0,80-0,89 (`strumenti/voci/confronta_con_pyannote.py`).
 */
object DivisoreVoci {

    data class Turno(val parlante: String, val inizio: Double, val fine: Double)
    data class Esito(val turni: List<Turno>, val impronte: Map<String, FloatArray>)

    const val MODELLO_SEGMENTAZIONE = "voci_segmentazione.onnx"
    const val MODELLO_IMPRONTE = "voci_impronte.onnx"
    private const val CAMPIONAMENTO = 16_000
    /** Per l'impronta di ogni parlante bastano 60 secondi del suo parlato. */
    private const val SECONDI_PER_IMPRONTA = 60

    /** Divide le voci di un WAV PCM 16 bit mono 16 kHz. [avanzamento] in percentuale. */
    fun dividi(assets: AssetManager, wav: File, avanzamento: (Int) -> Unit = {}): Esito {
        val audio = leggiWav(wav)
        if (audio.size < CAMPIONAMENTO * 2) return Esito(emptyList(), emptyMap())
        val impronte = SpeakerEmbeddingExtractorConfig(model = MODELLO_IMPRONTE, numThreads = 2)
        val divisore = OfflineSpeakerDiarization(
            assets,
            OfflineSpeakerDiarizationConfig(
                segmentation = OfflineSpeakerSegmentationModelConfig(
                    pyannote = OfflineSpeakerSegmentationPyannoteModelConfig(MODELLO_SEGMENTAZIONE), numThreads = 2,
                ),
                embedding = impronte,
                // Numero di parlanti ignoto: si uniscono i gruppi con distanza coseno sotto la soglia
                clustering = FastClusteringConfig(numClusters = -1, threshold = 0.5f),
                minDurationOn = 0.3f,
                minDurationOff = 0.5f,
            ),
        )
        val pezzi = try {
            divisore.processWithCallback(audio, { fatti, totali, _ ->
                if (totali > 0) avanzamento(fatti * 100 / totali); 0
            }, 0L)
        } finally {
            divisore.release()
        }
        // Id della libreria (0, 1…) → P1, P2… in ordine di prima apparizione, come su iPhone
        val mappa = LinkedHashMap<Int, String>()
        val turni = pezzi.sortedBy { it.start }.map {
            Turno(mappa.getOrPut(it.speaker) { "P${mappa.size + 1}" }, it.start.toDouble(), it.end.toDouble())
        }
        // Impronta media di ogni parlante (sul suo parlato, fino a un minuto)
        val estrattore = SpeakerEmbeddingExtractor(assets, impronte)
        val medie = try {
            turni.groupBy { it.parlante }.mapValues { (_, suoi) ->
                val stream = estrattore.createStream()
                var usati = 0
                for (t in suoi) {
                    if (usati >= SECONDI_PER_IMPRONTA * CAMPIONAMENTO) break
                    val da = (t.inizio * CAMPIONAMENTO).toInt().coerceIn(0, audio.size)
                    val a = minOf((t.fine * CAMPIONAMENTO).toInt(), audio.size, da + SECONDI_PER_IMPRONTA * CAMPIONAMENTO - usati)
                    if (a > da) { stream.acceptWaveform(audio.copyOfRange(da, a), CAMPIONAMENTO); usati += a - da }
                }
                stream.inputFinished()
                val v = if (estrattore.isReady(stream)) estrattore.compute(stream) else null
                stream.release()
                v
            }.filterValues { it != null }.mapValues { it.value!! }
        } finally {
            estrattore.release()
        }
        return Esito(turni, medie)
    }

    /** Assegna a ogni frase il parlante con la sovrapposizione maggiore (o il più vicino, se la frase cade in una pausa). */
    fun assegna(turni: List<Turno>, segmenti: List<Segmento>): List<Segmento> {
        if (turni.isEmpty()) return segmenti
        return segmenti.map { s ->
            val migliore = turni.map { it to (minOf(s.fine, it.fine) - maxOf(s.inizio, it.inizio)) }
                .filter { it.second > 0 }.maxByOrNull { it.second }?.first
            val scelto = migliore ?: run {
                val centro = (s.inizio + s.fine) / 2
                turni.minBy { abs((it.inizio + it.fine) / 2 - centro) }
            }
            s.copy(parlante = scelto.parlante)
        }
    }

    /** WAV PCM 16 bit mono → campioni -1…1. Salta l'intestazione cercando il blocco «data». */
    fun leggiWav(file: File): FloatArray {
        RandomAccessFile(file, "r").use { f ->
            val testa = ByteArray(minOf(f.length(), 4096L).toInt()).also { f.readFully(it) }
            var inizio = 44
            var i = 12
            while (i + 8 <= testa.size) {
                val id = String(testa, i, 4, Charsets.US_ASCII)
                val lunghezza = ByteBuffer.wrap(testa, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (id == "data") { inizio = i + 8; break }
                i += 8 + lunghezza
            }
            val byte = (f.length() - inizio).coerceAtLeast(0)
            val dati = ByteArray(byte.toInt()).also { f.seek(inizio.toLong()); f.readFully(it) }
            val corti = ByteBuffer.wrap(dati).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            return FloatArray(corti.remaining()) { corti.get(it) / 32768f }
        }
    }
}

/** Abbinamento uno-a-uno come `voci_core.abbina` di Argo desktop e `RiconoscitoreVoce.abbina` su iPhone. */
object RiconoscitoreVoce {
    const val SOGLIA = 0.5f

    fun abbina(impronte: Map<String, FloatArray>, candidati: List<Pair<String, FloatArray>>, soglia: Float): Map<String, String> {
        val coppie = impronte.flatMap { (parlante, v) -> candidati.map { (nome, c) -> Triple(coseno(v, c), parlante, nome) } }
            .sortedByDescending { it.first }
        val mappa = LinkedHashMap<String, String>()
        val usati = HashSet<String>()
        for ((somiglianza, parlante, nome) in coppie) {
            if (somiglianza < soglia) break
            if (parlante in mappa || nome in usati) continue
            mappa[parlante] = nome; usati += nome
        }
        return mappa
    }

    fun coseno(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return -1f
        var p = 0.0; var na = 0.0; var nb = 0.0
        for (i in a.indices) { p += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        val d = sqrt(na) * sqrt(nb)
        return if (d > 0) (p / d).toFloat() else -1f
    }
}

/** Anagrafe voci scelta su Argo desktop (Voci › Per telefono), formato `argo.voci` v1. Dati biometrici. */
@Serializable
data class AnagrafeVoci(
    val formato: String,
    val versioneFormato: Int,
    val motore: String? = null,
    val creata: String? = null,
    val soglia: Double? = null,
    val voci: List<Voce>,
    val importata: Long? = null,
) {
    @Serializable
    data class Voce(val nome: String, val impronta: List<Float>, val campioni: Int? = null)

    val candidati: List<Pair<String, FloatArray>> get() = voci.map { it.nome to it.impronta.toFloatArray() }
}

/** L'anagrafe resta solo nella memoria privata dell'app, cifrata con la chiave del Keystore. Mai nei pacchetti. */
class ArchivioAnagrafe(context: Context) {
    private val preferenze = context.getSharedPreferences("voci", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun carica(): AnagrafeVoci? = Cassaforte.leggi(preferenze, CHIAVE)?.let {
        runCatching { json.decodeFromString(AnagrafeVoci.serializer(), it) }.getOrNull()
    }

    /** Salva i dati ricevuti dal computer. Restituisce l'anagrafe, o lancia se il formato non è valido. */
    fun importa(dati: ByteArray): AnagrafeVoci {
        val a = json.decodeFromString(AnagrafeVoci.serializer(), dati.decodeToString())
        require(a.formato == "argo.voci" && a.versioneFormato == 1) { "Formato delle voci non riconosciuto" }
        val salvata = a.copy(importata = System.currentTimeMillis())
        Cassaforte.salva(preferenze, json.encodeToString(AnagrafeVoci.serializer(), salvata), CHIAVE)
        return salvata
    }

    fun elimina() = Cassaforte.elimina(preferenze, CHIAVE)

    private companion object { const val CHIAVE = "anagrafe" }
}
