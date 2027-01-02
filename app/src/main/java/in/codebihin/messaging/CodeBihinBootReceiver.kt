package `in`.codebihin.messaging

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Restarts CodeBihin background notification sync after phone reboot or app update.
 */
class CodeBihinBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            CodeBihinSyncService.startSafe(context)
        }
    }
}
