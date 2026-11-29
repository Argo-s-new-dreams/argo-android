package blog.argosnewdreams.argo.live

import blog.argosnewdreams.argo.modello.AzioneCRM
import blog.argosnewdreams.argo.modello.Incontro
import blog.argosnewdreams.argo.modello.Segmento
import blog.argosnewdreams.argo.modello.StatoIncontro
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Peppino, l'assistente a voce di Taccuino Plus (laboratorio): «Peppino, prendi nota!». Vive dentro Argo Live.
 * Stessa regia di `RegiaTacc` su iPhone, stesse frasi e stesse istruzioni per il modello:
 *
 * 1. «Mi parli di una registrazione?» → sì: Peppino elenca le ultime tre (nome, giorno, ora) e l'utente sceglie per
 *    numero o per nome, oppure dice «altre». No: dettatura libera.
 * 2. L'utente detta cosa caricare nel CRM; Peppino risponde breve e chiede i dati che mancano.
 * 3. «Metti in coda» (o «è tutto», o una frase di chiusura): Peppino ricava le azioni con il modello, le legge e
 *    chiede conferma. Sì → il dialogo diventa un incontro con le azioni (azioni.json nel pacchetto), che il
 *    computer fa confermare prima di scrivere in Dynamics. Il telefono non scrive mai nel CRM.
 *
 * Tutto locale (Gemma 4 E2B, contesto di 2048 token): della registrazione scelta va al modello solo il riassunto
 * o, se manca, l'ultimo pezzo di trascrizione. Nessuna dipendenza da Android: la provano i test.
 */
class RegiaPeppino(
    val lingua: String,
    incontri: List<Incontro>,
    private val adesso: () -> Long = System::currentTimeMillis,
    private val zona: ZoneId = ZoneId.systemDefault(),
) {
    enum class Passo { CHIEDE_REGISTRAZIONE, SCELTA_REGISTRAZIONE, SUGGERIMENTI, DIALOGO, CONFERMA, ALLEGA }

    data class Registrazione(val id: String, val titolo: String, val creata: Long, val contesto: String, val trascrizione: String = "")

    data class Turno(val chi: String, val testo: String)

    sealed interface Mossa {
        /** Frase fissa da dire. */
        data class Di(val testo: String) : Mossa
        /** Il testo dell'utente va al modello (dialogo). */
        data class Modello(val testo: String) : Mossa
        /** Apre il dialogo con nuove istruzioni; poi dice la frase o passa la domanda al modello. */
        data class NuovoDialogo(val istruzioni: String, val poi: String, val domanda: String?) : Mossa
        /** Ricava le azioni con il modello. */
        data object Estrai : Mossa
        /** Registrazione scelta: il modello propone azioni dal suo contenuto (poi [leggiSuggerimenti]). */
        data class Suggerisci(val istruzioni: String) : Mossa
        /** Salva in coda, poi dice la frase. */
        data class Salva(val testo: String) : Mossa
    }

    var passo = Passo.CHIEDE_REGISTRAZIONE
        private set
    var scelta: Registrazione? = null
        private set
    private val elenco: List<Registrazione> = incontri
        .filter { it.riferimentoPeppino == null && it.azioniCRM.isEmpty() && it.haTrascrizione }
        .sortedByDescending { it.creata }
        .take(30)
        .map { Registrazione(it.id, it.titoloMostrato, it.creata, contesto(it), it.segmenti.joinToString(" ") { s -> s.testo }) }
    private var pagina = 0
    val turni = mutableListOf<Turno>()
    var proposte: List<AzioneCRM> = emptyList()
        private set
    /** Azioni suggerite da Peppino in base alla registrazione: in attesa di sì, poi accettate. */
    var suggerite: List<AzioneCRM> = emptyList()
        private set
    var accettate: List<AzioneCRM> = emptyList()
        private set
    private val inizio = adesso()

    /** Ci sono parole dell'utente non ancora messe in coda. */
    val dialogoAperto: Boolean get() = (turni.any { it.chi == IO } || accettate.isNotEmpty()) && passo != Passo.CONFERMA && passo != Passo.ALLEGA

    /** Niente di dettato da far leggere al modello: l'estrazione usa solo le azioni suggerite e accettate. */
    val dettatoVuoto: Boolean get() = turni.none { it.chi == IO }

    /** Si parte senza registrazioni sul telefono: subito dettatura libera. */
    val partenzaLibera: Boolean get() = elenco.isEmpty()

    fun benvenuto(): String = if (elenco.isEmpty()) frase(Frase.BENVENUTO_SENZA_REGISTRAZIONI) else frase(Frase.BENVENUTO)

    fun avviaDialogoLibero(): Mossa {
        passo = Passo.DIALOGO
        return Mossa.NuovoDialogo(istruzioniDialogo(null), frase(Frase.COSA_METTIAMO), null)
    }

    fun ascolta(detto: String): Mossa {
        val testo = normalizza(detto)
        when (passo) {
            Passo.CHIEDE_REGISTRAZIONE -> {
                if (e(testo, SI)) {
                    if (elenco.isEmpty()) return avviaDialogoLibero()
                    passo = Passo.SCELTA_REGISTRAZIONE
                    pagina = 0
                    return Mossa.Di(elencoDaDire())
                }
                if (e(testo, NO)) return avviaDialogoLibero()
                // Né sì né no: forse sta già dettando. Si parte in dettatura libera con quello che ha detto.
                passo = Passo.DIALOGO
                turni += Turno(IO, detto)
                return Mossa.NuovoDialogo(istruzioniDialogo(null), "", detto)
            }
            Passo.SCELTA_REGISTRAZIONE -> {
                if (contiene(testo, ALTRE)) {
                    pagina++
                    if (pagina * 3 >= elenco.size) pagina = 0
                    return Mossa.Di(elencoDaDire())
                }
                if (e(testo, NO)) return avviaDialogoLibero()
                val trovata = sceglie(testo) ?: return Mossa.Di(frase(Frase.NON_HO_CAPITO_QUALE))
                scelta = trovata
                passo = Passo.SUGGERIMENTI
                return Mossa.Suggerisci(ISTRUZIONI_SUGGERIMENTI)
            }
            Passo.SUGGERIMENTI -> {
                passo = Passo.DIALOGO
                val tiene = e(testo, SI)
                if (tiene) accettate = accettate + suggerite
                suggerite = emptyList()
                if (tiene || e(testo, NO)) {
                    return Mossa.NuovoDialogo(istruzioniConMemoria(), frase(if (tiene) Frase.TENUTE else Frase.COSA_METTIAMO), null)
                }
                // Né sì né no: sta già dettando (i suggerimenti non li tengo)
                aggiungi(detto)
                return Mossa.NuovoDialogo(istruzioniConMemoria(escludiUltimo = true), "", detto)
            }
            Passo.DIALOGO -> {
                if (contiene(testo, IN_CODA) || (comandoChiusura(detto) && dialogoAperto)) {
                    return if (!dettatoVuoto || accettate.isNotEmpty()) Mossa.Estrai else Mossa.Di(frase(Frase.NIENTE_DA_METTERE))
                }
                aggiungi(detto)
                return Mossa.Modello(detto)
            }
            Passo.CONFERMA -> {
                if (e(testo, SI) || contiene(testo, IN_CODA)) {
                    // Con una registrazione scelta, prima di salvare chiede se allegare la sua relazione
                    if (scelta != null) {
                        passo = Passo.ALLEGA
                        return Mossa.Di(frase(Frase.ALLEGA_RELAZIONE))
                    }
                    return salvaInCoda()
                }
                passo = Passo.DIALOGO
                proposte = emptyList()
                if (e(testo, NO)) return Mossa.Di(frase(Frase.COSA_CAMBIO))
                aggiungi(detto)
                return Mossa.Modello(detto)
            }
            Passo.ALLEGA -> {
                if (e(testo, SI)) allegaRelazione()
                return salvaInCoda()
            }
        }
    }

    private fun salvaInCoda(): Mossa {
        val n = proposte.size
        return Mossa.Salva(if (n == 1) frase(Frase.MESSA_IN_CODA_UNA) else frase(Frase.MESSE_IN_CODA).replace("%d", "$n"))
    }

    /** La relazione dell'incontro come nota sul record (la scrive il computer, che ha la relazione). */
    private fun allegaRelazione() {
        val r = scelta ?: return
        val destinatario = proposte.firstOrNull { it.destinatario.isNotEmpty() }?.destinatario
            ?: proposte.firstOrNull()?.campi?.filterKeys { it in CHIAVI_DESTINATARIO }.orEmpty()
        proposte = proposte + AzioneCRM(
            tipo = "relazione.allega",
            riepilogo = frase(Frase.RIEPILOGO_RELAZIONE).replace("%@", r.titolo),
            destinatario = destinatario,
            campi = mapOf("titolo" to frase(Frase.TITOLO_RELAZIONE).replace("%@", r.titolo)),
        )
    }

    /** Una domanda sull'incontro («cosa gli ho detto sul costo?») resta nel dialogo ma non va all'estrazione. */
    private fun aggiungi(detto: String) {
        turni += Turno(if (domanda(detto)) DOMANDA else IO, detto)
    }

    /** Il modello ha risposto nel dialogo. */
    fun risposta(testo: String) {
        val pulito = testo.trim()
        if (pulito.isNotEmpty()) turni += Turno(PEPPINO, pulito)
    }

    // Elenco delle registrazioni

    private fun elencoDaDire(): String {
        val blocco = elenco.drop(pagina * 3).take(3)
        val voci = blocco.mapIndexed { indice, r -> "${numeri(lingua)[indice]}, ${r.titolo}, ${quando(r.creata)}" }.joinToString("; ")
        return frase(Frase.ELENCO).replace("%@", voci)
    }

    private fun sceglie(testo: String): Registrazione? {
        val blocco = elenco.drop(pagina * 3).take(3)
        ORDINALI.forEachIndexed { indice, parole ->
            if (indice < blocco.size && parole.any { parola(testo, it) }) return blocco[indice]
        }
        // Per nome: la registrazione il cui titolo ha più parole in comune con quello che ha detto
        val dette = testo.split(" ").filter { it.length > 2 }.toSet()
        val migliore = elenco.maxByOrNull { r -> normalizza(r.titolo).split(" ").toSet().intersect(dette).size } ?: return null
        return if (normalizza(migliore.titolo).split(" ").toSet().intersect(dette).isNotEmpty()) migliore else null
    }

    private fun quando(millis: Long): String {
        val locale = Locale.forLanguageTag(lingua)
        val momento = Instant.ofEpochMilli(millis).atZone(zona)
        val oggi = Instant.ofEpochMilli(adesso()).atZone(zona).toLocalDate()
        val ora = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(momento)
        val prefisso = when (momento.toLocalDate()) {
            oggi -> mapOf("it" to "oggi alle", "en" to "today at", "es" to "hoy a las", "de" to "heute um")
            oggi.minusDays(1) -> mapOf("it" to "ieri alle", "en" to "yesterday at", "es" to "ayer a las", "de" to "gestern um")
            else -> null
        }
        return prefisso?.get(lingua.take(2))?.let { "$it $ora" }
            ?: DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(momento)
    }

    // Suggerimenti dalla registrazione scelta

    fun richiestaSuggerimenti(): String = buildString {
        append("OGGI: ${LocalDate.ofInstant(Instant.ofEpochMilli(adesso()), zona)}\n")
        val r = scelta ?: return@buildString
        append("INCONTRO: ${r.titolo}\n${r.contesto.take(900)}\n")
        if (r.trascrizione.isNotBlank()) append("TRASCRIZIONE (ultima parte):\n${r.trascrizione.takeLast(900)}")
    }

    /** Legge le azioni suggerite dal modello. Ritorna la frase da dire (suggerimenti o «cosa mettiamo?»). */
    fun leggiSuggerimenti(risposta: String): String {
        val titolo = scelta?.titolo.orEmpty()
        suggerite = azioni(risposta).take(4)
        if (suggerite.isEmpty()) {
            passo = Passo.DIALOGO
            return frase(Frase.PARLIAMO_DI).replace("%@", titolo)
        }
        passo = Passo.SUGGERIMENTI
        return frase(Frase.SUGGERISCO).replace("%T", titolo).replace("%@", suggerite.joinToString("; ") { it.riepilogo })
    }

    /**
     * Passaggi della trascrizione che c'entrano con quello che l'utente ha appena detto (per le domande
     * «cosa gli ho detto sui costi?»): finestre di testo con più parole in comune, sinonimi semplici per costi e tempi.
     */
    fun passaggi(detto: String, massimo: Int = 600): String {
        val testo = scelta?.trascrizione.orEmpty()
        if (testo.isBlank()) return ""
        val chiavi = radici(detto).toMutableSet()
        if (chiavi.any { it in RADICI_COSTO }) chiavi += RADICI_COSTO
        if (chiavi.any { it in RADICI_TEMPI }) chiavi += RADICI_TEMPI
        if (chiavi.isEmpty()) return ""
        val frasi = testo.split(Regex("(?<=[.!?])\\s+")).filter { it.isNotBlank() }
        val punteggi = frasi.mapIndexed { i, f -> i to radici(f).count { it in chiavi } }.filter { it.second > 0 }
            .sortedByDescending { it.second }
        val scelte = sortedSetOf<Int>()
        var lunghezza = 0
        for ((i, _) in punteggi) {
            if (lunghezza + frasi[i].length > massimo) break
            scelte += i; lunghezza += frasi[i].length
        }
        return scelte.joinToString(" … ") { frasi[it] }
    }

    // Estrazione delle azioni

    /** Testo da dare al modello per ricavare le azioni: data di oggi, registrazione scelta, parole dell'utente. */
    fun richiestaEstrazione(): String = buildString {
        append("OGGI: ${LocalDate.ofInstant(Instant.ofEpochMilli(adesso()), zona)}\n")
        scelta?.let { append("INCONTRO: ${it.titolo}\n${it.contesto.take(600)}\n") }
        val detto = turni.filter { it.chi == IO }.joinToString("\n") { it.testo }
        append("DETTATO DALL'UTENTE:\n" + detto.takeLast(1500))
    }

    /** Legge la risposta del modello (un array JSON) e prepara le azioni. Ritorna la frase di riepilogo da dire. */
    fun leggiEstrazione(risposta: String): String {
        // Le azioni dettate vincono su quelle suggerite dello stesso tipo e della stessa persona o azienda
        val dettate = azioni(risposta)
        val restano = accettate.filter { s -> dettate.none { d -> d.tipo == s.tipo && chi(d) == chi(s) } }
        proposte = restano + dettate
        if (proposte.isEmpty()) {
            passo = Passo.DIALOGO
            return frase(Frase.NESSUNA_AZIONE)
        }
        passo = Passo.CONFERMA
        return frase(Frase.RIEPILOGO).replace("%d", "${proposte.size}").replace("%@", proposte.joinToString("; ") { it.riepilogo })
    }

    /** Il dialogo diventa un incontro con le azioni da confermare sul computer. Lo salva chi chiama. */
    fun salva(): Incontro {
        val titolo = scelta?.let { frase(Frase.TITOLO_SU).replace("%@", it.titolo) } ?: frase(Frase.TITOLO_LIBERO)
        val incontro = Incontro(
            creata = inizio,
            titolo = titolo,
            lingua = lingua,
            durata = (adesso() - inizio) / 1000.0,
            segmenti = turni.mapIndexed { i, t ->
                Segmento(inizio = i.toDouble(), fine = i + 1.0, testo = t.testo, parlante = if (t.chi == IO) "P1" else "P2")
            },
            nomiParlanti = mapOf("P1" to frase(Frase.IO), "P2" to "Peppino"),
            stato = StatoIncontro.TRASCRITTO,
            motoreTrascrizione = "Argo Live · Peppino",
            azioniCRM = proposte,
            riferimentoPeppino = scelta?.id,
        )
        turni.clear()
        proposte = emptyList()
        accettate = emptyList()
        passo = Passo.DIALOGO
        return incontro
    }

    // Istruzioni per il modello

    fun istruzioniDialogo(contesto: Registrazione?): String {
        val base = when (lingua.take(2)) {
            "en" -> "You are Peppino, the voice assistant of Argo Notebook. The user is often driving and tells you what to record in the CRM (Dynamics 365 Sales): new or updated leads, opportunities, notes, calls to make, lost deals. The user dictates in several sentences: reply with ONE very short sentence (for example «Got it.» or «Got it, anything else?»), never repeat or summarise what they said, no lists, no markdown, no emoji. Ask at most one question, only if an essential detail is missing (company, call-back date, amount) and it was not said earlier in the conversation. Never say you have saved anything: when the user is done they say «queue it»."
            "es" -> "Eres Peppino, el asistente de voz de Argo Cuaderno. El usuario a menudo conduce y te dice qué registrar en el CRM (Dynamics 365 Sales): clientes potenciales nuevos o actualizados, oportunidades, notas, llamadas, oportunidades perdidas. El usuario dicta en varias frases: responde con UNA frase muy corta (por ejemplo «Anotado.» o «Anotado, ¿algo más?»), no repitas ni resumas lo que dijo, sin listas, sin markdown, sin emojis. Haz como mucho una pregunta, solo si falta un dato esencial (empresa, fecha de la llamada, importe) que no se haya dicho antes en la conversación. Nunca digas que has guardado algo: cuando termina, el usuario dice «ponlo en cola»."
            "de" -> "Du bist Peppino, der Sprachassistent von Argo Notizbuch. Der Nutzer fährt oft Auto und sagt dir, was ins CRM (Dynamics 365 Sales) soll: neue oder geänderte Leads, Verkaufschancen, Notizen, Rückrufe, verlorene Geschäfte. Der Nutzer diktiert in mehreren Sätzen: Antworte mit EINEM sehr kurzen Satz (zum Beispiel «Notiert.» oder «Notiert, noch etwas?»), wiederhole oder fasse nicht zusammen, was er gesagt hat, ohne Listen, ohne Markdown, ohne Emojis. Stelle höchstens eine Frage, nur wenn eine wichtige Angabe fehlt (Firma, Datum des Rückrufs, Betrag) und sie vorher im Gespräch nicht genannt wurde. Sag nie, dass du etwas gespeichert hast: Wenn er fertig ist, sagt der Nutzer «in die Warteschlange»."
            else -> "Sei Peppino, l'assistente a voce di Argo Taccuino. L'utente spesso guida e ti dice cosa registrare nel CRM (Dynamics 365 Sales): lead nuovi o aggiornati, opportunità, note, telefonate da fare, trattative perse. L'utente detta in più frasi: rispondi con UNA frase brevissima (per esempio «Segnato.» o «Segnato, altro?»), non ripetere e non riassumere quello che ha detto, senza elenchi, senza markdown, senza emoji. Fai al massimo una domanda, solo se manca un dato essenziale (azienda, data del richiamo, importo) che non è stato detto prima nella conversazione. Non dire mai di aver salvato qualcosa: quando ha finito, l'utente dice «metti in coda»."
        }
        contesto ?: return base
        return base + " " + frase(Frase.REGOLA_DOMANDE) + "\n\n" + frase(Frase.CONTESTO_INCONTRO).replace("%@", contesto.titolo) + "\n" + contesto.contesto.take(1000)
    }

    /**
     * Istruzioni del dialogo con quello che è stato detto finora. Peppino riparte da qui a ogni frase dell'utente
     * (conversazione nuova, così non si sfora il contesto di 2048 token) e dopo l'estrazione: non perde il filo
     * e non richiede dati già detti. [escludiUltimo]: l'ultima frase dell'utente va come messaggio, non qui.
     */
    fun istruzioniConMemoria(escludiUltimo: Boolean = false): String {
        val passati = turni.toMutableList()
        val ultimo = passati.lastOrNull()?.takeIf { it.chi != PEPPINO }
        if (escludiUltimo && ultimo != null) passati.removeAt(passati.lastIndex)
        var testo = istruzioniDialogo(scelta)
        if (accettate.isNotEmpty()) testo += "\n\n" + frase(Frase.GIA_ACCETTATE) + " " + accettate.joinToString("; ") { it.riepilogo }
        if (passati.isNotEmpty()) {
            var storia = passati.joinToString("\n") { (if (it.chi == PEPPINO) "Peppino" else frase(Frase.IO)) + ": " + it.testo }
            if (storia.length > 1000) storia = "…" + storia.takeLast(1000)
            testo += "\n\n" + frase(Frase.FINORA) + "\n" + storia
        }
        // Passaggi della registrazione che c'entrano con l'ultima frase (per rispondere alle domande sull'incontro)
        val brani = ultimo?.let { passaggi(it.testo) }.orEmpty()
        if (brani.isNotEmpty()) testo += "\n\n" + frase(Frase.PASSAGGI) + "\n«" + brani + "»"
        return testo
    }

    enum class Frase {
        BENVENUTO, BENVENUTO_SENZA_REGISTRAZIONI, ELENCO, NON_HO_CAPITO_QUALE, PARLIAMO_DI, COSA_METTIAMO, RIEPILOGO,
        NESSUNA_AZIONE, MESSE_IN_CODA, MESSA_IN_CODA_UNA, COSA_CAMBIO, NIENTE_DA_METTERE, TITOLO_SU, TITOLO_LIBERO, IO,
        CONTESTO_INCONTRO, ESTRAGGO, FINORA, SUGGERISCO, TENUTE, ALLEGA_RELAZIONE, RIEPILOGO_RELAZIONE, TITOLO_RELAZIONE,
        GIA_ACCETTATE, PASSAGGI, REGOLA_DOMANDE, GUARDO,
    }

    fun frase(f: Frase): String {
        val indice = mapOf("it" to 0, "en" to 1, "es" to 2, "de" to 3)[lingua.take(2)] ?: 0
        return FRASI.getValue(f)[indice]
    }

    companion object {
        const val IO = "io"
        const val PEPPINO = "peppino"
        /** Domanda dell'utente sull'incontro: resta nel dialogo, non va all'estrazione delle azioni. */
        const val DOMANDA = "domanda"

        /** Suggerimenti dalla registrazione: stesse azioni dell'estrazione, ma dal contenuto dell'incontro. */
        val ISTRUZIONI_SUGGERIMENTI = """
            You read a summary and transcript of a sales meeting and suggest the follow-up CRM actions for Dynamics 365 Sales. Output ONLY a JSON array (at most 4 items), no other text.
            Each item has "tipo" (one of: lead.crea, lead.aggiorna, contatto.aggiorna, opportunita.crea, opportunita.aggiorna, nota.crea, attivita.crea), "riepilogo" (one short sentence in the language of the meeting), "frase" (the words of the meeting it comes from) and only the useful keys among:
            nome, cognome, azienda, ruolo, email, telefono, argomento, descrizione, valore_stimato (number, euro), data_chiusura_stimata (YYYY-MM-DD), titolo, testo, tipo_attivita ("telefonata" or "task"), oggetto, scadenza (YYYY-MM-DD).
            Suggest only what the meeting clearly supports: a promised call back or deadline becomes attivita.crea with scadenza computed from OGGI; a discussed deal with an amount becomes opportunita.crea (for a range use the middle value). Never invent names, emails, numbers or dates. If nothing fits output [].
        """.trimIndent()

        private val PAROLE_DOMANDA = listOf("cosa", "quanto", "quanti", "quando", "come", "chi", "quale", "ricordami", "ricordo",
            "what", "how", "when", "who", "remind", "qué", "cuánto", "cuándo", "cómo", "recuerdo", "was", "wie", "wann", "wer", "erinnere")

        /** «Cosa gli ho detto sul costo?», «non mi ricordo quando…»: una domanda, non un dato da caricare. */
        fun domanda(detto: String): Boolean {
            val t = normalizza(detto)
            if (detto.trim().endsWith("?")) return true
            val prima = t.substringBefore(' ')
            return prima in PAROLE_DOMANDA || t.contains("non mi ricordo") || t.contains("ricordami") || t.contains("i don't remember")
        }

        private val RADICI_COSTO = setOf("cost", "prez", "euro", "mila", "budg", "spes", "offe", "stim", "pric", "quan", "prec", "kost", "preis")
        private val RADICI_TEMPI = setOf("quan", "temp", "sett", "mesi", "mese", "gior", "entr", "dura", "when", "week", "mont", "time", "sema", "wann", "woch", "zeit")
        private val VUOTE = setOf("cosa", "come", "sono", "abbi", "sull", "dell", "nell", "dett", "rico", "ques", "quel", "anch", "però", "perc")

        /** Radici di quattro lettere delle parole lunghe (confronto alla buona, senza dizionario). */
        fun radici(testo: String): Set<String> =
            normalizza(testo).split(" ").map { it.trim('\'') }.filter { it.length >= 4 }.map { it.take(4) }.filter { it !in VUOTE }.toSet()

        private fun chi(a: AzioneCRM): String = normalizza(a.destinatario["azienda"] ?: a.campi["azienda"] ?: a.destinatario["cognome"] ?: a.campi["cognome"] ?: "")

        /** Istruzioni dell'estrazione: sempre le stesse (in inglese, il modello le segue meglio), valori nella lingua del dialogo. */
        val ISTRUZIONI_ESTRAZIONE = """
            You turn a salesperson's dictation into CRM actions for Dynamics 365 Sales. Output ONLY a JSON array, no other text.
            Each item has "tipo" (one of: lead.crea, lead.aggiorna, lead.squalifica, contatto.aggiorna, opportunita.crea, opportunita.aggiorna, opportunita.chiudi_persa, nota.crea, attivita.crea), "riepilogo" (one short sentence in the user's language), "frase" (the user's words it comes from) and only the useful keys among:
            nome, cognome, azienda, ruolo, email, telefono, cellulare, argomento, descrizione, origine ("fiera" or "altro"), valore_stimato (number, euro), data_chiusura_stimata (YYYY-MM-DD), motivo, opportunita (topic of an existing opportunity), titolo, testo, tipo_attivita ("telefonata" or "task"), oggetto, scadenza (YYYY-MM-DD).
            Rules: lead.crea for a new person met (nome, cognome, azienda, argomento). For actions on an existing person or company put nome, cognome, azienda to identify them. A call back «in two months» becomes attivita.crea with tipo_attivita "telefonata" and scadenza computed from OGGI. A deal lost or cancelled becomes opportunita.chiudi_persa with motivo. Never invent names, emails, numbers or dates that were not said. If nothing should go to the CRM output [].
        """.trimIndent()

        val CHIAVI_DESTINATARIO = listOf("nome", "cognome", "azienda", "email", "opportunita")
        private val CHIAVI_CAMPI = listOf(
            "nome", "cognome", "azienda", "ruolo", "email", "telefono", "cellulare", "argomento", "descrizione",
            "origine", "valore_stimato", "data_chiusura_stimata", "motivo", "titolo", "testo", "tipo_attivita",
            "oggetto", "scadenza",
        )
        private val DATA_ISO = Regex("""\d{4}-\d{2}-\d{2}""")

        /** Dalla risposta del modello (un array JSON, anche con testo intorno) alle azioni valide. */
        fun azioni(risposta: String): List<AzioneCRM> {
            val a = risposta.indexOf('[')
            val b = risposta.lastIndexOf(']')
            if (a < 0 || b <= a) return emptyList()
            val grezze = runCatching { Json.parseToJsonElement(risposta.substring(a, b + 1)) as JsonArray }.getOrNull() ?: return emptyList()
            return grezze.mapNotNull { elemento ->
                val g = elemento as? JsonObject ?: return@mapNotNull null
                fun valore(k: String): String = (g[k] as? JsonPrimitive)?.content?.takeUnless { it == "null" }?.trim().orEmpty()
                val tipo = valore("tipo")
                if (tipo !in AzioneCRM.TIPI) return@mapNotNull null
                val riepilogo = valore("riepilogo").ifEmpty { tipo }
                // Chi crea un lead lo descrive nei campi; chi aggiorna o annota un record lo indica nel destinatario
                val destinatario = if (tipo == "lead.crea") emptyMap()
                else CHIAVI_DESTINATARIO.mapNotNull { k -> valore(k).takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
                val campi = CHIAVI_CAMPI.mapNotNull { k -> valore(k).takeIf { it.isNotEmpty() }?.let { k to it } }.toMap().toMutableMap()
                for (k in listOf("scadenza", "data_chiusura_stimata")) {
                    val data = campi[k] ?: continue
                    // Data non valida: meglio vuota, si mette sul computer
                    if (!DATA_ISO.matches(data) || runCatching { LocalDate.parse(data) }.isFailure) campi.remove(k)
                }
                campi["tipo_attivita"]?.let { if (it != "telefonata" && it != "task") campi["tipo_attivita"] = "task" }
                campi["origine"]?.let { if (it != "fiera" && it != "altro") campi.remove("origine") }
                AzioneCRM(tipo = tipo, riepilogo = riepilogo, destinatario = destinatario, campi = campi, frase = valore("frase"))
            }
        }

        /** Cosa sa Peppino della registrazione: riassunto, contatti, punti chiave, azioni; altrimenti la trascrizione. Corto. */
        fun contesto(incontro: Incontro): String {
            val parti = buildList {
                if (incontro.riassunto.isNotBlank()) add(incontro.riassunto)
                if (incontro.contatti.isNotEmpty()) add(incontro.contatti.joinToString("; ") { it.descrizione })
                if (incontro.puntiChiave.isNotEmpty()) add(incontro.puntiChiave.take(6).joinToString("; "))
                if (incontro.azioni.isNotEmpty()) add(incontro.azioni.take(5).joinToString("; ") { it.testoCompleto })
            }
            val testo = parti.joinToString("\n").ifEmpty { incontro.segmenti.joinToString(" ") { it.testo } }
            return if (testo.length > 1600) testo.takeLast(1600) else testo
        }

        /** Frasi brevi che chiudono la conversazione a voce (anche in auto, senza toccare niente). */
        val FRASI_CHIUSURA = setOf(
            "chiudi", "chiudi argo", "chiudi la conversazione", "fine", "fine conversazione", "basta", "basta così",
            "basta grazie", "stop", "stop argo", "ciao argo", "arrivederci", "a posto così", "abbiamo finito",
            "close", "goodbye", "bye", "bye argo", "goodbye argo", "end conversation", "stop conversation", "that's all",
            "adiós", "adiós argo", "termina", "terminar", "para", "cierra", "fin",
            "tschüss", "tschüss argo", "beenden", "schluss", "stopp", "auf wiedersehen", "das war's",
            "ciao peppino", "chiudi peppino", "stop peppino",
        )

        fun comandoChiusura(testo: String): Boolean {
            val pulito = normalizza(testo)
            return pulito.split(" ").size <= 4 && pulito in FRASI_CHIUSURA
        }

        val SI = setOf(
            "si", "sì", "certo", "ok", "okay", "va bene", "esatto", "volentieri", "yes", "yeah", "yep", "sure", "sí",
            "claro", "vale", "ja", "genau", "klar", "gerne", "conferma", "confermo", "procedi", "sì grazie", "si grazie",
        )
        val NO = setOf("no", "no grazie", "nope", "nein", "nein danke", "no gracias", "niente", "nessuna")
        private val ALTRE = listOf("altre", "altri", "altro", "more", "others", "más", "otras", "mehr", "andere", "weitere")
        private val IN_CODA = listOf(
            "metti in coda", "mettile in coda", "mettilo in coda", "in coda", "è tutto", "ho finito",
            "queue it", "queue them", "that's it", "i'm done", "ponlo en cola", "en cola", "es todo",
            "he terminado", "in die warteschlange", "einreihen", "das ist alles", "fertig",
        )
        private val ORDINALI = listOf(
            listOf("1", "uno", "una", "primo", "prima", "one", "first", "primera", "primero", "eins", "erste", "ersten"),
            listOf("2", "due", "secondo", "seconda", "two", "second", "dos", "segunda", "segundo", "zwei", "zweite", "zweiten"),
            listOf("3", "tre", "terzo", "terza", "three", "third", "tres", "tercera", "tercero", "drei", "dritte", "dritten"),
        )

        fun numeri(lingua: String) = when (lingua.take(2)) {
            "en" -> listOf("one", "two", "three")
            "es" -> listOf("uno", "dos", "tres")
            "de" -> listOf("eins", "zwei", "drei")
            else -> listOf("uno", "due", "tre")
        }

        private val PUNTEGGIATURA = Regex("""[\p{P}&&[^']]""")

        /** Minuscole, senza punteggiatura (tranne l'apostrofo), spazi singoli. */
        fun normalizza(testo: String): String =
            testo.lowercase().replace('’', '\'').replace(PUNTEGGIATURA, "").trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }.joinToString(" ")

        /** La frase intera è una delle risposte (sì/no), al massimo con qualche parola in più all'inizio o in fondo. */
        fun e(testo: String, insieme: Set<String>): Boolean {
            if (testo in insieme) return true
            val parole = testo.split(" ")
            if (parole.size > 4) return false
            val opposto = if (insieme === SI) NO else SI
            return parole.any { it in insieme } && parole.none { it in opposto }
        }

        fun contiene(testo: String, frasi: List<String>) = frasi.any { parola(testo, it) }

        fun parola(testo: String, cercata: String) = " $testo ".contains(" $cercata ")

        private val FRASI: Map<Frase, List<String>> = mapOf(  // it, en, es, de
            Frase.BENVENUTO to listOf(
                "Ciao, sono Peppino. Mi parli di una registrazione? Dimmi sì o no.",
                "Hi, I'm Peppino. Is this about a recording? Say yes or no.",
                "Hola, soy Peppino. ¿Me hablas de una grabación? Di sí o no.",
                "Hallo, ich bin Peppino. Geht es um eine Aufnahme? Sag ja oder nein."),
            Frase.BENVENUTO_SENZA_REGISTRAZIONI to listOf(
                "Ciao, sono Peppino. Dimmi cosa mettiamo nel CRM.",
                "Hi, I'm Peppino. Tell me what goes into the CRM.",
                "Hola, soy Peppino. Dime qué ponemos en el CRM.",
                "Hallo, ich bin Peppino. Sag mir, was ins CRM soll."),
            Frase.ELENCO to listOf(
                "Le ultime: %@. Quale? Dimmi il numero, oppure altre.",
                "The latest: %@. Which one? Say the number, or more.",
                "Las últimas: %@. ¿Cuál? Dime el número, o más.",
                "Die letzten: %@. Welche? Sag die Nummer, oder mehr."),
            Frase.NON_HO_CAPITO_QUALE to listOf(
                "Non ho capito quale. Dimmi uno, due o tre, oppure altre.",
                "I didn't catch which one. Say one, two or three, or more.",
                "No entendí cuál. Di uno, dos o tres, o más.",
                "Ich habe nicht verstanden, welche. Sag eins, zwei oder drei, oder mehr."),
            Frase.PARLIAMO_DI to listOf(
                "Va bene, parliamo di %@. Cosa mettiamo nel CRM?",
                "Okay, let's talk about %@. What goes into the CRM?",
                "Vale, hablemos de %@. ¿Qué ponemos en el CRM?",
                "Gut, reden wir über %@. Was soll ins CRM?"),
            Frase.COSA_METTIAMO to listOf(
                "Ti ascolto: cosa mettiamo nel CRM? Quando hai finito di' metti in coda.",
                "I'm listening: what goes into the CRM? When you're done say queue it.",
                "Te escucho: ¿qué ponemos en el CRM? Cuando termines di ponlo en cola.",
                "Ich höre zu: Was soll ins CRM? Wenn du fertig bist, sag in die Warteschlange."),
            Frase.RIEPILOGO to listOf(
                "Ho capito %d azioni: %@. Le metto in coda? Dimmi sì o no.",
                "I got %d actions: %@. Shall I queue them? Say yes or no.",
                "He entendido %d acciones: %@. ¿Las pongo en cola? Di sí o no.",
                "Ich habe %d Aktionen verstanden: %@. Soll ich sie einreihen? Sag ja oder nein."),
            Frase.NESSUNA_AZIONE to listOf(
                "Non ho trovato niente da mettere nel CRM. Dimmelo in un altro modo?",
                "I found nothing for the CRM. Can you put it another way?",
                "No encontré nada para el CRM. ¿Me lo dices de otra forma?",
                "Ich habe nichts fürs CRM gefunden. Sagst du es anders?"),
            Frase.MESSE_IN_CODA to listOf(
                "Fatto: %d azioni in coda. Le confermi sul computer. Vuoi aggiungere altro?",
                "Done: %d actions queued. You confirm them on the computer. Anything else?",
                "Hecho: %d acciones en cola. Las confirmas en el ordenador. ¿Algo más?",
                "Erledigt: %d Aktionen eingereiht. Du bestätigst sie am Computer. Noch etwas?"),
            Frase.MESSA_IN_CODA_UNA to listOf(
                "Fatto: un'azione in coda. La confermi sul computer. Vuoi aggiungere altro?",
                "Done: one action queued. You confirm it on the computer. Anything else?",
                "Hecho: una acción en cola. La confirmas en el ordenador. ¿Algo más?",
                "Erledigt: eine Aktion eingereiht. Du bestätigst sie am Computer. Noch etwas?"),
            Frase.COSA_CAMBIO to listOf(
                "Va bene, non metto niente in coda. Cosa cambio?",
                "Okay, nothing queued. What should I change?",
                "Vale, no pongo nada en cola. ¿Qué cambio?",
                "Gut, nichts eingereiht. Was soll ich ändern?"),
            Frase.NIENTE_DA_METTERE to listOf(
                "Non mi hai ancora detto niente da mettere nel CRM.",
                "You haven't told me anything for the CRM yet.",
                "Todavía no me has dicho nada para el CRM.",
                "Du hast mir noch nichts fürs CRM gesagt."),
            Frase.TITOLO_SU to listOf("Peppino · %@", "Peppino · %@", "Peppino · %@", "Peppino · %@"),
            Frase.TITOLO_LIBERO to listOf("Peppino · dettatura", "Peppino · dictation", "Peppino · dictado", "Peppino · Diktat"),
            Frase.IO to listOf("Io", "Me", "Yo", "Ich"),
            Frase.CONTESTO_INCONTRO to listOf(
                "L'utente parla di questo incontro registrato, «%@»:",
                "The user is talking about this recorded meeting, «%@»:",
                "El usuario habla de esta reunión grabada, «%@»:",
                "Der Nutzer spricht über diesen aufgenommenen Termin, «%@»:"),
            Frase.FINORA to listOf(
                "Conversazione finora (non chiedere di nuovo dati già detti):",
                "Conversation so far (do not ask again for details already given):",
                "Conversación hasta ahora (no vuelvas a pedir datos ya dichos):",
                "Bisheriges Gespräch (frag nicht erneut nach bereits genannten Angaben):"),
            Frase.SUGGERISCO to listOf(
                "Dalla registrazione «%T» ti suggerisco: %@. Le teniamo? Poi dimmi cosa aggiungere.",
                "From the recording «%T» I suggest: %@. Shall we keep them? Then tell me what to add.",
                "De la grabación «%T» te sugiero: %@. ¿Las mantenemos? Luego dime qué añadir.",
                "Aus der Aufnahme «%T» schlage ich vor: %@. Behalten wir sie? Dann sag mir, was dazu kommt."),
            Frase.TENUTE to listOf(
                "Tenute. Cosa aggiungiamo? Quando hai finito di' metti in coda.",
                "Kept. What shall we add? When you're done say queue it.",
                "Mantenidas. ¿Qué añadimos? Cuando termines di ponlo en cola.",
                "Behalten. Was kommt dazu? Wenn du fertig bist, sag in die Warteschlange."),
            Frase.ALLEGA_RELAZIONE to listOf(
                "Allego anche la relazione dell'incontro nel CRM? Dimmi sì o no.",
                "Shall I also attach the meeting report in the CRM? Say yes or no.",
                "¿Adjunto también el informe de la reunión en el CRM? Di sí o no.",
                "Soll ich auch den Gesprächsbericht im CRM anhängen? Sag ja oder nein."),
            Frase.RIEPILOGO_RELAZIONE to listOf(
                "Allegare la relazione di «%@»", "Attach the report of «%@»", "Adjuntar el informe de «%@»", "Bericht von «%@» anhängen"),
            Frase.TITOLO_RELAZIONE to listOf(
                "Relazione incontro · %@", "Meeting report · %@", "Informe de la reunión · %@", "Gesprächsbericht · %@"),
            Frase.GIA_ACCETTATE to listOf(
                "Azioni già messe da parte (suggerite e accettate):", "Actions already set aside (suggested and accepted):",
                "Acciones ya apartadas (sugeridas y aceptadas):", "Bereits vorgemerkte Aktionen (vorgeschlagen und angenommen):"),
            Frase.PASSAGGI to listOf(
                "Passaggi della registrazione che riguardano l'ultima frase dell'utente:",
                "Passages of the recording about the user's last sentence:",
                "Fragmentos de la grabación sobre la última frase del usuario:",
                "Stellen der Aufnahme zum letzten Satz des Nutzers:"),
            Frase.REGOLA_DOMANDE to listOf(
                "Se l'utente chiede cosa è stato detto nell'incontro (costi, tempi, accordi), rispondi in una o due frasi usando solo i passaggi e il riassunto della registrazione; se non c'è, dillo.",
                "If the user asks what was said in the meeting (costs, timing, agreements), answer in one or two sentences using only the passages and the summary of the recording; if it is not there, say so.",
                "Si el usuario pregunta qué se dijo en la reunión (costes, plazos, acuerdos), responde en una o dos frases usando solo los fragmentos y el resumen de la grabación; si no está, dilo.",
                "Fragt der Nutzer, was im Termin gesagt wurde (Kosten, Zeiten, Absprachen), antworte in ein oder zwei Sätzen nur mit den Stellen und der Zusammenfassung der Aufnahme; steht es nicht drin, sag es."),
            Frase.GUARDO to listOf(
                "Va bene. Un attimo, guardo la registrazione.", "Okay. One moment, I'm looking at the recording.",
                "Vale. Un momento, miro la grabación.", "Gut. Einen Moment, ich schaue mir die Aufnahme an."),
            Frase.ESTRAGGO to listOf(
                "Un attimo, preparo le azioni.", "One moment, preparing the actions.",
                "Un momento, preparo las acciones.", "Einen Moment, ich bereite die Aktionen vor."),
        )
    }
}
