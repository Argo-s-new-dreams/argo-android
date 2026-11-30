package blog.argosnewdreams.argo.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import blog.argosnewdreams.argo.ArgoApp
import blog.argosnewdreams.argo.R
import blog.argosnewdreams.argo.Testi
import blog.argosnewdreams.argo.ponte.ContenutoQR
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Abbinamento con Argo sul computer: si inquadra il QR di «Collega telefono» e il telefono riceve il suo segreto.
 * Il QR si legge sul telefono (ML Kit, modello incluso nell'app): l'immagine non esce dal telefono.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollegaComputerScreen(app: ArgoApp, indietro: () -> Unit) {
    val context = LocalContext.current
    val proprietario = LocalLifecycleOwner.current
    val ambito = rememberCoroutineScope()
    var permesso by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val richiesta = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permesso = it }
    var lavoro by remember { mutableStateOf(false) }
    var messaggio by remember { mutableStateOf<String?>(null) }
    var riuscito by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { if (!permesso) richiesta.launch(Manifest.permission.CAMERA) }
    // Ponte inverso: se il computer non ci raggiunge, sarà lui a completare l'abbinamento cercandoci in rete
    val attesa by app.ponte.attesa.collectAsState()
    val abbinamento by app.ponte.abbinamento.collectAsState()
    var attendevo by remember { mutableStateOf(false) }
    LaunchedEffect(abbinamento) {
        if (attendevo && abbinamento != null) {
            attendevo = false
            messaggio = Testi.t(R.string.ponte_abbinato, abbinamento?.nome ?: ""); riuscito = true
        }
    }
    DisposableEffect(Unit) { onDispose { if (app.ponte.abbinamento.value == null) app.ponte.annullaAttesa() } }
    LaunchedEffect(riuscito) {
        if (riuscito) {
            app.sincronizzaPonte()
            delay(1500); indietro()
        }
    }

    val nomeTelefono = remember {
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER} ${Build.MODEL}"
    }

    fun letto(testo: String) {
        if (lavoro || riuscito) return
        if (ContenutoQR.leggi(testo) == null) { messaggio = Testi.t(R.string.ponte_qr_non_valido); return }
        lavoro = true
        messaggio = Testi.t(R.string.ponte_abbino)
        ambito.launch {
            messaggio = try {
                val abb = app.ponte.abbina(testo, nomeTelefono, app.datiTelefono())
                riuscito = true
                Testi.t(R.string.ponte_abbinato, abb.nome)
            } catch (e: blog.argosnewdreams.argo.ponte.ErrorePonte) {
                if (e.irraggiungibile && app.ponte.iniziaAttesa(testo) != null) { attendevo = true; Testi.t(R.string.ponte_attesa_inversa) }
                else e.message ?: e.javaClass.simpleName
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            } finally {
                lavoro = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ponte_inquadra)) },
                navigationIcon = { IconButton(onClick = indietro) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.indietro)) } },
            )
        },
    ) { margini ->
        Column(
            Modifier.padding(margini).fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.ponte_inquadra_spiegazione), style = MaterialTheme.typography.bodyMedium)
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                    .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (permesso && !riuscito && attesa == null) {
                    val controllore = remember { LifecycleCameraController(context) }
                    val lettore = remember {
                        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
                    }
                    DisposableEffect(Unit) {
                        val esecutore = ContextCompat.getMainExecutor(context)
                        controllore.setImageAnalysisAnalyzer(
                            esecutore,
                            MlKitAnalyzer(listOf(lettore), ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL, esecutore) { esito ->
                                esito.getValue(lettore)?.firstOrNull { it.rawValue?.startsWith("argo-ponte:") == true }?.rawValue?.let(::letto)
                            },
                        )
                        controllore.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
                        controllore.bindToLifecycle(proprietario)
                        onDispose { controllore.unbind(); lettore.close() }
                    }
                    AndroidView(factory = { PreviewView(it).apply { controller = controllore } }, modifier = Modifier.fillMaxSize())
                } else if (!permesso) {
                    Text(stringResource(R.string.ponte_serve_fotocamera), modifier = Modifier.padding(24.dp))
                }
                if (lavoro || attesa != null) CircularProgressIndicator()
            }
            messaggio?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        }
    }
}
