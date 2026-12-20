package in.forceracing.bot;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class BotNotifier {
  private static final String CHANNEL_ID = "fr_alerts";
  private static final String PREFS = "fr_bot_native_prefs";
  private static final String KEY_ACCESS = "access_token";
  private static final String KEY_REFRESH = "refresh_token";
  private static final String KEY_LAST_ID = "last_msg_id";
  private static final String BASE_URL = "https://force-racing.force-racing.workers.dev";
  private static volatile boolean foregroundActive = false;

  private BotNotifier() {}

  public static void setForegroundActive(boolean active) {
    foregroundActive = active;
  }

  public static boolean hasSession(Context ctx) {
    if (ctx == null) return false;
    SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    return !sp.getString(KEY_ACCESS, "").isEmpty() || !sp.getString(KEY_REFRESH, "").isEmpty();
  }

  public static void ensureChannel(Context ctx) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Force Racing Alerts", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("Live recruitment, sponsorship, contact, and deployment alerts");
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
      }
    }
  }

  private static boolean isApplicationSubmission(String title, String body) {
    String hay = ((title != null ? title : "") + " " + (body != null ? body : "")).toUpperCase();
    return hay.contains("NEW RECRUITMENT")
      || hay.contains("NEW SPONSOR")
      || hay.contains("NEW CONTACT")
      || hay.contains("NEW DONAT")
      || hay.contains("NEW REGISTRATION")
      || hay.contains("NEW SUBMISSION")
      || hay.contains("SUBMISSION RECEIVED")
      || hay.contains("FR-REC-2026-")
      || hay.contains("FR-SPN-2026-")
      || hay.contains("FR-CNT-2026-")
      || hay.contains("FR26-SIM-")
      || hay.contains("FORCE RACING ID:");
  }

  public static void show(Context ctx, String title, String body) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
      return;
    }
    ensureChannel(ctx);
    int notifId = (int) (System.currentTimeMillis() & 0x7fffffff);
    Intent intent = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
    if (intent == null) {
      intent = new Intent(ctx, MainActivity.class);
      intent.setAction(Intent.ACTION_MAIN);
      intent.addCategory(Intent.CATEGORY_LAUNCHER);
    }
    intent.putExtra("from_notification", true);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    PendingIntent pi = PendingIntent.getActivity(ctx, notifId, intent,
      PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

    NotificationCompat.Builder nb = new NotificationCompat.Builder(ctx, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setLargeIcon(BitmapFactory.decodeResource(ctx.getResources(), R.mipmap.ic_launcher))
      .setContentTitle(title != null && !title.isEmpty() ? title : "Force Racing")
      .setContentText(body)
      .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setDefaults(NotificationCompat.DEFAULT_ALL)
      .setAutoCancel(true)
      .setContentIntent(pi);

    NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    if (nm != null) {
      nm.notify(notifId, nb.build());
    }
  }

  public static void saveTokens(Context ctx, String access, String refresh) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .putString(KEY_ACCESS, access != null ? access : "")
      .putString(KEY_REFRESH, refresh != null ? refresh : "")
      .apply();
  }

  public static void clearTokens(Context ctx) {
    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
      .remove(KEY_ACCESS)
      .remove(KEY_REFRESH)
      .remove(KEY_LAST_ID)
      .apply();
  }

  public static void seedLatestIfUnset(Context ctx) {
    if (ctx == null) return;
    SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    if (!sp.getString(KEY_LAST_ID, "").isEmpty()) return;
    final Context appCtx = ctx.getApplicationContext();
    new Thread(() -> pollLatestAndNotifyInternal(appCtx, false)).start();
  }

  public static boolean pollLatestAndNotify(Context ctx) {
    return pollLatestAndNotifyInternal(ctx, true);
  }

  private static synchronized boolean pollLatestAndNotifyInternal(Context ctx, boolean notifyIfNew) {
    SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    String access = sp.getString(KEY_ACCESS, "");
    String refresh = sp.getString(KEY_REFRESH, "");
    if (access.isEmpty() && refresh.isEmpty()) return false;

    try {
      JSONObject latest = fetchLatest(access);
      if (latest == null && !refresh.isEmpty()) {
        String[] next = refreshTokens(refresh);
        if (next != null) {
          saveTokens(ctx, next[0], next[1]);
          latest = fetchLatest(next[0]);
        }
      }
      if (latest == null) return false;
      String msgId = latest.optString("id", "");
      String body = latest.optString("body", "");
      String title = latest.optString("title", "Force Racing");
      if (body.isEmpty()) return true;

      String marker = !msgId.isEmpty() ? msgId : body;
      String prev = sp.getString(KEY_LAST_ID, "");
      if (prev.isEmpty()) {
        sp.edit().putString(KEY_LAST_ID, marker).apply();
        return true;
      }
      if (!prev.equals(marker)) {
        sp.edit().putString(KEY_LAST_ID, marker).apply();
        if (notifyIfNew && !foregroundActive && isApplicationSubmission(title, body)) {
          show(ctx, title, body);
        }
      }
      return true;
    } catch (Exception ignored) {
      return false;
    }
  }

  private static JSONObject fetchLatest(String access) {
    if (access == null || access.isEmpty()) return null;
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(BASE_URL + "/api/bot/push/latest").openConnection();
      conn.setRequestMethod("GET");
      conn.setConnectTimeout(8000);
      conn.setReadTimeout(8000);
      conn.setRequestProperty("Authorization", "Bearer " + access);
      if (conn.getResponseCode() != 200) return null;
      StringBuilder sb = new StringBuilder();
      try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
      }
      return new JSONObject(sb.toString());
    } catch (Exception e) {
      return null;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  private static String[] refreshTokens(String refresh) {
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(BASE_URL + "/api/bot/auth/refresh").openConnection();
      conn.setRequestMethod("POST");
      conn.setDoOutput(true);
      conn.setConnectTimeout(8000);
      conn.setReadTimeout(8000);
      conn.setRequestProperty("Content-Type", "application/json");
      conn.setRequestProperty("Origin", BASE_URL);
      byte[] payload = new JSONObject().put("refresh_token", refresh).toString().getBytes(StandardCharsets.UTF_8);
      try (OutputStream os = conn.getOutputStream()) { os.write(payload); }
      if (conn.getResponseCode() != 200) return null;
      StringBuilder sb = new StringBuilder();
      try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
      }
      JSONObject json = new JSONObject(sb.toString());
      String a = json.optString("access_token", "");
      String r = json.optString("refresh_token", "");
      return (!a.isEmpty() && !r.isEmpty()) ? new String[]{a, r} : null;
    } catch (Exception e) {
      return null;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }
}
