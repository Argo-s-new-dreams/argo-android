package blog.argosnewdreams.argo.ponte

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/**
 * Ponte inverso: quando il computer non accetta connessioni in entrata (firewall aziendale, rete «Pubblica»),
 * è lui a cercare il telefono e a scaricare gli incontri. Il telefono tiene aperto, solo mentre Argo è in primo
 * piano, un piccolo server HTTPS in rete locale e si annuncia con DNS-SD («_argotelefono._tcp», id nel TXT).
 *
 * Sicurezza
 * - Il certificato del telefono è generato nel Keystore (la chiave non esce); il computer lo riconosce per
 *   impronta SHA-256, ricevuta all'abbinamento.
 * - Il computer si presenta con l'hash SHA-256 del segreto del Ponte (Authorization: Bearer): è ciò che conserva.
 * - Abbinamento senza connessioni verso il computer: il telefono che ha inquadrato il QR resta «in attesa»; il
 *   computer gli manda HMAC-SHA256(codice del QR, impronta del certificato del telefono che vede). Il codice non
 *   viaggia mai e la prova vale solo per quel certificato: chi si mette in mezzo non la può riusare.
 */
class ServerTelefono(
    private val context: Context,
    private val ponte: Ponte,
    private val servizi: Servizi,
) {
    /** Ciò che il server chiede all'app. Chiamato su thread di rete. */
    interface Servizi {
        fun pronti(): List<Pair<String, String>>          // id → titolo degli incontri da consegnare
        fun pacchetto(id: String): File?                  // zip dell'incontro (il server lo cancella dopo l'invio)
        fun ricevuto(id: String)
        fun anagrafe(dati: ByteArray?)                    // null = il computer ha spento il riconoscimento
        fun nomeTelefono(): String
        fun versione(): String
    }

    companion object {
        const val SERVIZIO = "_argotelefono._tcp"
        const val PORTA = 47322
        private const val ALIAS = "argo_telefono_tls"
        private const val TAG = "ArgoPonte"
        private const val MASSIMO_CORPO = 8 * 1024 * 1024

        fun hmacHex(chiave: String, messaggio: String): String {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(chiave.toByteArray(), "HmacSHA256")) }
            return mac.doFinal(messaggio.toByteArray()).joinToString("") { "%02x".format(it) }
        }

        fun sha256Hex(testo: String): String =
            MessageDigest.getInstance("SHA-256").digest(testo.toByteArray()).joinToString("") { "%02x".format(it) }

        /** Confronto in tempo costante. */
        fun uguali(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    }

    private val preferenze = context.getSharedPreferences("ponte", Context.MODE_PRIVATE)

    /** Id stabile del telefono (non identifica il dispositivo fuori da Argo). */
    val id: String
        get() = preferenze.getString("id_telefono", null) ?: UUID.randomUUID().toString().also {
            preferenze.edit().putString("id_telefono", it).apply()
        }

    @Volatile private var socket: SSLServerSocket? = null
    @Volatile var porta: Int = PORTA
        private set
    private var annuncio: NsdManager.RegistrationListener? = null
    private val lavoratori = Executors.newCachedThreadPool()

    // ---------------------------------------------------------------- identità TLS

    private fun certificato(): Pair<X509Certificate, PrivateKey> {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!ks.containsAlias(ALIAS)) {
            val generatore = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            val adesso = System.currentTimeMillis()
            generatore.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=Argo telefono"))
                    .setCertificateSerialNumber(BigInteger.valueOf(adesso))
                    .setCertificateNotBefore(Date(adesso - 86_400_000L))
                    .setCertificateNotAfter(Date(adesso + 20L * 365 * 86_400_000L))
                    .build(),
            )
            generatore.generateKeyPair()
        }
        val voce = ks.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
        return voce.certificate as X509Certificate to voce.privateKey
    }

    /** Impronta del certificato del telefono, base64url senza «=» (come quella del computer nel QR). */
    fun impronta(): String = PinningPonte.impronta(certificato().first.encoded)

    private fun contestoTls(): SSLContext {
        val (cert, chiave) = certificato()
        val gestore = object : X509ExtendedKeyManager() {
            override fun getClientAliases(t: String?, i: Array<out Principal>?) = null
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = null
            override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf(ALIAS)
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?) = ALIAS
            override fun chooseEngineServerAlias(t: String?, i: Array<out Principal>?, e: javax.net.ssl.SSLEngine?) = ALIAS
            override fun getCertificateChain(a: String?) = arrayOf(cert)
            override fun getPrivateKey(a: String?) = chiave
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(gestore), null, null) }
    }

    // ---------------------------------------------------------------- ciclo di vita

    val attivo: Boolean get() = socket != null

    /** Apre il server e l'annuncio. Da chiamare quando Argo va in primo piano, se c'è un abbinamento o un'attesa. */
    @Synchronized
    fun avvia() {
        if (socket != null) { annuncia(); return }
        val s = runCatching {
            val fabbrica = contestoTls().serverSocketFactory
            runCatching { fabbrica.createServerSocket(PORTA) }.getOrElse { fabbrica.createServerSocket(0) } as SSLServerSocket
        }.getOrElse { Log.w(TAG, "Server del telefono non avviato", it); return }
        s.enabledProtocols = s.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
        socket = s
        porta = s.localPort
        Thread({
            while (true) {
                val c = runCatching { s.accept() as SSLSocket }.getOrNull() ?: break
                lavoratori.execute { gestisci(c) }
            }
        }, "argo-telefono").apply { isDaemon = true }.start()
        annuncia()
    }

    @Synchronized
    fun ferma() {
        togliAnnuncio()
        runCatching { socket?.close() }
        socket = null
    }

    private fun annuncia() {
        togliAnnuncio()
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Argo ${servizi.nomeTelefono()}".take(60)
            serviceType = SERVIZIO
            port = porta
            setAttribute("id", id)
            setAttribute("attesa", if (ponte.attesaInversa() != null) "1" else "0")
        }
        val ascoltatore = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.w(TAG, "Annuncio non riuscito: $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) = Unit
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, ascoltatore); annuncio = ascoltatore }
    }

    private fun togliAnnuncio() {
        val a = annuncio ?: return
        annuncio = null
        runCatching { context.getSystemService(NsdManager::class.java)?.unregisterService(a) }
    }

    /** L'attesa di abbinamento è cambiata: l'annuncio dice al computer se cercarci. */
    fun aggiornaAnnuncio() { if (socket != null) annuncia() }

    // ---------------------------------------------------------------- HTTP minimo

    private class Richiesta(val metodo: String, val percorso: String, val intestazioni: Map<String, String>, val corpo: ByteArray)

    private fun gestisci(c: SSLSocket) {
        c.use { sock ->
            runCatching {
                sock.soTimeout = 30_000
                val ingresso = BufferedInputStream(sock.inputStream)
                val r = leggi(ingresso) ?: return
                instrada(r, sock.outputStream)
            }.onFailure { Log.d(TAG, "Richiesta interrotta: ${it.javaClass.simpleName}") }
        }
    }

    private fun leggiRiga(i: InputStream): String? {
        val b = StringBuilder()
        while (true) {
            val c = i.read()
            if (c < 0) return if (b.isEmpty()) null else b.toString()
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            if (b.length > 8192) return null
            b.append(c.toChar())
        }
    }

    private fun leggi(i: InputStream): Richiesta? {
        val prima = leggiRiga(i)?.split(" ") ?: return null
        if (prima.size < 2) return null
        val intestazioni = HashMap<String, String>()
        while (true) {
            val riga = leggiRiga(i) ?: return null
            if (riga.isEmpty()) break
            val due = riga.indexOf(':')
            if (due > 0) intestazioni[riga.substring(0, due).trim().lowercase()] = riga.substring(due + 1).trim()
            if (intestazioni.size > 50) return null
        }
        val lunghezza = intestazioni["content-length"]?.toIntOrNull() ?: 0
        if (lunghezza !in 0..MASSIMO_CORPO) return null
        val corpo = ByteArray(lunghezza)
        var letti = 0
        while (letti < lunghezza) {
            val n = i.read(corpo, letti, lunghezza - letti)
            if (n < 0) return null
            letti += n
        }
        return Richiesta(prima[0], prima[1], intestazioni, corpo)
    }

    private fun rispondi(o: OutputStream, codice: Int, corpo: ByteArray, tipo: String = "application/json; charset=utf-8") {
        val stato = when (codice) { 200 -> "OK"; 401 -> "Unauthorized"; 403 -> "Forbidden"; 404 -> "Not Found"; else -> "Error" }
        o.write("HTTP/1.1 $codice $stato\r\nContent-Type: $tipo\r\nContent-Length: ${corpo.size}\r\nConnection: close\r\n\r\n".toByteArray())
        o.write(corpo)
        o.flush()
    }

    private fun json(o: OutputStream, codice: Int, testo: String) = rispondi(o, codice, testo.toByteArray())
    private fun errore(o: OutputStream, codice: Int, messaggio: String) =
        json(o, codice, buildJsonObject { put("errore", messaggio) }.toString())

    private fun autorizzato(r: Richiesta): Boolean {
        val atteso = ponte.hashSegreto() ?: return false
        val dato = r.intestazioni["authorization"]?.removePrefix("Bearer ")?.trim() ?: return false
        return uguali(atteso, dato)
    }

    private fun instrada(r: Richiesta, o: OutputStream) {
        when {
            r.metodo == "GET" && r.percorso == "/v1/stato" -> json(o, 200, buildJsonObject {
                put("id", id); put("nome", servizi.nomeTelefono()); put("versione", servizi.versione())
                put("protocollo", 1); put("attesa", ponte.attesaInversa() != null)
            }.toString())

            r.metodo == "POST" && r.percorso == "/v1/abbina-inverso" -> {
                val attesa = ponte.attesaInversa() ?: return errore(o, 403, "Nessun abbinamento in attesa sul telefono")
                val d = runCatching { Json.parseToJsonElement(r.corpo.decodeToString()).jsonObject }.getOrNull()
                    ?: return errore(o, 400, "Richiesta non valida")
                val prova = d["prova"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val improntaPc = d["impronta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val segreto = d["segreto"]?.jsonPrimitive?.contentOrNull.orEmpty()
                // Il computer giusto conosce il codice del QR e ha visto il nostro certificato; deve essere quello del QR
                if (!uguali(prova, hmacHex(attesa.codice, impronta())) || !uguali(improntaPc, attesa.impronta) || segreto.length < 20) {
                    return errore(o, 403, "Prova non valida: rigenera il QR su Argo")
                }
                ponte.completaInverso(attesa, segreto, d["nome"]?.jsonPrimitive?.contentOrNull, d["id"]?.jsonPrimitive?.contentOrNull)
                aggiornaAnnuncio()
                json(o, 200, buildJsonObject { put("id", id); put("nome", servizi.nomeTelefono()); put("impronta", impronta()) }.toString())
            }

            !autorizzato(r) -> errore(o, 401, "Computer non abbinato")

            r.metodo == "GET" && r.percorso == "/v1/incontri" -> json(o, 200, buildJsonArray {
                servizi.pronti().forEach { (id, titolo) -> add(buildJsonObject { put("id", id); put("titolo", titolo) }) }
            }.toString())

            r.metodo == "GET" && r.percorso.startsWith("/v1/incontri/") -> {
                val idIncontro = r.percorso.removePrefix("/v1/incontri/")
                if (servizi.pronti().none { it.first == idIncontro }) return errore(o, 404, "Incontro non disponibile")
                val zip = servizi.pacchetto(idIncontro) ?: return errore(o, 404, "Incontro non disponibile")
                try { rispondi(o, 200, zip.readBytes(), "application/zip") } finally { zip.delete() }
            }

            r.metodo == "POST" && r.percorso.startsWith("/v1/incontri/") && r.percorso.endsWith("/ricevuto") -> {
                servizi.ricevuto(r.percorso.removePrefix("/v1/incontri/").removeSuffix("/ricevuto"))
                ponte.segnaSincronizzazione()
                json(o, 200, """{"ok":true}""")
            }

            r.metodo == "PUT" && r.percorso == "/v1/anagrafe" -> { servizi.anagrafe(r.corpo); json(o, 200, """{"ok":true}""") }
            r.metodo == "DELETE" && r.percorso == "/v1/anagrafe" -> { servizi.anagrafe(null); json(o, 200, """{"ok":true}""") }

            else -> errore(o, 404, "Servizio sconosciuto")
        }
    }
}
