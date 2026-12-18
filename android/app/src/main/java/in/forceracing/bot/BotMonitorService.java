package in.forceracing.bot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.IBinder;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

/**
 * Persistent foreground service that polls for new Force Racing bot alerts
 * (recruitment, sponsorship, contact, deployments) even when the app is closed.
 */
public class BotMonitorService extends Service {
  private static final String MONITOR_CHANNEL_ID = "fr_monitor";
  private static final int FOREGROUND_ID = 4208;
  private static final long POLL_INTERVAL_MS = 20_000L;
  private static final long ERROR_BACKOFF_MS = 60_000L;
  private static final String ACTION_STOP = "in.forceracing.bot.ACTION_STOP_MONITOR";

  private volatile boolean running = false;
  private final Object wakeLockObj = new Object();
  private Thread workerThread;
  private ConnectivityManager.NetworkCallback networkCallback;

  public static void start(Context ctx) {
    if (ctx == null || !BotNotifier.hasSession(ctx)) return;
    Intent intent = new Intent(ctx, BotMonitorService.class);
    try {
      ContextCompat.startForegroundService(ctx, intent);
    } catch (Exception ignored) {
      // Fallback: JobScheduler remains scheduled if foreground start is restricted
    }
  }

  public static void stop(Context ctx) {
    if (ctx == null) return;
    try {
      ctx.stopService(new Intent(ctx, BotMonitorService.class));
    } catch (Exception ignored) {}
  }

  @Override
  public void onCreate() {
    super.onCreate();
    ensureMonitorChannel();
    registerNetworkCallback();
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    if ((intent != null && ACTION_STOP.equals(intent.getAction())) || !BotNotifier.hasSession(this)) {
      stopSelfCompat();
      return START_NOT_STICKY;
    }

    startForeground(FOREGROUND_ID, buildForegroundNotification());
    startWorkerIfNeeded();
    wakeWorker();
    return START_STICKY;
  }

  @Override
  public void onTaskRemoved(Intent rootIntent) {
    BotAlertJobService.schedule(getApplicationContext());
    super.onTaskRemoved(rootIntent);
  }

  @Override
  public void onDestroy() {
    running = false;
    wakeWorker();
    unregisterNetworkCallback();
    super.onDestroy();
  }

  @Nullable
  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }

  private void startWorkerIfNeeded() {
    if (running && workerThread != null && workerThread.isAlive()) return;
    running = true;
    workerThread = new Thread(() -> {
      while (running) {
        if (!BotNotifier.hasSession(getApplicationContext())) {
          stopSelfCompat();
          break;
        }
        boolean ok = BotNotifier.pollLatestAndNotify(getApplicationContext());
        long waitMs = ok ? POLL_INTERVAL_MS : ERROR_BACKOFF_MS;
        synchronized (wakeLockObj) {
          if (!running) break;
          try {
            wakeLockObj.wait(waitMs);
          } catch (InterruptedException ignored) {}
        }
      }
    }, "FRBotMonitor");
    workerThread.setDaemon(true);
    workerThread.start();
  }

  private void wakeWorker() {
    synchronized (wakeLockObj) {
      wakeLockObj.notifyAll();
    }
  }

  @SuppressWarnings("deprecation")
  private void stopSelfCompat() {
    running = false;
    wakeWorker();
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE);
    } else {
      stopForeground(true);
    }
    stopSelf();
  }

  private void ensureMonitorChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm != null && nm.getNotificationChannel(MONITOR_CHANNEL_ID) == null) {
        NotificationChannel ch = new NotificationChannel(
          MONITOR_CHANNEL_ID,
          "Background Alert Listener",
          NotificationManager.IMPORTANCE_MIN
        );
        ch.setDescription("Keeps Force Racing recruitment and team alerts active when the app is closed");
        ch.setShowBadge(false);
        ch.enableVibration(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
      }
    }
  }

  private Notification buildForegroundNotification() {
    Intent openIntent = new Intent(this, MainActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    PendingIntent pi = PendingIntent.getActivity(
      this, 1002, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
    );

    return new NotificationCompat.Builder(this, MONITOR_CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("Force Racing Alerts Active")
      .setContentText("Listening for recruitment & team alerts")
      .setPriority(NotificationCompat.PRIORITY_MIN)
      .setOngoing(true)
      .setSilent(true)
      .setShowWhen(false)
      .setContentIntent(pi)
      .build();
  }

  private void registerNetworkCallback() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
    try {
      ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
      if (cm == null) return;
      networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
          wakeWorker();
        }
      };
      cm.registerDefaultNetworkCallback(networkCallback);
    } catch (Exception ignored) {}
  }

  private void unregisterNetworkCallback() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || networkCallback == null) return;
    try {
      ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
      if (cm != null) cm.unregisterNetworkCallback(networkCallback);
    } catch (Exception ignored) {}
    networkCallback = null;
  }
}
