package blog.argosnewdreams.argo.live

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import blog.argosnewdreams.argo.AZIONE_LIVE
import blog.argosnewdreams.argo.ArgoApp
import blog.argosnewdreams.argo.MainActivity
import blog.argosnewdreams.argo.R

/**
 * Servizio in primo piano di tipo «microfono» per Argo Live: la conversazione continua a schermo spento
 * (telefono in tasca o nel supporto dell'auto). Non registra nulla: tiene vivo il processo e mostra l'avviso.
 */
class ServizioLive : Service() {

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val apri = PendingIntent.getActivity(
            this, 1,
            Intent(this, MainActivity::class.java).setAction(AZIONE_LIVE).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notifica = NotificationCompat.Builder(this, ArgoApp.CANALE_REGISTRAZIONE)
            .setSmallIcon(R.drawable.ic_stat_argo)
            .setContentTitle(getString(R.string.notifica_live_titolo))
            .setContentText(getString(R.string.notifica_live_testo))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(apri)
            .build()
        ServiceCompat.startForeground(this, ID_NOTIFICA, notifica, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ID_NOTIFICA = 3

        fun avvia(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, ServizioLive::class.java)) }
        }

        fun ferma(context: Context) {
            context.stopService(Intent(context, ServizioLive::class.java))
        }
    }
}
