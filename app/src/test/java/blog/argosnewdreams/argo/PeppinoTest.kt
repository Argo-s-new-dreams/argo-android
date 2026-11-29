package blog.argosnewdreams.argo

import blog.argosnewdreams.argo.esporta.Esportatore
import blog.argosnewdreams.argo.live.DivisoreFrasi
import blog.argosnewdreams.argo.live.RegiaPeppino
import blog.argosnewdreams.argo.live.RegiaPeppino.Mossa
import blog.argosnewdreams.argo.modello.AzioneCRM
import blog.argosnewdreams.argo.modello.Incontro
import blog.argosnewdreams.argo.modello.Segmento
import blog.argosnewdreams.argo.modello.StatoIncontro
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.zip.ZipFile

/** Peppino (Taccuino Plus): regia del dialogo, lettura delle azioni dal modello, azioni.json nel pacchetto. */
class PeppinoTest {

    private val zona = ZoneId.of("Europe/Rome")
    private val adesso = ZonedDateTime.of(2026, 11, 29, 10, 0, 0, 0, zona).toInstant().toEpochMilli()

    private fun registrazione(id: String, titolo: String, oreFa: Long, riassunto: String = "") = Incontro(
        id = id,
        creata = adesso - oreFa * 3_600_000,
        titolo = titolo,
        segmenti = listOf(Segmento(0.0, 2.0, "Abbiamo parlato del preventivo")),
        riassunto = riassunto,
        stato = StatoIncontro.COMPLETATO,
    )

    private fun regia(incontri: List<Incontro>) = RegiaPeppino("it-IT", incontri, adesso = { adesso }, zona = zona)

    @Test
    fun `senza registrazioni parte la dettatura libera`() {
        val r = regia(emptyList())
        assertTrue(r.partenzaLibera)
        assertEquals("Ciao, sono Peppino. Dimmi cosa mettiamo nel CRM.", r.benvenuto())
        assertTrue(r.avviaDialogoLibero() is Mossa.NuovoDialogo)
        assertEquals(RegiaPeppino.Passo.DIALOGO, r.passo)
    }

    @Test
    fun `sì elenca le ultime tre e si sceglie per numero`() {
        val r = regia(listOf(
            registrazione("A", "Fiera Rossi", 1, riassunto = "Rossi vuole un'offerta"),
            registrazione("B", "Bianchi Spa", 30),
            registrazione("C", "Verdi", 50),
            registrazione("D", "Neri", 80),
        ))
        assertFalse(r.partenzaLibera)
        val elenco = r.ascolta("Sì, grazie") as Mossa.Di
        assertTrue(elenco.testo, elenco.testo.startsWith("Le ultime: uno, Fiera Rossi, oggi alle 09:00; due, Bianchi Spa, ieri alle"))
        assertFalse(elenco.testo.contains("Neri"))
        assertTrue(r.ascolta("la seconda") is Mossa.Suggerisci)
        assertEquals("B", r.scelta?.id)
        assertTrue(r.richiestaSuggerimenti().contains("INCONTRO: Bianchi Spa"))
        // Nessun suggerimento: si passa al dialogo
        assertEquals("Va bene, parliamo di Bianchi Spa. Cosa mettiamo nel CRM?", r.leggiSuggerimenti("[]"))
        assertTrue(r.istruzioniDialogo(r.scelta).contains("«Bianchi Spa»"))
    }

    @Test
    fun `altre mostra la pagina dopo e il nome basta per scegliere`() {
        val r = regia(listOf(
            registrazione("A", "Fiera Rossi", 1), registrazione("B", "Bianchi", 2),
            registrazione("C", "Verdi", 3), registrazione("D", "Officine Neri", 4),
        ))
        r.ascolta("sì")
        val seconda = r.ascolta("altre") as Mossa.Di
        assertTrue(seconda.testo.contains("uno, Officine Neri"))
        r.ascolta("quella delle officine neri")
        assertEquals("D", r.scelta?.id)
    }

    @Test
    fun `le registrazioni di Peppino non sono nell'elenco`() {
        val dettatura = registrazione("P", "Peppino · dettatura", 1).copy(
            azioniCRM = listOf(AzioneCRM(tipo = "nota.crea", riepilogo = "Nota")),
        )
        assertTrue(regia(listOf(dettatura)).partenzaLibera)
    }

    @Test
    fun `dettatura, metti in coda, conferma e salvataggio`() {
        val r = regia(emptyList())
        r.avviaDialogoLibero()
        assertTrue(r.ascolta("Ho conosciuto Mario Rossi della Rossi Srl") is Mossa.Modello)
        r.risposta("Ricevuto. Vuoi fissare un richiamo?")
        assertTrue(r.ascolta("Mettile in coda") is Mossa.Estrai)
        assertTrue(r.richiestaEstrazione().startsWith("OGGI: 2026-11-29\nDETTATO DALL'UTENTE:\nHo conosciuto Mario Rossi"))
        val riepilogo = r.leggiEstrazione(
            """Ecco: [{"tipo":"lead.crea","riepilogo":"Nuovo lead Mario Rossi","nome":"Mario","cognome":"Rossi","azienda":"Rossi Srl"}]"""
        )
        assertEquals("Ho capito 1 azioni: Nuovo lead Mario Rossi. Le metto in coda? Dimmi sì o no.", riepilogo)
        val salva = r.ascolta("sì") as Mossa.Salva
        assertTrue(salva.testo.startsWith("Fatto: un'azione in coda"))
        val incontro = r.salva()
        assertEquals("Peppino · dettatura", incontro.titolo)
        assertEquals(mapOf("P1" to "Io", "P2" to "Peppino"), incontro.nomiParlanti)
        assertEquals(listOf("P1", "P2"), incontro.segmenti.map { it.parlante })
        assertEquals(1, incontro.azioniCRM.size)
        assertNull(incontro.riferimentoPeppino)
        assertFalse(r.dialogoAperto)
    }

    @Test
    fun `la memoria del dialogo resta dopo un'estrazione fallita`() {
        val r = regia(emptyList())
        r.avviaDialogoLibero()
        r.ascolta("Nuovo lead Mario Rossi della Rossi Srl")
        r.risposta("Segnato.")
        r.ascolta("Opportunità da venticinquemila euro")
        val conUltimo = r.istruzioniConMemoria()
        val senzaUltimo = r.istruzioniConMemoria(escludiUltimo = true)
        assertTrue(conUltimo.contains("Io: Nuovo lead Mario Rossi della Rossi Srl\nPeppino: Segnato.\nIo: Opportunità"))
        assertFalse(senzaUltimo.contains("venticinquemila"))
        assertEquals("Non ho trovato niente da mettere nel CRM. Dimmelo in un altro modo?", r.leggiEstrazione("[]"))
        assertTrue(r.istruzioniConMemoria().contains("Rossi Srl"))
        assertTrue(r.dialogoAperto)
    }

    private fun visita() = Incontro(
        id = "V", creata = adesso - 3_600_000, titolo = "Visita Rossi Automazione", stato = StatoIncontro.COMPLETATO,
        segmenti = listOf(
            Segmento(0.0, 5.0, "Il percorso Frontier Firm ci interessa."),
            Segmento(5.0, 9.0, "Mi dà un'idea dei costi?"),
            Segmento(9.0, 15.0, "A voce siamo tra i venti e i trentamila euro, il numero preciso dopo i questionari."),
            Segmento(15.0, 19.0, "Ci risentiamo tra due settimane per fare il punto."),
        ),
    )

    @Test
    fun `suggerimenti accettati, domanda sull'incontro e relazione allegata`() {
        val r = regia(listOf(visita()))
        r.ascolta("sì")
        assertTrue(r.ascolta("la prima") is Mossa.Suggerisci)
        val frase = r.leggiSuggerimenti(
            """[{"tipo":"attivita.crea","riepilogo":"Telefonata a Rossi Automazione tra due settimane","azienda":"Rossi Automazione","tipo_attivita":"telefonata","scadenza":"2026-12-13"},
               {"tipo":"opportunita.crea","riepilogo":"Opportunità Frontier Firm da 25.000 euro","azienda":"Rossi Automazione","valore_stimato":25000}]"""
        )
        assertTrue(frase, frase.startsWith("Dalla registrazione «Visita Rossi Automazione» ti suggerisco: Telefonata"))
        assertTrue(r.ascolta("sì, tienile") is Mossa.NuovoDialogo)
        assertEquals(2, r.accettate.size)

        // Domanda sull'incontro: va al modello con i passaggi giusti, ma non all'estrazione
        val mossa = r.ascolta("Non mi ricordo cosa gli ho detto sul costo")
        assertTrue(mossa is Mossa.Modello)
        val istruzioni = r.istruzioniConMemoria()
        assertTrue(istruzioni, istruzioni.contains("tra i venti e i trentamila euro"))
        assertTrue(istruzioni.contains("Telefonata a Rossi Automazione"))
        assertTrue(r.dettatoVuoto)
        assertFalse(r.richiestaEstrazione().contains("costo"))

        // «Metti in coda» con sole azioni accettate; poi la relazione
        assertTrue(r.ascolta("metti in coda") is Mossa.Estrai)
        assertTrue(r.leggiEstrazione("[]").startsWith("Ho capito 2 azioni"))
        val allega = r.ascolta("sì") as Mossa.Di
        assertEquals("Allego anche la relazione dell'incontro nel CRM? Dimmi sì o no.", allega.testo)
        val salva = r.ascolta("sì") as Mossa.Salva
        assertTrue(salva.testo.startsWith("Fatto: 3 azioni in coda"))
        val incontro = r.salva()
        val relazione = incontro.azioniCRM.last()
        assertEquals("relazione.allega", relazione.tipo)
        assertEquals("Relazione incontro · Visita Rossi Automazione", relazione.campi["titolo"])
        assertEquals("Rossi Automazione", relazione.destinatario["azienda"])
        assertEquals("V", incontro.riferimentoPeppino)
    }

    @Test
    fun `il dettato vince sul suggerimento dello stesso tipo`() {
        val r = regia(listOf(visita()))
        r.ascolta("sì"); r.ascolta("la prima")
        r.leggiSuggerimenti("""[{"tipo":"opportunita.crea","riepilogo":"Opportunità 25.000","azienda":"Rossi Automazione","valore_stimato":25000}]""")
        r.ascolta("sì")
        r.ascolta("Opportunità per Rossi Automazione da trentamila euro")
        r.leggiEstrazione("""[{"tipo":"opportunita.crea","riepilogo":"Opportunità 30.000","azienda":"Rossi Automazione","valore_stimato":30000}]""")
        assertEquals(listOf("Opportunità 30.000"), r.proposte.map { it.riepilogo })
        // No alla relazione: si salva senza
        r.ascolta("sì")
        r.ascolta("no")
        assertTrue(r.salva().azioniCRM.none { it.tipo == "relazione.allega" })
    }

    @Test
    fun `domande e non domande`() {
        assertTrue(RegiaPeppino.domanda("Quando gli ho detto che partiamo?"))
        assertTrue(RegiaPeppino.domanda("non mi ricordo il prezzo"))
        assertFalse(RegiaPeppino.domanda("Nuovo lead Mario Rossi"))
    }

    @Test
    fun `no alla conferma torna al dialogo senza azioni`() {
        val r = regia(emptyList())
        r.avviaDialogoLibero()
        r.ascolta("Nota per Bianchi: vuole il listino")
        r.leggiEstrazione("""[{"tipo":"nota.crea","riepilogo":"Nota Bianchi","azienda":"Bianchi"}]""")
        val mossa = r.ascolta("no") as Mossa.Di
        assertEquals("Va bene, non metto niente in coda. Cosa cambio?", mossa.testo)
        assertTrue(r.proposte.isEmpty())
    }

    @Test
    fun `lettura delle azioni scarta tipi ignoti e date sbagliate`() {
        val azioni = RegiaPeppino.azioni(
            """
            [
              {"tipo":"attivita.crea","riepilogo":"Richiamare Verdi","azienda":"Verdi","tipo_attivita":"chiamata","scadenza":"2027-01-29"},
              {"tipo":"opportunita.crea","riepilogo":"Offerta","valore_stimato":12000,"data_chiusura_stimata":"fine gennaio","origine":"web"},
              {"tipo":"inventato","riepilogo":"?"},
              {"tipo":"lead.crea","riepilogo":"Lead","nome":"Anna","azienda":"Neri"}
            ]
            """.trimIndent()
        )
        assertEquals(listOf("attivita.crea", "opportunita.crea", "lead.crea"), azioni.map { it.tipo })
        assertEquals("task", azioni[0].campi["tipo_attivita"])
        assertEquals("2027-01-29", azioni[0].campi["scadenza"])
        assertEquals(mapOf("azienda" to "Verdi"), azioni[0].destinatario)
        assertEquals("12000", azioni[1].campi["valore_stimato"])
        assertNull(azioni[1].campi["data_chiusura_stimata"])
        assertNull(azioni[1].campi["origine"])
        assertTrue(azioni[2].destinatario.isEmpty())
        assertEquals("Anna", azioni[2].campi["nome"])
        assertTrue(RegiaPeppino.azioni("Non ho trovato niente").isEmpty())
    }

    @Test
    fun `chiusura a voce e risposte sì o no`() {
        assertTrue(RegiaPeppino.comandoChiusura("Ciao Argo!"))
        assertTrue(RegiaPeppino.comandoChiusura("basta così."))
        assertFalse(RegiaPeppino.comandoChiusura("basta così, però prima dimmi una cosa"))
        assertTrue(RegiaPeppino.e(RegiaPeppino.normalizza("Sì, certo!"), RegiaPeppino.SI))
        assertFalse(RegiaPeppino.e(RegiaPeppino.normalizza("sì no"), RegiaPeppino.SI))
        assertEquals("l'azienda è rossi", RegiaPeppino.normalizza("L’azienda è: Rossi."))
    }

    @Test
    fun `il divisore spezza le frasi per la voce`() {
        val d = DivisoreFrasi()
        assertEquals(emptyList<String>(), d.aggiungi("Ciao, come"))
        assertEquals(listOf("Ciao, come va?"), d.aggiungi(" va? Io"))
        assertEquals("Io bene", d.aggiungi(" bene").let { d.svuota() })
    }

    @Test
    fun `azioni json nel pacchetto come su iPhone`() {
        val incontro = Incontro(
            id = "ABC",
            creata = 1_763_456_280_000L,
            titolo = "Peppino · Fiera Rossi",
            azioniCRM = listOf(
                AzioneCRM(
                    id = "11111111-2222-3333-4444-555555555555", tipo = "opportunita.crea", riepilogo = "Offerta Rossi",
                    destinatario = mapOf("azienda" to "Rossi Srl"), campi = mapOf("valore_stimato" to "12000,5", "titolo" to "Linea 2"),
                    frase = "fai un'opportunità da dodicimila",
                ),
            ),
            riferimentoPeppino = "6F1C2D7E-0B1A-4C55-9A0E-2B4D1E9F7A10",
        )
        val json = Json.parseToJsonElement(Esportatore.azioniCRM(incontro)).jsonObject
        assertEquals("argo.azioni", json["formato"]!!.jsonPrimitive.content)
        assertEquals(1, json["versioneFormato"]!!.jsonPrimitive.int)
        assertEquals("peppino", json["origine"]!!.jsonPrimitive.content)
        assertEquals("2025-11-18T08:58:00Z", json["creata"]!!.jsonPrimitive.content)
        assertEquals("6f1c2d7e-0b1a-4c55-9a0e-2b4d1e9f7a10", json["riferimento"]!!.jsonPrimitive.content)
        val azione = json["azioni"]!!.jsonArray.single().jsonObject
        assertEquals(12000.5, azione["campi"]!!.jsonObject["valore_stimato"]!!.jsonPrimitive.double, 0.0)
        assertEquals("Rossi Srl", azione["destinatario"]!!.jsonObject["azienda"]!!.jsonPrimitive.content)
        assertEquals("fai un'opportunità da dodicimila", azione["frase"]!!.jsonPrimitive.content)

        val cartella = kotlin.io.path.createTempDirectory().toFile()
        val zip = Esportatore.pacchetto(incontro, cartella, cartella, "Argo per Android 0.4.0")
        ZipFile(zip).use { z -> assertTrue(z.entries().toList().any { it.name.endsWith("/azioni.json") }) }
        cartella.deleteRecursively()
    }
}
