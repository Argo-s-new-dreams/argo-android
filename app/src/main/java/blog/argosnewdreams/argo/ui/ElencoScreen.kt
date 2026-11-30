package blog.argosnewdreams.argo.ui

import kotlinx.coroutines.launch
import blog.argosnewdreams.argo.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.Timelapse
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import blog.argosnewdreams.argo.ArgoApp
import blog.argosnewdreams.argo.modello.Formato
import blog.argosnewdreams.argo.modello.Incontro
import blog.argosnewdreams.argo.modello.StatoIncontro

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ElencoScreen(app: ArgoApp, apriIncontro: (String) -> Unit, registra: () -> Unit, impostazioni: () -> Unit, live: () -> Unit, collega: () -> Unit = {}) {
    val incontri by app.archivio.incontri.collectAsState()
    val fasi by app.elaborazione.fasi.collectAsState()
    val attiva by app.registrazione.attiva.collectAsState()
    val durata by app.registrazione.durata.collectAsState()
    val abbinamento by app.ponte.abbinamento.collectAsState()
    val avvisi = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    // Ponte: ogni volta che l'elenco torna in primo piano, se il computer c'è gli incontri pronti partono da soli
    androidx.lifecycle.compose.LifecycleResumeEffect(abbinamento?.impronta) {
        app.ambito.launch { app.sincronizzaPonte()?.let { avvisi.showSnackbar(it) } }
        onPauseOrDispose { }
    }
    val soloSulTelefono = incontri.count { it.inviatoAdArgo == null && (it.stato == blog.argosnewdreams.argo.modello.StatoIncontro.TRASCRITTO || it.stato == blog.argosnewdreams.argo.modello.StatoIncontro.COMPLETATO) }

    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(avvisi) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.incontri)) },
                actions = {
                    IconButton(onClick = live) { Icon(Icons.Outlined.RecordVoiceOver, contentDescription = stringResource(R.string.live_titolo)) }
                    IconButton(onClick = impostazioni) { Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.impostazioni)) }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = registra,
                icon = { Icon(Icons.Outlined.Mic, contentDescription = null) },
                text = { Text(if (attiva != null) stringResource(R.string.torna_alla_registrazione) else stringResource(R.string.registra)) },
            )
        },
    ) { margini ->
        Column(Modifier.padding(margini).fillMaxSize()) {
            if (attiva != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = registra),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(color = MaterialTheme.colorScheme.primary, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.registrazione_in_corso_durata, Formato.durata(durata)), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if (soloSulTelefono > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth().clickable(onClick = { if (abbinamento == null) collega() else app.ambito.launch { app.sincronizzaPonte(manuale = true)?.let { avvisi.showSnackbar(it) } } }),
                ) {
                    Text(
                        if (abbinamento == null) stringResource(R.string.ponte_solo_sul_telefono, soloSulTelefono)
                        else stringResource(R.string.ponte_attendi_computer, soloSulTelefono, abbinamento?.nome ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            if (incontri.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, tint = Argo.colori.tenue, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.nessun_incontro), style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.nessun_incontro_spiegazione),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Argo.colori.tenue,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(incontri, key = { it.id }) { incontro ->
                        RigaIncontro(incontro, fasi[incontro.id]) { apriIncontro(incontro.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RigaIncontro(incontro: Incontro, fase: String?, apri: () -> Unit) {
    Card(
        onClick = apri,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    incontro.titoloMostrato,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                val nFoto = stringResource(R.string.n_foto, incontro.foto.size)
                val dettagli = buildList {
                    add(Formato.dataBreve(incontro.creata))
                    add(Formato.durata(incontro.durata))
                    if (incontro.foto.isNotEmpty()) add(nFoto)
                }.joinToString(" · ")
                Text(dettagli, style = MaterialTheme.typography.bodySmall, color = Argo.colori.tenue)
                if (fase != null) {
                    Text(fase, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            IconaStato(incontro, fase != null)
        }
    }
}

@Composable
private fun IconaStato(incontro: Incontro, inElaborazione: Boolean) {
    val (icona, colore, descrizione) = when {
        inElaborazione -> Triple(null, MaterialTheme.colorScheme.primary, stringResource(R.string.stato_in_elaborazione))
        incontro.stato == StatoIncontro.ERRORE -> Triple(Icons.Outlined.ErrorOutline, Argo.colori.errore, stringResource(R.string.stato_da_sistemare))
        incontro.stato == StatoIncontro.TRASCRITTO || incontro.stato == StatoIncontro.COMPLETATO ->
            Triple(Icons.Outlined.TaskAlt, Argo.colori.ok, stringResource(R.string.stato_trascritto))
        else -> Triple(Icons.Outlined.Timelapse, Argo.colori.avviso, stringResource(R.string.stato_in_attesa))
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { contentDescription = descrizione }) {
        if (incontro.foto.isNotEmpty()) {
            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = Argo.colori.tenue, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        if (icona == null) CircularProgressIndicator(Modifier.size(20.dp).clip(CircleShape), strokeWidth = 2.dp)
        else Icon(icona, contentDescription = null, tint = colore)
    }
}
