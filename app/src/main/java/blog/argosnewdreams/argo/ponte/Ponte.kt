package blog.argosnewdreams.argo.ponte

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import blog.argosnewdreams.argo.R
import blog.argosnewdreams.argo.Testi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet6Address
import java.net.SocketTimeoutException
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume

/**
 * Ponte Argo per Android: lo stesso canale di Argo per iPhone verso Argo sul computer (argo-ai/app/ponte.py).
 * - Abbinamento: il QR di Argo sul computer (Incontri › Collega telefono) con indirizzi, porta, impronta del
 *   certificato e codice monouso.
 * - Ogni connessione è HTTPS e accetta solo il certificato con quell'impronta (pinning): niente cloud,
 *   niente autorità esterne.
 * - Il segreto ricevuto all'abbinamento è cifrato con una chiave del Keystore di Android, solo su questo telefono.
 * - Su un'altra rete gli indirizzi cambiano: se quelli salvati non rispondono, il telefono cerca il computer in rete
 *   locale (mDNS/DNS-SD, servizio «_argoponte._tcp») per id, e ogni /v1/stato aggiorna indirizzi e porta.
 */
@Serializable
data class AbbinamentoPonte(
    val nome: String,
    val porta: Int,
    val indirizzi: List<String>,
    /** SHA-256 del certificato del computer, base64url senza «=». */
    val impronta: String,
    val collegato: Long,
    val ultimaSincronizzazione: Long? = null,
    val id: String? = null,
    /** App Entra del computer per la riserva OneDrive (identificativi pubblici, dal QR). */
    val tenant: String? = null,
    val client: String? = null,
)

class ErrorePonte(messaggio: String, val irraggiungibile: Boolean = false) : Exception(messaggio)

/** Contenuto del QR: «argo-ponte:» + JSON {v, n, p, h, f, c, i}. */
data class ContenutoQR(val nome: String, val porta: Int, val indirizzi: List<String>, val impronta: String, val codice: String, val id: String?,
                       val tenant: String? = null, val client: String? = null) {
    companion object {
        fun leggi(testo: String): ContenutoQR? {
            if (!testo.startsWith("argo-ponte:")) return null
            return runCatching {
                val o = Json.parseToJsonElement(testo.removePrefix("argo-ponte:")).jsonObject
                if (o["v"]?.jsonPrimitive?.intOrNull != 1) return null
                ContenutoQR(
                    nome = o["n"]!!.jsonPrimitive.content,
                    porta = o["p"]!!.jsonPrimitive.intOrNull!!,
                    indirizzi = o["h"]!!.jsonArray.map { it.jsonPrimitive.content },
                    impronta = o["f"]!!.jsonPrimitive.content,
                    codice = o["c"]!!.jsonPrimitive.content,
                    id = o["i"]?.jsonPrimitive?.contentOrNull,
                    tenant = o["t"]?.jsonPrimitive?.contentOrNull,
                    client = o["a"]?.jsonPrimitive?.contentOrNull,
                )
            }.getOrNull()
        }
    }
}

class Ponte(private val context: Context) {

    private val preferenze = context.getSharedPreferences("ponte", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _abbinamento = MutableStateFlow(leggiAbbinamento())
    val abbinamento: StateFlow<AbbinamentoPonte?> = _abbinamento.asStateFlow()

    private fun leggiAbbinamento(): AbbinamentoPonte? =
        preferenze.getString("abbinamento", null)?.let { runCatching { json.decodeFromString<AbbinamentoPonte>(it) }.getOrNull() }

    private fun salvaAbbinamento(nuovo: AbbinamentoPonte?) {
        _abbinamento.value = nuovo
        preferenze.edit {
            if (nuovo == null) remove("abbinamento") else putString("abbinamento", json.encodeToString(AbbinamentoPonte.serializer(), nuovo))
        }
    }

    // ---------------------------------------------------------------- abbinamento

    /**
     * Abbinamento con il QR. [telefono] = id, impronta e porta del server del telefono (Ponte inverso): il computer
     * li conserva per venire a prendere gli incontri se un giorno il firewall gli blocca le connessioni in entrata.
     */
    suspend fun abbina(testoQR: String, nomeTelefono: String, telefono: JsonObject? = null): AbbinamentoPonte {
        val qr = ContenutoQR.leggi(testoQR) ?: throw ErrorePonte(Testi.t(R.string.ponte_qr_non_valido))
        var nuovo = AbbinamentoPonte(qr.nome, qr.porta, qr.indirizzi, qr.impronta, System.currentTimeMillis(), id = qr.id,
            tenant = qr.tenant, client = qr.client)
        val corpo = buildJsonObject {
            put("codice", qr.codice); put("nome", nomeTelefono)
            telefono?.let { put("telefono", it) }
        }.toString()
        val (risposta, indirizzo) = richiesta("POST", "/v1/abbina", corpo.toByteArray(), "application/json", null, nuovo, 10_000)
        val esito = Json.parseToJsonElement(risposta.decodeToString()).jsonObject
        val segreto = esito["segreto"]?.jsonPrimitive?.contentOrNull ?: throw ErrorePonte(Testi.t(R.string.ponte_risposta))
        Cassaforte.salva(preferenze, segreto)
        nuovo = nuovo.copy(nome = esito["nome"]?.jsonPrimitive?.contentOrNull ?: qr.nome,
            indirizzi = listOf(indirizzo) + qr.indirizzi.filter { it != indirizzo })
        salvaAbbinamento(nuovo)
        return nuovo
    }

    fun scollega() {
        salvaAbbinamento(null)
        Cassaforte.elimina(preferenze)
        _attesa.value = null
    }

    // ---------------------------------------------------------------- abbinamento inverso

    /** QR inquadrato ma computer irraggiungibile: il telefono aspetta che sia il computer a cercarlo (5 minuti). */
    data class AttesaInversa(val qr: ContenutoQR, val scadenza: Long) {
        val codice get() = qr.codice
        val impronta get() = qr.impronta
    }

    private val _attesa = MutableStateFlow<AttesaInversa?>(null)
    val attesa: StateFlow<AttesaInversa?> = _attesa.asStateFlow()

    fun attesaInversa(): AttesaInversa? = _attesa.value?.takeIf { System.currentTimeMillis() < it.scadenza }

    fun iniziaAttesa(testoQR: String): AttesaInversa? {
        val qr = ContenutoQR.leggi(testoQR) ?: return null
        return AttesaInversa(qr, System.currentTimeMillis() + 5 * 60_000L).also { _attesa.value = it }
    }

    fun annullaAttesa() { _attesa.value = null }

    /** Il computer ha dimostrato di conoscere il codice del QR: si salva l'abbinamento come quello normale. */
    @Synchronized
    fun completaInverso(attesa: AttesaInversa, segreto: String, nomeComputer: String?, idComputer: String?) {
        Cassaforte.salva(preferenze, segreto)
        salvaAbbinamento(AbbinamentoPonte(nomeComputer?.take(60) ?: attesa.qr.nome, attesa.qr.porta, attesa.qr.indirizzi,
            attesa.qr.impronta, System.currentTimeMillis(), id = idComputer ?: attesa.qr.id,
            tenant = attesa.qr.tenant, client = attesa.qr.client))
        _attesa.value = null
    }

    /** Ciò che il computer presenta al telefono: l'hash del segreto (sul computer resta solo quello). */
    fun hashSegreto(): String? = Cassaforte.leggi(preferenze)?.let { ServerTelefono.sha256Hex(it) }

    // ---------------------------------------------------------------- servizi

    /** Prova veloce: il computer risponde? Aggiorna indirizzi e porta. */
    suspend fun stato(): JsonObject {
        val (dati, _) = richiestaAutenticata("GET", "/v1/stato", null, null, 4_000)
        return Json.parseToJsonElement(dati.decodeToString()).jsonObject
    }

    suspend fun inviaPacchetto(zip: File) {
        richiestaAutenticata("POST", "/v1/incontri", zip.readBytes(), "application/zip", 300_000)
    }

    /** Voci scelte sul computer (Voci › Per telefono). null se non ce ne sono; [spento] se il riconoscimento è spento lì. */
    suspend fun scaricaAnagrafe(): Pair<ByteArray?, Boolean> = try {
        richiestaAutenticata("GET", "/v1/anagrafe", null, null, 20_000).first to false
    } catch (e: ErrorePonte) {
        when {
            e.irraggiungibile -> throw e
            e.message?.contains("Riconoscimento delle voci spento") == true -> null to true
            else -> null to false   // nessuna voce scelta o senza consenso, Argo desktop vecchio
        }
    }

    fun segnaSincronizzazione() {
        _abbinamento.value?.let { salvaAbbinamento(it.copy(ultimaSincronizzazione = System.currentTimeMillis())) }
    }

    // ---------------------------------------------------------------- rete

    private suspend fun richiestaAutenticata(metodo: String, percorso: String, corpo: ByteArray?, tipo: String?, attesa: Int): Pair<ByteArray, String> {
        var abb = _abbinamento.value ?: throw ErrorePonte(Testi.t(R.string.ponte_non_collegato))
        val segreto = Cassaforte.leggi(preferenze) ?: throw ErrorePonte(Testi.t(R.string.ponte_non_collegato))
        val esito = try {
            richiesta(metodo, percorso, corpo, tipo, segreto, abb, attesa)
        } catch (e: ErrorePonte) {
            if (!e.irraggiungibile) throw e
            // Altra rete o altra porta: si cerca il computer in rete locale e si riprova una volta.
            val (host, porta) = ScopertaPonte.trova(context, abb.id, abb.nome) ?: throw e
            abb = abb.copy(porta = porta, indirizzi = listOf(host) + abb.indirizzi.filter { it != host })
            salvaAbbinamento(abb)
            richiesta(metodo, percorso, corpo, tipo, segreto, abb, attesa)
        }
        // L'indirizzo che ha risposto va in cima; /v1/stato porta indirizzi, porta e id di adesso.
        var aggiornato = abb.copy(indirizzi = listOf(esito.second) + abb.indirizzi.filter { it != esito.second })
        if (percorso == "/v1/stato") runCatching {
            val o = Json.parseToJsonElement(esito.first.decodeToString()).jsonObject
            val h = o["h"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            if (h.isNotEmpty()) {
                val nuovi = h.filter { it != esito.second }
                aggiornato = aggiornato.copy(indirizzi = (listOf(esito.second) + nuovi + aggiornato.indirizzi.filter { it !in nuovi && it != esito.second }).take(6))
            }
            o["p"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }?.let { aggiornato = aggiornato.copy(porta = it) }
            if (aggiornato.id == null) o["id"]?.jsonPrimitive?.contentOrNull?.let { aggiornato = aggiornato.copy(id = it) }
        }
        if (aggiornato != abb) salvaAbbinamento(aggiornato)
        return esito
    }

    /** Prova gli indirizzi del computer in ordine; restituisce corpo della risposta e indirizzo che ha risposto. */
    private suspend fun richiesta(metodo: String, percorso: String, corpo: ByteArray?, tipo: String?, segreto: String?,
                                  verso: AbbinamentoPonte, attesa: Int): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(PinningPonte(verso.impronta)), null) }
        for (indirizzo in verso.indirizzi) {
            val host = if (indirizzo.contains(":") && !indirizzo.startsWith("[")) "[$indirizzo]" else indirizzo
            val connessione = runCatching { URL("https://$host:${verso.porta}$percorso").openConnection() as HttpsURLConnection }.getOrNull() ?: continue
            try {
                connessione.sslSocketFactory = ssl.socketFactory
                // L'identità del computer è l'impronta del certificato (controllata da PinningPonte), non il nome:
                // gli indirizzi della rete locale cambiano e il certificato non li può elencare tutti.
                connessione.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
                connessione.requestMethod = metodo
                val breve = metodo == "GET" && percorso == "/v1/stato"
                connessione.connectTimeout = if (breve) 4_000 else minOf(attesa, 8_000)
                connessione.readTimeout = if (breve) 4_000 else attesa
                tipo?.let { connessione.setRequestProperty("Content-Type", it) }
                segreto?.let { connessione.setRequestProperty("Authorization", "Bearer $it") }
                if (corpo != null) {
                    connessione.doOutput = true
                    connessione.setFixedLengthStreamingMode(corpo.size)
                    connessione.outputStream.use { it.write(corpo) }
                }
                val codice = connessione.responseCode
                val dati = (if (codice in 200..299) connessione.inputStream else connessione.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
                if (codice !in 200..299) {
                    val motivo = runCatching { Json.parseToJsonElement(dati.decodeToString()).jsonObject["errore"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                    throw ErrorePonte(motivo ?: Testi.t(R.string.ponte_errore_http, codice))
                }
                return@withContext dati to indirizzo
            } catch (e: ErrorePonte) {
                throw e
            } catch (e: Exception) {
                // Indirizzo non raggiungibile, oppure certificato diverso dall'atteso (non è il tuo Argo): il prossimo.
                if (e !is java.io.IOException && e !is SSLException && e !is SocketTimeoutException) throw e
                continue
            } finally {
                connessione.disconnect()
            }
        }
        throw ErrorePonte(Testi.t(R.string.ponte_irraggiungibile), irraggiungibile = true)
    }
}

/** Accetta solo il certificato con l'impronta ricevuta dal QR. */
class PinningPonte(private val impronta: String) : X509TrustManager {
    override fun checkServerTrusted(catena: Array<out X509Certificate>?, tipo: String?) {
        val foglia = catena?.firstOrNull() ?: throw java.security.cert.CertificateException("nessun certificato")
        if (impronta(foglia.encoded) != impronta) throw java.security.cert.CertificateException("certificato diverso da quello abbinato")
    }
    override fun checkClientTrusted(catena: Array<out X509Certificate>?, tipo: String?) =
        throw java.security.cert.CertificateException("non usato")
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        /** SHA-256 del certificato in base64url senza «=», come in ponte.py e nell'app iPhone. */
        fun impronta(der: ByteArray): String =
            java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(der))
    }
}

/** Il segreto del Ponte, cifrato con una chiave AES del Keystore di Android che non lascia il telefono. */
object Cassaforte {
    /** Ogni uso ha la sua chiave AES nel Keystore: «segreto» (Ponte) resta «argo_ponte» per compatibilità. */
    private fun alias(nome: String) = if (nome == "segreto") "argo_ponte" else "argo_$nome"

    private fun chiave(nome: String): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias(nome), null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generatore = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generatore.init(KeyGenParameterSpec.Builder(alias(nome), KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build())
        return generatore.generateKey()
    }

    fun salva(preferenze: android.content.SharedPreferences, valore: String, nome: String = "segreto") {
        val cifra = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, chiave(nome)) }
        val dati = cifra.iv + cifra.doFinal(valore.toByteArray())
        preferenze.edit { putString(nome, Base64.encodeToString(dati, Base64.NO_WRAP)) }
    }

    fun leggi(preferenze: android.content.SharedPreferences, nome: String = "segreto"): String? = runCatching {
        val dati = Base64.decode(preferenze.getString(nome, null) ?: return null, Base64.NO_WRAP)
        val cifra = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, chiave(nome), GCMParameterSpec(128, dati, 0, 12)) }
        cifra.doFinal(dati, 12, dati.size - 12).decodeToString()
    }.getOrNull()

    fun elimina(preferenze: android.content.SharedPreferences, nome: String = "segreto") {
        preferenze.edit { remove(nome) }
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias(nome)) }
    }
}

/** Ritrova Argo sul computer in rete locale (DNS-SD, «_argoponte._tcp»), per id o, negli abbinamenti di prima, per nome. */
object ScopertaPonte {
    private const val SERVIZIO = "_argoponte._tcp"

    suspend fun trova(context: Context, id: String?, nome: String, attesaMs: Long = 6_000): Pair<String, Int>? =
        withTimeoutOrNull(attesaMs) { cerca(context, id, nome) }

    @Suppress("DEPRECATION") // resolveService: su Android 12-13 non c'è alternativa; su 14+ funziona ancora
    private suspend fun cerca(context: Context, id: String?, nome: String): Pair<String, Int>? = suspendCancellableCoroutine { cont ->
        val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as android.net.wifi.WifiManager
        val multicast = wifi.createMulticastLock("argo-ponte").apply { setReferenceCounted(false); acquire() }
        var finito = false
        lateinit var ascolto: NsdManager.DiscoveryListener
        fun fine(valore: Pair<String, Int>?) {
            if (finito) return
            finito = true
            runCatching { nsd.stopServiceDiscovery(ascolto) }
            runCatching { multicast.release() }
            if (cont.isActive) cont.resume(valore)
        }
        ascolto = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(tipo: String) {}
            override fun onDiscoveryStopped(tipo: String) {}
            override fun onStartDiscoveryFailed(tipo: String, codice: Int) { fine(null) }
            override fun onStopDiscoveryFailed(tipo: String, codice: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onServiceFound(info: NsdServiceInfo) {
                if (finito) return
                if (id == null && info.serviceName != "Argo $nome") return
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, codice: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val txt = info.attributes["id"]?.decodeToString()
                        if (id != null && txt != id) return
                        val host = (if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstOrNull { it !is Inet6Address } ?: info.hostAddresses.firstOrNull() else info.host)
                            ?: return
                        val testo = host.hostAddress?.substringBefore('%') ?: return
                        fine(testo to info.port)
                    }
                })
            }
        }
        cont.invokeOnCancellation { fine(null) }
        runCatching { nsd.discoverServices(SERVIZIO, NsdManager.PROTOCOL_DNS_SD, ascolto) }.onFailure { fine(null) }
    }
}
