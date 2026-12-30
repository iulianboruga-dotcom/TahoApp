package ro.upt.tahoapp.tracking

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import ro.upt.tahoapp.data.AppDatabase
import ro.upt.tahoapp.data.VehicleMark

/** Butoanele din notificarea „Pe motocicleta”: salveaza motocicleta aleasa. */
class ContextActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_MOTO) return
        val label = intent.getStringExtra(EXTRA_LABEL) ?: return
        val time = intent.getLongExtra(EXTRA_TIME, System.currentTimeMillis())
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppDatabase.get(app).vehicleMarkDao()
                    .insert(VehicleMark(timeUtc = time, kind = VehicleMark.MOTO, label = label))
                (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .cancel(ContextNotifier.MOTO_ID)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_MOTO = "ro.upt.tahoapp.action.MOTO"
        const val EXTRA_LABEL = "label"
        const val EXTRA_TIME = "time"
    }
}
