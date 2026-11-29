package blog.argosnewdreams.argo

import android.content.Context
import androidx.core.content.edit
import blog.argosnewdreams.argo.trascrizione.Modalita
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Preferenze dell'utente, sul telefono (escluse dal backup come tutto il resto). */
class Impostazioni(context: Context) {

    private val preferenze = context.getSharedPreferences("argo", Context.MODE_PRIVATE)

    private val _lingua = MutableStateFlow(preferenze.getString("lingua", "it-IT")!!)
    val lingua: StateFlow<String> = _lingua.asStateFlow()

    private val _modalita = MutableStateFlow(
        runCatching { Modalita.valueOf(preferenze.getString("modalita", Modalita.AUTOMATICA.name)!!) }.getOrDefault(Modalita.AUTOMATICA)
    )
    val modalita: StateFlow<Modalita> = _modalita.asStateFlow()

    private val _eliminaAudio = MutableStateFlow(preferenze.getBoolean("eliminaAudio", true))
    /** Promessa di Argo: nessuna registrazione resta sul telefono. Attivo di default. */
    val eliminaAudio: StateFlow<Boolean> = _eliminaAudio.asStateFlow()

    // Argo Live (laboratorio): lingua della conversazione, GPU, Peppino e voce scelta (nome della voce di Android)
    private val _liveLingua = MutableStateFlow(preferenze.getString("liveLingua", null) ?: linguaLivePredefinita())
    val liveLingua: StateFlow<String> = _liveLingua.asStateFlow()
    private val _liveGpu = MutableStateFlow(preferenze.getBoolean("liveGpu", true))
    val liveGpu: StateFlow<Boolean> = _liveGpu.asStateFlow()
    private val _livePeppino = MutableStateFlow(preferenze.getBoolean("livePeppino", false))
    val livePeppino: StateFlow<Boolean> = _livePeppino.asStateFlow()
    private val _liveVoce = MutableStateFlow(preferenze.getString("liveVoce", "")!!)
    val liveVoce: StateFlow<String> = _liveVoce.asStateFlow()

    fun impostaLiveLingua(valore: String) { _liveLingua.value = valore; _liveVoce.value = ""; preferenze.edit { putString("liveLingua", valore); putString("liveVoce", "") } }
    fun impostaLiveGpu(valore: Boolean) { _liveGpu.value = valore; preferenze.edit { putBoolean("liveGpu", valore) } }
    fun impostaLivePeppino(valore: Boolean) { _livePeppino.value = valore; preferenze.edit { putBoolean("livePeppino", valore) } }
    fun impostaLiveVoce(valore: String) { _liveVoce.value = valore; preferenze.edit { putString("liveVoce", valore) } }

    private fun linguaLivePredefinita(): String {
        val codice = java.util.Locale.getDefault().language
        return LINGUE_LIVE.firstOrNull { it.startsWith(codice) } ?: "it-IT"
    }

    fun impostaLingua(valore: String) { _lingua.value = valore; preferenze.edit { putString("lingua", valore) } }
    fun impostaModalita(valore: Modalita) { _modalita.value = valore; preferenze.edit { putString("modalita", valore.name) } }
    fun impostaEliminaAudio(valore: Boolean) { _eliminaAudio.value = valore; preferenze.edit { putBoolean("eliminaAudio", valore) } }

    companion object {
        /** Lingue di Argo Live e Peppino (come su iPhone). */
        val LINGUE_LIVE = listOf("it-IT", "en-US", "es-ES", "de-DE")
    }
}
