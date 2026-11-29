package blog.argosnewdreams.argo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.speech.tts.Voice
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import blog.argosnewdreams.argo.ArgoApp
import blog.argosnewdreams.argo.Impostazioni
import blog.argosnewdreams.argo.R
import blog.argosnewdreams.argo.live.ModelloLive
import blog.argosnewdreams.argo.live.SessioneLive
import blog.argosnewdreams.argo.trascrizione.MotoreTrascrizione

/**
 * Argo Live (laboratorio): conversazione continua a voce, tutta sul telefono, con Peppino per Taccuino Plus.
 * La conversazione resta aperta anche uscendo da qui (avviso fisso): si chiude con il pulsante o a voce.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(app: ArgoApp, indietro: () -> Unit) {
    val sessione = app.live
    val imp = app.impostazioni
    val context = LocalContext.current
    val statoModello by app.modelloLive.stato.collectAsState()
    val fase by sessione.fase.collectAsState()
    val scambi by sessione.scambi.collectAsState()
    val misure by sessione.misure.collectAsState()
    val errore by sessione.errore.collectAsState()
    val lingua by imp.liveLingua.collectAsState()
    val gpu by imp.liveGpu.collectAsState()
    val peppino by imp.livePeppino.collectAsState()
    val voce by imp.liveVoce.collectAsState()
    var confermaElimina by remember { mutableStateOf(false) }
    var permessoNegato by remember { mutableStateOf(false) }

    fun avvia() = sessione.inizia(lingua, gpu, peppino, voce)
    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { concesso ->
        permessoNegato = !concesso
        if (concesso) avvia()
    }
    fun iniziaConPermesso() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) avvia()
        else permesso.launch(Manifest.permission.RECORD_AUDIO)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.live_titolo)) },
                navigationIcon = { IconButton(onClick = indietro) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.indietro)) } },
            )
        },
    ) { margini ->
        Column(
            Modifier.padding(margini).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.live_spiegazione), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)

            // Modello
            when (val s = statoModello) {
                ModelloLive.Stato.Assente -> Button(onClick = { app.modelloLive.scarica() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.live_scarica, ModelloLive.MEGABYTE))
                }
                is ModelloLive.Stato.InDownload -> {
                    Text(stringResource(R.string.live_in_download, s.percentuale))
                    LinearProgressIndicator(progress = { s.percentuale / 100f }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = { app.modelloLive.annulla() }) { Text(stringResource(R.string.annulla)) }
                }
                ModelloLive.Stato.Verifico -> {
                    Text(stringResource(R.string.live_verifico))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is ModelloLive.Stato.Errore -> {
                    Text(s.messaggio, color = Argo.colori.errore)
                    Button(onClick = { app.modelloLive.scarica() }) { Text(stringResource(R.string.live_riprova)) }
                }
                ModelloLive.Stato.Pronto -> Unit
            }

            if (statoModello == ModelloLive.Stato.Pronto) {
                // Conversazione
                Text(testoFase(fase), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (fase == SessioneLive.Fase.SPENTA) {
                    Button(onClick = { iniziaConPermesso() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (peppino) R.string.live_inizia_peppino else R.string.live_inizia))
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { sessione.chiudi() }) { Text(stringResource(R.string.live_chiudi)) }
                        OutlinedButton(onClick = { sessione.zitto() }, enabled = fase == SessioneLive.Fase.PARLO || fase == SessioneLive.Fase.PENSO) {
                            Text(stringResource(R.string.live_zitto))
                        }
                        OutlinedButton(onClick = { sessione.nuovaConversazione() }) { Text(stringResource(R.string.live_nuova)) }
                    }
                    Text(stringResource(R.string.live_chiudi_a_voce), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
                }
                if (permessoNegato) Text(stringResource(R.string.live_permesso), color = Argo.colori.errore)
                errore?.let { Text(it, color = Argo.colori.errore) }

                scambi.forEach { scambio ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (scambio.domanda.isNotBlank()) {
                                Text(stringResource(R.string.live_tu), style = MaterialTheme.typography.labelSmall, color = Argo.colori.tenue)
                                Text(scambio.domanda, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(if (peppino) "Peppino" else "Argo", style = MaterialTheme.typography.labelSmall, color = Argo.colori.tenue)
                            Text(scambio.risposta.ifBlank { "…" }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                // Tempi
                if (misure.caricamento != null) {
                    Text(stringResource(R.string.live_misure), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(
                            R.string.live_misure_valori,
                            secondi(misure.caricamento), secondi(misure.trascrizione), secondi(misure.primaParola), secondi(misure.primaVoce),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(stringResource(R.string.live_memoria, misure.memoriaDisponibileMB.toInt()), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
                }

                // Impostazioni
                val spenta = fase == SessioneLive.Fase.SPENTA
                RigaInterruttore(stringResource(R.string.live_peppino), stringResource(R.string.live_peppino_desc), peppino, spenta) { imp.impostaLivePeppino(it) }
                RigaInterruttore(stringResource(R.string.live_gpu), stringResource(R.string.live_gpu_desc), gpu, spenta) {
                    imp.impostaLiveGpu(it)
                    sessione.scaricaMotore()
                }
                Text(stringResource(R.string.live_lingua), style = MaterialTheme.typography.titleSmall)
                Impostazioni.LINGUE_LIVE.forEach { codice ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = codice == lingua, enabled = spenta, role = Role.RadioButton) { imp.impostaLiveLingua(codice) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = codice == lingua, onClick = null, enabled = spenta)
                        Spacer(Modifier.width(8.dp))
                        Text(MotoreTrascrizione.nomeLingua(codice))
                    }
                }
                SceltaVoce(app, lingua, voce, spenta)

                Text(stringResource(R.string.live_auto), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
                TextButton(onClick = { confermaElimina = true }, enabled = spenta) { Text(stringResource(R.string.live_elimina_modello)) }
            }
        }
    }

    if (confermaElimina) {
        AlertDialog(
            onDismissRequest = { confermaElimina = false },
            text = { Text(stringResource(R.string.live_elimina_conferma, ModelloLive.MEGABYTE)) },
            confirmButton = {
                TextButton(onClick = {
                    confermaElimina = false
                    sessione.scaricaMotore()
                    app.modelloLive.elimina()
                }) { Text(stringResource(R.string.elimina)) }
            },
            dismissButton = { TextButton(onClick = { confermaElimina = false }) { Text(stringResource(R.string.annulla)) } },
        )
    }
}

@Composable
private fun RigaInterruttore(titolo: String, spiegazione: String, valore: Boolean, abilitato: Boolean, cambia: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titolo, style = MaterialTheme.typography.titleSmall)
            Text(spiegazione, style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
        }
        Switch(checked = valore, onCheckedChange = cambia, enabled = abilitato)
    }
}

/** Le voci di Android non dicono se sono maschili o femminili: si sceglie ascoltandole. */
@Composable
private fun SceltaVoce(app: ArgoApp, lingua: String, scelta: String, abilitato: Boolean) {
    var voci by remember(lingua) { mutableStateOf<List<Voice>>(emptyList()) }
    LaunchedEffect(lingua) { voci = app.live.voci(lingua) }
    val prova = when (lingua.take(2)) {
        "en" -> "Hi, I'm Peppino. Do you like my voice?"
        "es" -> "Hola, soy Peppino. ¿Te gusta mi voz?"
        "de" -> "Hallo, ich bin Peppino. Gefällt dir meine Stimme?"
        else -> "Ciao, sono Peppino. Ti piace la mia voce?"
    }
    Text(stringResource(R.string.live_voce), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.live_voce_desc), style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
    (listOf<Voice?>(null) + voci).forEachIndexed { indice, v ->
        val nome = v?.name.orEmpty()
        Row(
            Modifier.fillMaxWidth().selectable(selected = nome == scelta, enabled = abilitato, role = Role.RadioButton) { app.impostazioni.impostaLiveVoce(nome) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = nome == scelta, onClick = null, enabled = abilitato)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(if (v == null) stringResource(R.string.live_voce_predefinita) else stringResource(R.string.live_voce_n, indice))
                if (v != null) {
                    Text(
                        v.name + if (v.isNetworkConnectionRequired) " · " + stringResource(R.string.live_voce_rete) else "",
                        style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue,
                    )
                }
            }
            if (v != null) TextButton(onClick = { app.live.provaVoce(lingua, nome, prova) }, enabled = abilitato) {
                Text(stringResource(R.string.live_prova_voce))
            }
        }
    }
}

@Composable
private fun testoFase(fase: SessioneLive.Fase): String = stringResource(
    when (fase) {
        SessioneLive.Fase.SPENTA -> R.string.live_fase_spenta
        SessioneLive.Fase.CARICO -> R.string.live_fase_carico
        SessioneLive.Fase.IN_ASCOLTO -> R.string.live_fase_ascolto
        SessioneLive.Fase.SENTENDO -> R.string.live_fase_sentendo
        SessioneLive.Fase.PENSO -> R.string.live_fase_penso
        SessioneLive.Fase.PARLO -> R.string.live_fase_parlo
    }
)

private fun secondi(valore: Double?): String = valore?.let { "%.1f".format(it) } ?: "–"
