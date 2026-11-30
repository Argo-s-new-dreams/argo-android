package blog.argosnewdreams.argo.ui

import blog.argosnewdreams.argo.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import blog.argosnewdreams.argo.ArgoApp
import blog.argosnewdreams.argo.BuildConfig
import blog.argosnewdreams.argo.trascrizione.Modalita
import blog.argosnewdreams.argo.trascrizione.MotoreTrascrizione
import blog.argosnewdreams.argo.trascrizione.StatoModello
import blog.argosnewdreams.argo.trascrizione.ModelloLocale
import blog.argosnewdreams.argo.Testi
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImpostazioniScreen(app: ArgoApp, indietro: () -> Unit, collega: () -> Unit = {}) {
    val imp = app.impostazioni
    val lingua by imp.lingua.collectAsState()
    val modalita by imp.modalita.collectAsState()
    val eliminaAudio by imp.eliminaAudio.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.impostazioni)) },
                navigationIcon = { IconButton(onClick = indietro) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.indietro)) } },
            )
        },
    ) { margini ->
        Column(
            Modifier.padding(margini).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinguaAppRiga()

            Sezione(stringResource(R.string.ponte_sezione))
            PonteRiga(app, collega)

            Sezione(stringResource(R.string.voci_sezione))
            VociRiga(app)

            Sezione(stringResource(R.string.lingua_predefinita))
            MotoreTrascrizione.lingueProposte.forEach { codice ->
                Scelta(MotoreTrascrizione.nomeLingua(codice), null, codice == lingua) { imp.impostaLingua(codice) }
            }

            Sezione(stringResource(R.string.trascrizione))
            Modalita.entries.forEach { m ->
                Scelta(stringResource(m.idEtichetta), stringResource(m.idDescrizione, ModelloLocale.MEGABYTE), m == modalita) { imp.impostaModalita(m) }
            }
            CartaMotore(app, rememberStatoMotore(app, lingua, modalita))
            ModelloLocaleRiga(app)

            Sezione(stringResource(R.string.privacy))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.elimina_audio))
                    Text(
                        stringResource(R.string.elimina_audio_spiegazione),
                        style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue,
                    )
                }
                Switch(checked = eliminaAudio, onCheckedChange = imp::impostaEliminaAudio)
            }
            Text(
                stringResource(R.string.promessa),
                style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue,
                modifier = Modifier.padding(top = 8.dp),
            )
            InformativaRiga()

            Sezione(stringResource(R.string.crediti))
            Text(
                stringResource(R.string.crediti_testo),
                style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue,
            )
            LicenzeRiga()

            Sezione(stringResource(R.string.informazioni))
            Text(stringResource(R.string.versione_build, BuildConfig.VERSION_NAME, BuildConfig.BUILD_ARGO), style = MaterialTheme.typography.bodyMedium)
            Text("Argo's New Dreams · argosnewdreams.blog", style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
            Spacer(Modifier.size(24.dp))
        }
    }
}

/** Ponte con Argo sul computer: stato, sincronizzazione, scollegamento. */
@Composable
private fun PonteRiga(app: ArgoApp, collega: () -> Unit) {
    val abbinamento by app.ponte.abbinamento.collectAsState()
    val ambito = androidx.compose.runtime.rememberCoroutineScope()
    var esito by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var lavoro by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val abb = abbinamento
    if (abb == null) {
        Text(stringResource(R.string.ponte_spiegazione), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
        androidx.compose.material3.Button(onClick = collega) { Text(stringResource(R.string.ponte_collega)) }
    } else {
        Text(stringResource(R.string.ponte_collegato_a, abb.nome), style = MaterialTheme.typography.bodyLarge)
        val quando = abb.ultimaSincronizzazione?.let {
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(it))
        } ?: stringResource(R.string.ponte_mai)
        Text(stringResource(R.string.ponte_ultima, quando), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.Button(enabled = !lavoro, onClick = {
                lavoro = true
                ambito.launch { esito = app.sincronizzaPonte(manuale = true); lavoro = false }
            }) { Text(stringResource(R.string.ponte_sincronizza)) }
            androidx.compose.material3.OutlinedButton(onClick = { app.ponte.scollega(); esito = null }) { Text(stringResource(R.string.ponte_scollega)) }
        }
        esito?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        OneDriveRiga(app, abb.tenant, abb.client)
    }
}

/** Riserva OneDrive: accesso con codice (Microsoft Entra), stato, uscita. */
@Composable
private fun OneDriveRiga(app: ArgoApp, tenant: String?, client: String?) {
    val stato by app.oneDrive.stato.collectAsState()
    val ambito = androidx.compose.runtime.rememberCoroutineScope()
    val contesto = androidx.compose.ui.platform.LocalContext.current
    Text(stringResource(R.string.onedrive_titolo), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.onedrive_spiegazione), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
    when (val s = stato) {
        is blog.argosnewdreams.argo.ponte.OneDriveTelefono.Stato.Collegato -> {
            Text(stringResource(R.string.onedrive_collegato, s.account), style = MaterialTheme.typography.bodyMedium)
            androidx.compose.material3.OutlinedButton(onClick = { app.oneDrive.esci() }) { Text(stringResource(R.string.onedrive_esci)) }
        }
        is blog.argosnewdreams.argo.ponte.OneDriveTelefono.Stato.InAccesso -> {
            Text(stringResource(R.string.onedrive_codice, s.codice, s.indirizzo), style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.Button(onClick = {
                    runCatching {
                        val gestore = contesto.getSystemService(android.content.ClipboardManager::class.java)
                        gestore?.setPrimaryClip(android.content.ClipData.newPlainText("codice", s.codice))
                        contesto.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(s.indirizzo)))
                    }
                }) { Text(stringResource(R.string.onedrive_apri)) }
                androidx.compose.material3.OutlinedButton(onClick = { app.oneDrive.annulla() }) { Text(stringResource(R.string.onedrive_annulla)) }
            }
        }
        else -> {
            if (s is blog.argosnewdreams.argo.ponte.OneDriveTelefono.Stato.Errore) Text(s.messaggio, style = MaterialTheme.typography.bodySmall)
            if (tenant != null && client != null) {
                androidx.compose.material3.OutlinedButton(onClick = { ambito.launch { app.oneDrive.accedi(tenant, client) } }) {
                    Text(stringResource(R.string.onedrive_accedi))
                }
            } else {
                Text(stringResource(R.string.onedrive_non_disponibile), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Voci note arrivate da Argo desktop: quante e chi, e come toglierle dal telefono. */
@Composable
private fun VociRiga(app: ArgoApp) {
    val abbinamento by app.ponte.abbinamento.collectAsState()
    var anagrafe by androidx.compose.runtime.remember(abbinamento?.ultimaSincronizzazione) { androidx.compose.runtime.mutableStateOf(app.voci.carica()) }
    Text(stringResource(R.string.voci_spiegazione), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
    val a = anagrafe
    if (a == null || a.voci.isEmpty()) {
        Text(stringResource(R.string.voci_nessuna), style = MaterialTheme.typography.bodyMedium)
    } else {
        Text(stringResource(R.string.voci_presenti, a.voci.size, a.voci.joinToString(", ") { it.nome }), style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.OutlinedButton(onClick = { app.voci.elimina(); anagrafe = null }) { Text(stringResource(R.string.voci_elimina)) }
    }
}

/** Link all'informativa sulla privacy sul blog, nella lingua dell'app (richiesto da Google Play). */
@Composable
private fun InformativaRiga() {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    val indirizzo = stringResource(R.string.url_informativa)
    androidx.compose.material3.TextButton(onClick = { runCatching { uri.openUri(indirizzo) } }) {
        Text(stringResource(R.string.informativa_privacy))
    }
}

/** Testo completo delle licenze di terze parti (assets/licenze_terze_parti.txt, come THIRD_PARTY_LICENSES.md). */
@Composable
private fun LicenzeRiga() {
    val contesto = androidx.compose.ui.platform.LocalContext.current
    var aperto by remember { mutableStateOf(false) }
    androidx.compose.material3.TextButton(onClick = { aperto = true }) { Text(stringResource(R.string.licenze)) }
    if (aperto) {
        val nonTrovate = stringResource(R.string.licenze_non_trovate)
        val testo = remember {
            runCatching { contesto.assets.open("licenze_terze_parti.txt").bufferedReader().use { it.readText() } }
                .getOrDefault(nonTrovate)
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { aperto = false },
            title = { Text(stringResource(R.string.licenze)) },
            text = {
                Text(
                    testo,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { aperto = false }) { Text(stringResource(R.string.chiudi)) } },
        )
    }
}

/** Spazio occupato da Argo locale, con la possibilità di liberarlo. */
@Composable
private fun ModelloLocaleRiga(app: ArgoApp) {
    val stato by app.modelloLocale.stato.collectAsState()
    var conferma by remember { mutableStateOf(false) }
    if (stato != blog.argosnewdreams.argo.trascrizione.ModelloLocale.Stato.Pronto) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text(
            stringResource(R.string.spazio_modello, ModelloLocale.MEGABYTE),
            style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue, modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.TextButton(onClick = { conferma = true }) { Text(stringResource(R.string.elimina_modello)) }
    }
    if (conferma) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { conferma = false },
            title = { Text(stringResource(R.string.eliminare_modello)) },
            text = { Text(stringResource(R.string.eliminare_modello_spiegazione)) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { conferma = false; app.modelloLocale.elimina() }) { Text(stringResource(R.string.elimina)) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { conferma = false }) { Text(stringResource(R.string.annulla)) } },
        )
    }
}

/**
 * Lingua dell'interfaccia: italiano, inglese, spagnolo, tedesco o come il telefono.
 * Da Android 13 si sceglie qui (o nelle impostazioni di sistema dell'app); su Android 12 segue il telefono.
 */
@Composable
private fun LinguaAppRiga() {
    Sezione(stringResource(R.string.lingua_app))
    if (android.os.Build.VERSION.SDK_INT < 33) {
        Text(stringResource(R.string.lingua_app_android12), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
        return
    }
    var scelta by remember { mutableStateOf(Testi.linguaScelta()) }
    Scelta(stringResource(R.string.lingua_app_sistema), null, scelta == null) { scelta = null; Testi.impostaLingua(null) }
    Testi.lingueApp.forEach { tag ->
        // Ogni lingua scritta nella sua lingua: chi non capisce l'interfaccia ritrova la propria
        val locale = java.util.Locale.forLanguageTag(tag)
        val nome = locale.getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
        Scelta(nome, null, scelta == tag) { scelta = tag; Testi.impostaLingua(tag) }
    }
}

@Composable
private fun Sezione(titolo: String) {
    Column(Modifier.padding(top = 16.dp)) {
        HorizontalDivider()
        Text(titolo.uppercase(), style = MaterialTheme.typography.labelMedium, color = Argo.colori.tenue, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
    }
}

@Composable
private fun Scelta(titolo: String, descrizione: String?, scelto: Boolean, alClic: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = scelto, onClick = alClic, role = Role.RadioButton).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = scelto, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(titolo)
            descrizione?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue) }
        }
    }
}
