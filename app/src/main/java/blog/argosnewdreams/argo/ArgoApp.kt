package blog.argosnewdreams.argo

import blog.argosnewdreams.argo.esporta.Esportatore
import blog.argosnewdreams.argo.ponte.ErrorePonte
import blog.argosnewdreams.argo.ponte.Ponte
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.util.Log
import blog.argosnewdreams.argo.elaborazione.Elaborazione
import blog.argosnewdreams.argo.elaborazione.ServizioElaborazione
import blog.argosnewdreams.argo.modello.Archivio
import blog.argosnewdreams.argo.modello.StatoIncontro
import blog.argosnewdreams.argo.registrazione.RegistrazioneInCorso
import blog.argosnewdreams.argo.trascrizione.ModelloLocale
import blog.argosnewdreams.argo.live.ModelloLive
import blog.argosnewdreams.argo.live.SessioneLive
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Contenitore delle poche cose condivise: archivio, impostazioni, registrazione, elaborazione. */
class ArgoApp : Application() {

    /** Un errore in un lavoro di sottofondo finisce nel Logcat (tag Argo), non chiude l'app. */
    private val rete = CoroutineExceptionHandler { _, errore -> Log.e("Argo", "Errore in un lavoro di sottofondo", errore) }
    val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + rete)
    lateinit var archivio: Archivio
        private set
    lateinit var impostazioni: Impostazioni
        private set
    lateinit var elaborazione: Elaborazione
        private set
    lateinit var registrazione: RegistrazioneInCorso
        private set
    lateinit var modelloLocale: ModelloLocale
        private set
    lateinit var modelloLive: ModelloLive
        private set
    /** Argo Live (laboratorio): una conversazione per tutta l'app, anche con la schermata chiusa. */
    lateinit var live: SessioneLive
        private set
    /** Ponte con Argo sul computer (rete locale, cifrato, come Argo per iPhone). */
    lateinit var ponte: Ponte
        private set
    /** Ponte inverso: il computer viene a prendere gli incontri (vedi [ServerTelefono]). */
    lateinit var serverTelefono: blog.argosnewdreams.argo.ponte.ServerTelefono
        private set
    @Volatile private var inPrimoPiano = false

    /** Da MainActivity: con Argo in primo piano il telefono si lascia trovare dal computer. */
    fun primoPiano(si: Boolean) {
        inPrimoPiano = si
        aggiornaServerTelefono()
    }

    fun aggiornaServerTelefono() {
        val serve = inPrimoPiano && (ponte.abbinamento.value != null || ponte.attesaInversa() != null)
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            if (serve) serverTelefono.avvia() else serverTelefono.ferma()
        }
    }

    /** Incontri pronti da consegnare al computer, con qualunque Ponte. */
    private fun incontriPronti() = archivio.incontri.value.filter {
        it.inviatoAdArgo == null && it.id !in elaborazione.fasi.value &&
            (it.stato == StatoIncontro.TRASCRITTO || it.stato == StatoIncontro.COMPLETATO)
    }

    /** Dati del server del telefono da dare al computer all'abbinamento. */
    fun datiTelefono(): kotlinx.serialization.json.JsonObject? = runCatching {
        kotlinx.serialization.json.buildJsonObject {
            put("id", kotlinx.serialization.json.JsonPrimitive(serverTelefono.id))
            put("impronta", kotlinx.serialization.json.JsonPrimitive(serverTelefono.impronta()))
            put("porta", kotlinx.serialization.json.JsonPrimitive(serverTelefono.porta))
        }
    }.getOrNull()

    /** Riserva OneDrive del Ponte (quando telefono e computer non si vedono in rete locale). */
    lateinit var oneDrive: blog.argosnewdreams.argo.ponte.OneDriveTelefono
        private set

    /** Lascia su OneDrive, cifrati, gli incontri pronti. Restituisce quanti. */
    private suspend fun inviaConOneDrive(pronti: List<blog.argosnewdreams.argo.modello.Incontro>): Int {
        val hash = ponte.hashSegreto() ?: return 0
        val cartella = java.io.File(cacheDir, "ponte-onedrive").apply { deleteRecursively(); mkdirs() }
        var n = 0
        for (incontro in pronti) {
            val zip = kotlinx.coroutines.withContext(Dispatchers.IO) {
                Esportatore.pacchetto(incontro, archivio.cartellaFoto(incontro.id), cartella, nomeApp)
            }
            try {
                val percorso = "argo-ponte/${serverTelefono.id}/incontri/${incontro.id}.argo"
                val dati = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    blog.argosnewdreams.argo.ponte.OneDriveTelefono.cifra(zip.readBytes(), hash, percorso)
                }
                oneDrive.carica(percorso, dati)
            } finally {
                zip.delete()
            }
            archivio.aggiorna(incontro.id) { it.copy(inviatoAdArgo = System.currentTimeMillis()) }
            n++
        }
        return n
    }

    /** Voci note scelte su Argo desktop (arrivano dal Ponte). */
    lateinit var voci: blog.argosnewdreams.argo.voci.ArchivioAnagrafe
        private set

    val nomeApp: String get() = Testi.t(R.string.nome_app_versione, BuildConfig.VERSION_NAME)

    private val sincronizzazione = kotlinx.coroutines.sync.Mutex()

    /**
     * Ponte: se il computer abbinato risponde, gli manda gli incontri pronti (trascritti o con relazione) non ancora
     * inviati. Silenziosa se il computer non c'è. Restituisce il messaggio da mostrare, o null.
     */
    suspend fun sincronizzaPonte(manuale: Boolean = false): String? {
        if (ponte.abbinamento.value == null) return null
        if (!sincronizzazione.tryLock()) return null
        try {
            ponte.stato()
            // Prima le voci note (servono alle prossime elaborazioni), poi gli incontri pronti
            val (anagrafe, spento) = ponte.scaricaAnagrafe()
            when {
                anagrafe != null -> runCatching { voci.importa(anagrafe) }
                spento -> voci.elimina()
            }
            val pronti = incontriPronti()
            val cartella = java.io.File(cacheDir, "ponte").apply { deleteRecursively(); mkdirs() }
            for (incontro in pronti) {
                val zip = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    Esportatore.pacchetto(incontro, archivio.cartellaFoto(incontro.id), cartella, nomeApp)
                }
                try {
                    ponte.inviaPacchetto(zip)
                } finally {
                    zip.delete()
                }
                archivio.aggiorna(incontro.id) { it.copy(inviatoAdArgo = System.currentTimeMillis()) }
            }
            ponte.segnaSincronizzazione()
            val nome = ponte.abbinamento.value?.nome ?: ""
            return when {
                pronti.size == 1 -> Testi.t(R.string.ponte_inviato_uno, nome)
                pronti.size > 1 -> Testi.t(R.string.ponte_inviati, pronti.size, nome)
                manuale -> Testi.t(R.string.ponte_niente_da_inviare, nome)
                else -> null
            }
        } catch (e: ErrorePonte) {
            // Computer non raggiungibile in rete locale: riserva OneDrive, se collegata
            if (e.irraggiungibile && oneDrive.collegato) {
                val pronti = incontriPronti()
                val n = runCatching { inviaConOneDrive(pronti) }.getOrElse { errore -> return if (manuale) errore.message else null }
                if (n > 0 || manuale) return Testi.t(R.string.onedrive_inviati, n)
            }
            return when {
                e.irraggiungibile && !manuale -> null
                // Firewall del computer chiuso: col Ponte inverso è lui a venire a prendere gli incontri
                e.irraggiungibile && serverTelefono.attivo -> Testi.t(R.string.ponte_attendo_computer, ponte.abbinamento.value?.nome ?: "")
                else -> e.message
            }
        } catch (e: Exception) {
            return e.message ?: e.javaClass.simpleName
        } finally {
            sincronizzazione.unlock()
        }
    }

    override fun onCreate() {
        super.onCreate()
        RegistroCrash.installa(this)   // per primo: anche un errore qui sotto resta leggibile al riavvio
        Testi.installa(this)
        archivio = Archivio(filesDir)
        impostazioni = Impostazioni(this)
        modelloLocale = ModelloLocale(this, ambito)
        voci = blog.argosnewdreams.argo.voci.ArchivioAnagrafe(this)
        elaborazione = Elaborazione(archivio, impostazioni, modelloLocale, assets, ambito, voci)
        registrazione = RegistrazioneInCorso(this, archivio, elaborazione, ambito)
        modelloLive = ModelloLive(this, ambito)
        live = SessioneLive(this, archivio, modelloLive, modelloLocale, ambito)
        ponte = Ponte(this)
        oneDrive = blog.argosnewdreams.argo.ponte.OneDriveTelefono(this)
        serverTelefono = blog.argosnewdreams.argo.ponte.ServerTelefono(this, ponte, object : blog.argosnewdreams.argo.ponte.ServerTelefono.Servizi {
            override fun pronti() = incontriPronti().map { it.id to it.titoloMostrato }
            override fun pacchetto(id: String): java.io.File? {
                val incontro = archivio.cerca(id) ?: return null
                val cartella = java.io.File(cacheDir, "ponte-inverso").apply { mkdirs() }
                return Esportatore.pacchetto(incontro, archivio.cartellaFoto(id), cartella, nomeApp)
            }
            override fun ricevuto(id: String) {
                kotlinx.coroutines.runBlocking { archivio.aggiorna(id) { it.copy(inviatoAdArgo = System.currentTimeMillis()) } }
            }
            override fun anagrafe(dati: ByteArray?) {
                if (dati == null) voci.elimina() else runCatching { voci.importa(dati) }
            }
            override fun nomeTelefono(): String =
                android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
                    ?: "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
            override fun versione() = BuildConfig.VERSION_NAME
        })
        ambito.launch { ponte.abbinamento.collect { aggiornaServerTelefono() } }
        ambito.launch { ponte.attesa.collect { aggiornaServerTelefono(); serverTelefono.aggiornaAnnuncio() } }
        creaCanaleNotifiche()
        // Elaborazione in corso → servizio in primo piano con la fase nell'avviso; finita → via.
        ambito.launch {
            elaborazione.fasi.collect { fasi ->
                if (fasi.isEmpty()) {
                    ServizioElaborazione.ferma(this@ArgoApp)
                    sincronizzaPonte()   // un incontro appena pronto parte subito, se il computer c'è
                }
                else ServizioElaborazione.aggiorna(this@ArgoApp, fasi.values.first())
            }
        }

        ambito.launch(Dispatchers.IO) {
            runCatching { archivio.carica() }.onFailure { Log.e("Argo", "Archivio non leggibile", it) }
            // Un incontro rimasto «in elaborazione» (app chiusa a metà) riparte da dove era.
            archivio.incontri.value
                .filter { it.stato == StatoIncontro.IN_ELABORAZIONE || it.stato == StatoIncontro.REGISTRATO }
                .forEach { elaborazione.avvia(it.id) }
        }
    }

    /** Cambio della lingua del telefono o di Argo: testi fuori dalle schermate e nomi degli avvisi nella nuova lingua. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        Testi.configurazioneCambiata()
        creaCanaleNotifiche()
    }

    /** Chiamata anche quando cambia la lingua: ricreare un canale esistente ne aggiorna solo nome e descrizione. */
    fun creaCanaleNotifiche() {
        val canale = NotificationChannel(CANALE_REGISTRAZIONE, Testi.t(R.string.canale_registrazione), NotificationManager.IMPORTANCE_LOW).apply {
            description = Testi.t(R.string.canale_registrazione_desc)
            setShowBadge(false)
        }
        val canaleElaborazione = NotificationChannel(CANALE_ELABORAZIONE, Testi.t(R.string.canale_elaborazione), NotificationManager.IMPORTANCE_LOW).apply {
            description = Testi.t(R.string.canale_elaborazione_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(canale, canaleElaborazione))
    }

    companion object {
        const val CANALE_REGISTRAZIONE = "registrazione"
        const val CANALE_ELABORAZIONE = "elaborazione"
    }
}
