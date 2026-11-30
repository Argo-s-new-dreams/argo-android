package blog.argosnewdreams.argo.ponte

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Riserva OneDrive del Ponte (vedi `ponte_onedrive.py` su Argo desktop): quando telefono e computer non si vedono
 * in rete locale, il telefono lascia gli incontri cifrati nella cartella dell'app su OneDrive e il computer li prende.
 *
 * - Accesso con codice (device code flow di Microsoft Entra): niente librerie né redirect da registrare; tenant e
 *   client dell'app arrivano dal QR del computer. Permesso: Files.ReadWrite.AppFolder (solo la cartella di Argo).
 * - Cifratura AES-256-GCM, chiave = SHA-256(«argo-ponte-onedrive-v1» + hash del segreto del Ponte), percorso come
 *   dato autenticato. Formato: «ARGO1» + nonce 12 byte + testo cifrato con tag.
 * - Le impronte vocali non passano mai di qui.
 */
class OneDriveTelefono(context: Context) {

    sealed interface Stato {
        data object Spento : Stato
        data class InAccesso(val codice: String, val indirizzo: String) : Stato
        data class Collegato(val account: String) : Stato
        data class Errore(val messaggio: String) : Stato
    }

    companion object {
        private const val SCOPI = "Files.ReadWrite.AppFolder offline_access openid profile"
        private const val GRAPH = "https://graph.microsoft.com/v1.0"
        private val INTESTAZIONE = "ARGO1".toByteArray()
        private const val BLOCCO = 10 * 320 * 1024        // multiplo di 320 KiB, come chiede OneDrive

        fun chiave(hashSegretoHex: String): ByteArray {
            val hash = hashSegretoHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            return MessageDigest.getInstance("SHA-256").digest("argo-ponte-onedrive-v1".toByteArray() + hash)
        }

        fun cifra(dati: ByteArray, hashSegretoHex: String, percorso: String): ByteArray {
            val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(chiave(hashSegretoHex), "AES"), GCMParameterSpec(128, nonce))
            c.updateAAD(percorso.toByteArray())
            return INTESTAZIONE + nonce + c.doFinal(dati)
        }

        fun decifra(dati: ByteArray, hashSegretoHex: String, percorso: String): ByteArray {
            require(dati.size > INTESTAZIONE.size + 28 && dati.copyOfRange(0, INTESTAZIONE.size).contentEquals(INTESTAZIONE)) { "File del Ponte non riconosciuto" }
            val nonce = dati.copyOfRange(INTESTAZIONE.size, INTESTAZIONE.size + 12)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(chiave(hashSegretoHex), "AES"), GCMParameterSpec(128, nonce))
            c.updateAAD(percorso.toByteArray())
            return c.doFinal(dati, INTESTAZIONE.size + 12, dati.size - INTESTAZIONE.size - 12)
        }

        private fun account(idToken: String?): String? = runCatching {
            val parte = idToken!!.split(".")[1]
            val o = Json.parseToJsonElement(Base64.decode(parte, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP).decodeToString()).jsonObject
            (o["preferred_username"] ?: o["email"] ?: o["name"])?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    private val preferenze = context.getSharedPreferences("onedrive", Context.MODE_PRIVATE)
    private val _stato = MutableStateFlow<Stato>(preferenze.getString("account", null)?.let { Stato.Collegato(it) } ?: Stato.Spento)
    val stato: StateFlow<Stato> = _stato.asStateFlow()
    val collegato: Boolean get() = _stato.value is Stato.Collegato

    @Volatile private var accesso: Pair<String, Long>? = null  // token, scadenza

    // ---------------------------------------------------------------- accesso con codice

    /** Avvia l'accesso: mostra codice e indirizzo (stato InAccesso) e aspetta che l'utente finisca nel browser. */
    suspend fun accedi(tenant: String, client: String) = withContext(Dispatchers.IO) {
        try {
            val avvio = form("https://login.microsoftonline.com/$tenant/oauth2/v2.0/devicecode", mapOf("client_id" to client, "scope" to SCOPI))
            val codiceDispositivo = avvio["device_code"]?.jsonPrimitive?.contentOrNull ?: error(spiega(avvio))
            _stato.value = Stato.InAccesso(avvio["user_code"]!!.jsonPrimitive.content, avvio["verification_uri"]!!.jsonPrimitive.content)
            var intervallo = (avvio["interval"]?.jsonPrimitive?.intOrNull ?: 5) * 1000L
            val fine = System.currentTimeMillis() + (avvio["expires_in"]?.jsonPrimitive?.intOrNull ?: 900) * 1000L
            while (System.currentTimeMillis() < fine) {
                delay(intervallo)
                if (_stato.value !is Stato.InAccesso) return@withContext  // annullato
                val r = form("https://login.microsoftonline.com/$tenant/oauth2/v2.0/token", mapOf(
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code", "client_id" to client, "device_code" to codiceDispositivo))
                when (r["error"]?.jsonPrimitive?.contentOrNull) {
                    null -> { salva(r, tenant, client); return@withContext }
                    "authorization_pending" -> Unit
                    "slow_down" -> intervallo += 5000
                    else -> error(spiega(r))
                }
            }
            error("Codice scaduto: riprova")
        } catch (e: Exception) {
            _stato.value = Stato.Errore(e.message ?: e.javaClass.simpleName)
        }
    }

    fun annulla() { if (_stato.value is Stato.InAccesso) _stato.value = Stato.Spento }

    fun esci() {
        preferenze.edit().clear().apply()
        Cassaforte.elimina(preferenze, "rinnovo")
        accesso = null
        _stato.value = Stato.Spento
    }

    private fun salva(r: JsonObject, tenant: String, client: String) {
        val rinnovo = r["refresh_token"]?.jsonPrimitive?.contentOrNull ?: error("Microsoft non ha dato il token di rinnovo")
        Cassaforte.salva(preferenze, rinnovo, "rinnovo")
        val chi = account(r["id_token"]?.jsonPrimitive?.contentOrNull) ?: "Microsoft 365"
        preferenze.edit().putString("tenant", tenant).putString("client", client).putString("account", chi).apply()
        accesso = r["access_token"]!!.jsonPrimitive.content to System.currentTimeMillis() + ((r["expires_in"]?.jsonPrimitive?.intOrNull ?: 3600) - 120) * 1000L
        _stato.value = Stato.Collegato(chi)
    }

    private fun spiega(r: JsonObject): String {
        val d = r["error_description"]?.jsonPrimitive?.contentOrNull ?: r["error"]?.jsonPrimitive?.contentOrNull ?: "accesso non riuscito"
        return when {
            "AADSTS7000218" in d -> "Nella registrazione dell'app su Entra va attivato «Allow public client flows» (accesso con codice)."
            "AADSTS65001" in d -> "Manca il consenso al permesso Files.ReadWrite.AppFolder: va dato dall'IT nell'app su Entra."
            "AADSTS53003" in d -> "Accesso bloccato da un criterio di accesso condizionale dell'azienda."
            else -> d.lineSequence().first()
        }
    }

    private suspend fun token(): String = withContext(Dispatchers.IO) {
        accesso?.takeIf { System.currentTimeMillis() < it.second }?.let { return@withContext it.first }
        val tenant = preferenze.getString("tenant", null) ?: error("OneDrive non collegato")
        val client = preferenze.getString("client", null) ?: error("OneDrive non collegato")
        val rinnovo = Cassaforte.leggi(preferenze, "rinnovo") ?: error("OneDrive non collegato")
        val r = form("https://login.microsoftonline.com/$tenant/oauth2/v2.0/token", mapOf(
            "grant_type" to "refresh_token", "client_id" to client, "refresh_token" to rinnovo, "scope" to SCOPI))
        if (r["access_token"] == null) {
            _stato.value = Stato.Errore("Accesso a OneDrive scaduto: accedi di nuovo. ${spiega(r)}")
            error(spiega(r))
        }
        salva(r, tenant, client)
        accesso!!.first
    }

    // ---------------------------------------------------------------- OneDrive

    private fun url(percorso: String, suffisso: String = "") =
        "$GRAPH/me/drive/special/approot:/${percorso.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }}:$suffisso"

    /** Carica (o sostituisce) un file nella cartella dell'app. Oltre 4 MB a blocchi, come chiede OneDrive. */
    suspend fun carica(percorso: String, dati: ByteArray) = withContext(Dispatchers.IO) {
        if (dati.size <= 4 * 1024 * 1024) {
            val (codice, risposta) = http("PUT", url(percorso, "/content"), dati, "application/octet-stream", token())
            check(codice in 200..201) { "OneDrive ha risposto $codice: ${risposta.decodeToString().take(200)}" }
            return@withContext
        }
        val corpo = """{"item":{"@microsoft.graph.conflictBehavior":"replace"}}""".toByteArray()
        val (codice, risposta) = http("POST", url(percorso, "/createUploadSession"), corpo, "application/json", token())
        check(codice == 200) { "OneDrive ha risposto $codice" }
        val indirizzo = Json.parseToJsonElement(risposta.decodeToString()).jsonObject["uploadUrl"]!!.jsonPrimitive.content
        var da = 0
        while (da < dati.size) {
            val a = minOf(da + BLOCCO, dati.size)
            val (c, _) = http("PUT", indirizzo, dati.copyOfRange(da, a), "application/octet-stream", null,
                mapOf("Content-Range" to "bytes $da-${a - 1}/${dati.size}"))
            check(c in 200..202) { "OneDrive ha risposto $c" }
            da = a
        }
    }

    // ---------------------------------------------------------------- HTTP

    private fun form(indirizzo: String, campi: Map<String, String>): JsonObject {
        val corpo = campi.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }.toByteArray()
        val (_, risposta) = http("POST", indirizzo, corpo, "application/x-www-form-urlencoded", null)
        return runCatching { Json.parseToJsonElement(risposta.decodeToString()).jsonObject }.getOrElse { JsonObject(emptyMap()) }
    }

    private fun http(metodo: String, indirizzo: String, corpo: ByteArray?, tipo: String?, token: String?,
                     extra: Map<String, String> = emptyMap()): Pair<Int, ByteArray> {
        val c = URL(indirizzo).openConnection() as HttpURLConnection
        try {
            c.requestMethod = metodo
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            tipo?.let { c.setRequestProperty("Content-Type", it) }
            extra.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (corpo != null) {
                c.doOutput = true
                c.setFixedLengthStreamingMode(corpo.size)
                c.outputStream.use { it.write(corpo) }
            }
            val codice = c.responseCode
            val dati = (if (codice in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            return codice to dati
        } finally {
            c.disconnect()
        }
    }
}
