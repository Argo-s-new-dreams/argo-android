package blog.argosnewdreams.argo.live

import android.content.Context
import android.util.Log
import blog.argosnewdreams.argo.R
import blog.argosnewdreams.argo.Testi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Il modello di Argo Live: Gemma 4 E2B in formato LiteRT-LM, lo stesso file dell'iPhone.
 * Si scarica una volta da Hugging Face a una revisione fissa, con ripresa (Range) e controllo SHA-256:
 * se l'impronta non corrisponde il file si cancella. Dopo, Argo Live funziona offline.
 */
class ModelloLive(context: Context, private val ambito: CoroutineScope) {

    companion object {
        private const val TAG = "Argo"
        const val NOME_FILE = "gemma-4-E2B-it.litertlm"
        private const val REVISIONE = "2e12bfd869b2962984f97a1f2a26807316d534cc"
        const val BYTE = 2_588_147_712L
        private const val SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"
        const val URL_MODELLO = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/$REVISIONE/$NOME_FILE"
        val MEGABYTE: Long get() = BYTE / 1_000_000
    }

    sealed interface Stato {
        data object Assente : Stato
        data class InDownload(val byteScaricati: Long) : Stato {
            val percentuale: Int get() = ((byteScaricati * 100) / BYTE).toInt().coerceIn(0, 100)
        }
        data object Verifico : Stato
        data object Pronto : Stato
        data class Errore(val messaggio: String) : Stato
    }

    private val cartella = File(context.filesDir, "modelli/gemma-4-e2b").apply { mkdirs() }
    val file = File(cartella, NOME_FILE)
    /** Cache di LiteRT-LM: rende più veloce il secondo caricamento. */
    val cache = File(context.cacheDir, "litertlm").apply { mkdirs() }
    private val segnale = File(cartella, ".verificato")
    private val _stato = MutableStateFlow<Stato>(if (verificato()) Stato.Pronto else Stato.Assente)
    val stato: StateFlow<Stato> = _stato.asStateFlow()
    private var lavoro: Job? = null

    val pronto: Boolean get() = _stato.value == Stato.Pronto

    private fun verificato() = segnale.exists() && file.length() == BYTE

    fun scarica() {
        if (lavoro?.isActive == true || pronto) return
        _stato.value = Stato.InDownload(0)
        lavoro = ambito.launch {
            try {
                withContext(Dispatchers.IO) { scaricaFile() }
                _stato.value = Stato.Pronto
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Download di Gemma non riuscito", e)
                _stato.value = Stato.Errore(e.message ?: Testi.t(R.string.download_non_riuscito))
            }
        }
    }

    fun annulla() {
        lavoro?.cancel()
        _stato.value = Stato.Assente
    }

    fun elimina() {
        lavoro?.cancel()
        cartella.listFiles()?.forEach { it.delete() }
        cache.listFiles()?.forEach { it.deleteRecursively() }
        _stato.value = Stato.Assente
    }

    private suspend fun scaricaFile() {
        val parziale = File(cartella, "$NOME_FILE.part")
        val mancanti = BYTE - parziale.length().coerceAtMost(BYTE)
        if (cartella.usableSpace < mancanti + 1_000_000_000) {
            throw IOException(Testi.t(R.string.spazio_insufficiente, mancanti / 1_000_000 + 1000, cartella.usableSpace / 1_000_000))
        }
        segnale.delete()
        var tentativi = 0
        while (parziale.length() != BYTE) {
            if (parziale.length() > BYTE) parziale.delete()
            val giaPresenti = parziale.length()
            try {
                val connessione = (URL(URL_MODELLO).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = true
                    if (giaPresenti > 0) setRequestProperty("Range", "bytes=$giaPresenti-")
                }
                val codice = connessione.responseCode
                val riprende = codice == HttpURLConnection.HTTP_PARTIAL
                if (codice != HttpURLConnection.HTTP_OK && !riprende) throw IOException(Testi.t(R.string.server_risponde, codice))
                var scritti = if (riprende) giaPresenti else 0L
                connessione.inputStream.use { ingresso ->
                    FileOutputStream(parziale, riprende).use { uscita ->
                        val buffer = ByteArray(512 * 1024)
                        var ultimo = 0L
                        while (true) {
                            kotlin.coroutines.coroutineContext.ensureActive()
                            val letti = ingresso.read(buffer)
                            if (letti < 0) break
                            uscita.write(buffer, 0, letti)
                            scritti += letti
                            if (scritti - ultimo > 4_000_000) { ultimo = scritti; _stato.value = Stato.InDownload(scritti) }
                        }
                    }
                }
                connessione.disconnect()
                if (parziale.length() != BYTE) throw IOException(Testi.t(R.string.download_interrotto, NOME_FILE))
            } catch (e: IOException) {
                if (++tentativi >= 5) throw IOException(Testi.t(R.string.rete_instabile, NOME_FILE, e.message.orEmpty()))
                delay(3_000L * tentativi)
            }
        }
        _stato.value = Stato.Verifico
        if (sha256(parziale) != SHA256) {
            parziale.delete()
            throw IOException(Testi.t(R.string.impronta_errata, NOME_FILE))
        }
        file.delete()
        parziale.renameTo(file)
        segnale.writeText(REVISIONE)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ingresso ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val letti = ingresso.read(buffer)
                if (letti < 0) break
                digest.update(buffer, 0, letti)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
