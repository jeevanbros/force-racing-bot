package in.forceracing.bot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Restarts background alert monitoring after device reboot or app update.
 */
public class BootReceiver extends BroadcastReceiver {
  @Override
  public void onReceive(Context context, Intent intent) {
    if (context == null || intent == null) return;
    String action = intent.getAction();
    if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
      if (BotNotifier.hasSession(context)) {
        BotAlertJobService.schedule(context);
        BotMonitorService.start(context);
      }
    }
  }
}
