# Changelog

Tutte le modifiche rilevanti di Argo per Android.
Versioni: `versionName` (semver) + build `AAAAMMGG.HHMM` (ora di Roma).

## [0.5.0] · build (al prossimo invio)

Il telefono Android si collega ad Argo sul computer (Mac o Windows) come l'iPhone: inquadri un QR una volta e gli incontri arrivano da soli. E ora riconosce chi parla.

### Aggiunto
- **Argo sul computer**: in Impostazioni › «Argo sul computer» tocca «Collega» e inquadra il QR che Argo mostra con «Collega telefono…». Il collegamento è cifrato e verificato con l'impronta del certificato del computer; il segreto resta nel Keystore del telefono.
- **Invio automatico**: quando un incontro è trascritto, o quando riapri l'elenco, Argo lo manda al computer se è raggiungibile in rete locale. Il computer viene ritrovato anche se cambia indirizzo (Bonjour/DNS-SD).
- **Promemoria in elenco**: una striscia ti dice quanti incontri sono ancora solo sul telefono; toccala per collegare o per inviare subito.
- **Anche con il firewall del computer chiuso**: mentre Argo è aperto sul telefono, è il computer (Argo 20261130.1331 o successivo) a cercarlo in rete e a prendere gli incontri. Se all'abbinamento il computer non risponde, il telefono resta in attesa e il collegamento lo completa il computer, con la finestra del QR aperta.
- **Riserva OneDrive**: quando telefono e computer non si vedono in rete (dal cliente, in 4G), gli incontri vanno nella cartella di Argo sul tuo OneDrive, cifrati con una chiave che conoscono solo telefono e computer, e il computer li prende appena può. Si attiva su Argo sul computer (serve la versione 20261130.1337), poi qui in Impostazioni › Argo sul computer › Accedi a Microsoft, con un codice. Le impronte vocali non passano mai di lì.
- **Chi parla**: dopo la trascrizione il telefono divide le voci (Parlante 1, 2…), tutto sul dispositivo.
- **Voci note**: le persone scelte su Argo sul computer (Voci › Per telefono, con il consenso) arrivano col Ponte e vengono chiamate per nome negli incontri. Le impronte restano cifrate solo sul telefono; in Impostazioni › Voci note vedi chi c'è e puoi eliminarle.

### Da provare
- Sul computer aggiorna Argo e apri «Collega telefono…»; sul telefono Impostazioni › Argo sul computer › Collega, inquadra il QR
- Registra un incontro breve: a trascrizione finita deve comparire sul computer
- Spegni il Wi-Fi, registra, riaccendilo e riapri l'elenco: l'incontro parte da solo
- Su un PC Windows aziendale (rete Pubblica o firewall chiuso): abbina con il QR e aspetta con le due finestre aperte; poi registra un incontro e tieni Argo aperto sul telefono: entro mezzo minuto compare sul computer
- Riserva OneDrive: attivala sul computer, ricollega con il QR, accedi a Microsoft dal telefono; registra in 4G e sincronizza: l'incontro arriva sul computer entro un minuto da quando è acceso
- Registra una chiacchierata a due voci: nella trascrizione devono comparire Parlante 1 e Parlante 2
- Con voci scelte sul computer: dopo la sincronizzazione, Impostazioni › Voci note le elenca e negli incontri compaiono i nomi

## [0.4.1] · build 20261130.0315

Peppino ti lascia finire, non perde il filo, suggerisce le azioni, ti ricorda cosa hai detto all'incontro e allega la relazione.

### Aggiunto
- **Suggerimenti**: quando scegli una registrazione, Peppino la legge e ti propone le azioni per il CRM (per esempio la telefonata promessa o l'opportunità di cui avete parlato). Dici «sì» e le tiene, poi aggiungi il resto a voce; se detti la stessa azione in modo diverso, vale la tua.
- **Domande sull'incontro**: «non mi ricordo cosa gli ho detto sul costo», «quando abbiamo detto di sentirci?». Peppino cerca nella trascrizione i passaggi giusti e ti risponde; la domanda non diventa un'azione.
- **Relazione allegata**: con una registrazione scelta, dopo il «sì» alle azioni Peppino chiede se allegare anche la relazione dell'incontro. Sul computer diventa l'azione «Allega la relazione dell'incontro» (serve Argo desktop 20261129.1430 o successivo, con la relazione già scritta).

### Da provare (suggerimenti e relazione)
- Scegli la registrazione della visita: Peppino deve proporre telefonata e opportunità; rispondi «sì»
- Chiedi «cosa gli ho detto sui costi?»: deve rispondere tra venti e trentamila euro
- «Metti in coda», «sì», poi «sì» alla relazione: sul Mac trovi anche «Allega la relazione dell'incontro»


### Corretto
- **Ti lascia finire**: con Peppino la pausa che chiude il tuo turno passa da 0,9 a 1,8 secondi, così puoi dettare in più frasi senza che parta a rispondere a metà.
- **Risposte brevissime**: Peppino risponde con una frase («Segnato.», «Segnato, altro?»), non ripete e non riassume quello che hai detto; chiede al massimo un dato che manca.
- **Non perde il filo**: a ogni frase Peppino riparte con il riassunto di tutto il dialogo, così non sfora la memoria del modello (2048 token) e non ti richiede azienda o nome già detti. Anche se alla fine non capisce le azioni, quello che hai dettato resta: lo ridici in un altro modo e riprova «metti in coda».
- **Estrazione più leggera**: il testo dato al modello per ricavare le azioni è più corto, per stare nella memoria anche dopo una dettatura lunga.

### Da provare
- La traccia Rossi/Bottero: detta le quattro frasi con calma, anche con pause brevi; Peppino deve rispondere solo a fine frase e con poche parole
- Di' «metti in coda»: se risponde «non ho trovato niente», ripeti solo l'opportunità e riprova, senza ricominciare

## [0.4.0] · build (al prossimo invio)

Argo Live e Peppino arrivano su Android: parli con Argo a voce, tutto sul telefono, e detti a Peppino le azioni per il CRM.

### Aggiunto
- **Argo Live (laboratorio).** Icona con il fumetto in alto nell'elenco, oppure tieni premuta l'icona di Argo e scegli *Parla con Argo*. Parli normalmente: a ogni pausa Argo risponde a voce; se parli mentre risponde, si zittisce e ti ascolta. Per chiudere di' «chiudi» o «ciao Argo». Tutto sul telefono: Gemma 4 E2B con LiteRT-LM (da scaricare una volta, circa 2,6 GB) e Argo locale per capire cosa dici.
- **Peppino · Taccuino Plus.** Interruttore nella schermata di Argo Live. Peppino ti chiede se parli di una registrazione (elenca le ultime tre, scegli per numero o per nome) oppure prende la dettatura libera; quando dici «metti in coda» ti legge le azioni e chiede conferma. Le azioni finiscono in un incontro «Peppino · …» e nel pacchetto per Argo sul computer (`azioni.json`), dove le confermi prima che vadano in Dynamics 365. Stesso formato dell'iPhone.
- **Scelta della voce.** Android non dice se una voce è maschile o femminile: nella schermata di Argo Live premi «Prova» accanto a ogni voce e scegli quella che preferisci per Argo e Peppino.
- **A schermo spento e in auto.** La conversazione continua con il telefono in tasca (avviso fisso «Argo Live è in ascolto»). In auto, con il Bluetooth, voce e microfono passano dall'impianto come in una telefonata. Android Auto non ammette app di conversazione come Argo sullo schermo dell'auto: si avvia dal telefono.

### Note
- Serve **Argo locale** (Parakeet, Impostazioni › Trascrizione) per l'ascolto: è lo stesso modello che trascrive gli incontri.
- Se la GPU del telefono non va, Argo passa da solo al processore (più lento).
- Primo port da iPhone, non ancora provato su un telefono vero: tempi e qualità dell'eco da misurare sul Galaxy S21.

### Da provare
- Argo Live: scarica Gemma, «Inizia conversazione», una domanda, poi interrompi Argo mentre parla
- Peppino: «sì», scegli una registrazione, detta un lead e un richiamo tra due mesi, «metti in coda», «sì»; poi apri l'incontro «Peppino · …» e invialo ad Argo sul computer
- Voce: premi «Prova» su alcune voci, scegline una e riavvia la conversazione
- Schermo spento e auto in Bluetooth: la conversazione continua, «ciao Argo» la chiude

## [0.3.1] · build 20261127.0813

Un link che Google Play chiedeva e un'icona che finalmente si adatta al telefono.

### Aggiunto
- **Informativa sulla privacy dentro l'app.** In Impostazioni › Privacy c'è il link all'informativa sul blog, nella lingua dell'app (italiano, inglese, tedesco o spagnolo). Google Play lo richiede.
- **Scorciatoia «Registra».** Tieni premuta l'icona di Argo e scegli *Registra*: si apre direttamente la registrazione, con l'informativa da confermare. Puoi anche trascinarla sulla schermata Home. Utile in auto: Android Auto non ammette app che registrano o conversano, quindi Argo resta sul telefono, ma si avvia in un attimo.
- **Icona adattiva.** Il logo di Argo's New Dreams su fondo carta: il telefono la ritaglia nella forma che usa per tutte le icone (cerchio, quadrato arrotondato, goccia), senza bordi strani.

### Modificato
- Nel pacchetto per Google Play c'è anche la tabella dei simboli delle librerie native, così la Console può leggere un eventuale crash nativo (sherpa-onnx, ONNX Runtime).

### Da provare
- Impostazioni › Privacy › «Informativa sulla privacy»: si apre la pagina giusta; con l'app in inglese si apre quella in inglese
- Home del telefono: l'icona di Argo ha la stessa forma delle altre e il logo non è tagliato

## [0.3.0] · build 20261123.0319

Argo parla quattro lingue: italiano, inglese, spagnolo e tedesco. E da Android 15 non si chiude più quando premi Stop.

### Aggiunto
- **Interfaccia in italiano, inglese, spagnolo e tedesco.** Tutti i testi delle schermate, degli avvisi, degli errori e del testo condiviso. Argo segue la lingua del telefono; da Android 13 la scegli anche in Impostazioni › Lingua dell'app (o nelle impostazioni di sistema dell'app). Su Android 12 segue sempre il telefono. Se il telefono è in un'altra lingua, Argo resta in italiano.
- La **lingua dell'incontro** resta una scelta a parte: puoi registrare in tedesco con l'app in italiano. I nomi delle lingue ora sono scritti nella lingua dell'app.
- Date, titoli predefiniti («Incontro del…», «Meeting of…»), nomi dei parlanti e intestazioni della relazione nella lingua dell'app.
- Test `TraduzioniTest`: ogni testo esiste in tutte le lingue con gli stessi segnaposto.

### Note
- Le traduzioni in inglese, spagnolo e tedesco sono una prima versione da rileggere.
- I nomi dei menu di Argo sul computer citati nei testi inglese, spagnolo e tedesco («Meetings › Import package…») saranno giusti quando anche Argo desktop avrà le quattro lingue.
- Avvisi ed errori già salvati in un incontro restano nella lingua in cui sono nati.

### Corretto
- **Chiusura dell'app al termine della registrazione (Android 15 e successivi).** Il servizio «Argo sta elaborando l'incontro» partiva senza tipo, e Android chiudeva l'app. Ora parte come *mediaProcessing*, come previsto. Trovato registrando il video dimostrativo per Google Play sull'emulatore Android 17.

### Da provare
- Impostazioni › Lingua dell'app › English (poi Español, Deutsch): tutte le schermate cambiano lingua senza riavviare; torna a «Come il telefono»
- Con l'app in inglese registra un incontro breve: avvisi, fasi dell'elaborazione e testo condiviso sono in inglese
- Registra un incontro breve e premi Stop: Argo non si chiude, compare l'avviso «Argo sta elaborando l'incontro» e poi l'incontro pronto
- Durante l'elaborazione torna alla schermata Home: l'avviso resta nella tendina

## [0.2.4] · build 20261120.2308

Gli incontri lunghi si elaborano anche a schermo spento, e in Impostazioni trovi il testo completo delle licenze.

### Aggiunto
- **Licenze e riconoscimenti** in Impostazioni › Crediti: testo completo di Apache 2.0 (sherpa-onnx, AndroidX), MIT (ONNX Runtime, Silero VAD) e attribuzione CC BY 4.0 di NVIDIA Parakeet, con link alla licenza.

### Corretto
- **Elaborazione a schermo spento o con un'altra app davanti.** Durante la trascrizione dal file e la lettura delle foto, Argo ora tiene un servizio in primo piano, con l'avviso fisso «Argo sta elaborando l'incontro» e la fase in corso. Prima, con lo schermo spento, Android poteva sospendere o chiudere Argo a metà di un incontro lungo. Il servizio è di tipo *mediaProcessing* da Android 15 (fino a 6 ore ogni 24) e *dataSync* prima; tiene il processore acceso, lo schermo no. Se Android non lo lascia partire, il lavoro continua finché l'app resta aperta. Lo stesso problema era stato trovato sull'iPhone; su Android l'elaborazione era già indipendente dalla schermata.

### Da provare
- Impostazioni › Crediti › Licenze e riconoscimenti: il testo si apre e si scorre fino in fondo
- Registra un incontro di almeno 10 minuti con la trascrizione dopo la registrazione, spegni lo schermo: l'avviso «Argo sta elaborando l'incontro» resta e alla riaccensione l'incontro è pronto

## [0.2.3] · build 20261118.1159

Prima prova di Argo locale sul Galaxy S21: trascrizione riuscita, elaborazione ferma sulla lettura delle foto.

### Corretto
- Build ottimizzata (Lab e Play): R8 toglieva a ML Kit Text Recognition un pezzo usato per riflessione → `NullPointerException` in `com.google.mlkit.vision.text.internal` durante la lettura delle foto. Regole di protezione per ML Kit e R8 in modalità compatibile (non «full»)
- Se la lettura di una foto fallisce, la foto resta senza testo e l'incontro si completa lo stesso (il computer può rileggerla con il modello vision)

## [0.2.2] · build 20261118.1115

### Aggiunto
- Se Argo si chiude per un errore, al riavvio mostra il dettaglio tecnico con **Condividi** (solo l'errore: niente testo degli incontri né audio). Serve quando il telefono non è collegato ad Android Studio

## [0.2.1] · build 20261118.1057

### Corretto
- All'apertura Argo riprende gli incontri rimasti a metà: un errore in quella ripresa chiudeva l'app. Ora finisce nella scheda dell'incontro (con «Riprova») e nel Logcat con il tag `Argo`
- Qualunque errore nei lavori di sottofondo viene registrato invece di chiudere l'app

## [0.2.0] · build 20261118.1048

**Argo locale**: un motore di trascrizione dentro Argo, che funziona su ogni telefono Android 12+ anche quando la trascrizione di Google non c'è (es. Galaxy S21).

### Aggiunto
- Motore **Argo locale**: NVIDIA Parakeet TDT 0.6B v3 (25 lingue europee, italiano compreso, punteggiatura e tempi delle parole) con sherpa-onnx 1.12.21 e Silero VAD
- Trascrizione **quasi dal vivo**: il VAD taglia l'audio nelle pause e ogni pezzo viene trascritto mentre registri; se il telefono è più lento del parlato l'audio si accoda e allo stop Argo finisce gli ultimi secondi
- **Download del modello** (~670 MB) una volta sola: revisione fissa del repository Hugging Face, impronta SHA-256 per ogni file, ripresa dopo interruzioni, avviso se sei sui dati mobili, continua anche se lasci la schermata; Impostazioni › «Elimina modello» per liberare spazio
- Piano B con Argo locale: trascrizione del file a fine incontro **con i tempi veri** (non più stimati)
- Impostazioni › Crediti (Parakeet CC-BY-4.0, sherpa-onnx Apache 2.0, Silero VAD MIT) e `THIRD_PARTY_LICENSES.md`

### Modificato
- Modalità **Automatica**: Avanzata (Google) se c'è → Argo locale se scaricato → Base (Google) se pronta → proposta di scaricare Argo locale
- Schermata Registra e Impostazioni usano lo stesso pannello del motore, con avanzamento del download in MB
- APK solo per ARM a 64 bit (tutti i telefoni Android 12+ di fascia media e alta)

### Verificato
- Parakeet v3 int8 con lo stesso VAD su 192 s di italiano reale (Google FLEURS, 10 frasi di parlanti diversi): ~8,5% di parole sbagliate, calcolo ~0,04× il tempo reale su 2 core x86 del server di sviluppo; picco di memoria ~1,5 GB. Velocità sul telefono da misurare

## [0.1.1] · build 20261118.1028

Diagnosi della trascrizione (prima prova su Galaxy S21).

### Modificato
- Se la trascrizione sul dispositivo non è disponibile, Argo mostra **cosa ha risposto ML Kit per ogni modalità** (tipo di errore, messaggio, codici ML Kit/AICore) invece di un messaggio generico
- Le stesse informazioni finiscono nel Logcat con il tag `Argo`

## [0.1.0] · build 20261118.0830

Prima versione: il taccuino da fiera su Android, allineato ad Argo per iPhone 0.6.

### Aggiunto
- **Registrazione** dal microfono (PCM 16 kHz mono) con servizio in primo piano: continua a schermo spento; pausa che spegne davvero il microfono
- **Trascrizione dal vivo sul telefono** con ML Kit GenAI Speech Recognition (alpha), modalità Automatica / Avanzata (Gemini Nano) / Base, tempi parola per parola; frasi lunghe spezzate a fine frase
- **Piano B**: se la trascrizione dal vivo non parte, si trascrive il file a fine incontro (tempi stimati, segnalati)
- **Download del modello** della lingua dalla schermata di registrazione o dalle Impostazioni, con avanzamento
- **Foto durante la registrazione** con la fotocamera dentro Argo, agganciate al secondo; **OCR** sul telefono con modello incluso; email, siti e telefoni riconosciuti (Partita IVA, codice fiscale, REA esclusi)
- **Audio eliminato** appena trascritto (opzione attiva di default); registrazioni interrotte cancellate al riavvio
- **Pacchetto Argo** `argo.sessione` v1 identico all'iPhone, inviato con la condivisione di Android; verificato con l'importazione reale di Argo desktop
- **Condividi il testo** in Markdown (relazione + trascrizione)
- Informativa prima di ogni registrazione, come su iPhone e desktop
- **Stile Argo**: palette Notte e Carta del desktop, accento terracotta, stessi colori dei parlanti
- Canali: build **Argo Lab** (`.lab`, ottimizzata, firmata con la chiave di debug) installabile a mano accanto alla versione di Google Play
- Incontri esclusi dal backup di Google e dal trasferimento dati
- Test: segmenti, riferimenti, pacchetto, archivio, WAV (16)
