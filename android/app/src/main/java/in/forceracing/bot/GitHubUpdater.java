package in.forceracing.bot;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

public final class GitHubUpdater {
  private static final String REPO_API = "https://api.github.com/repos/jeevanbros/force-racing-bot/releases/latest";
  private static final String PREFS = "fr_updater_prefs";
  private static final String KEY_LAST_CHECK = "last_check_ms";
  private static final String CHANNEL_ID = "Updates";
  private static final long RECHECK_COOLDOWN_MS = 10L * 1000L;
  private static volatile boolean dialogOpen = false;
  private static volatile long lastCheckMemoryMs = 0L;

  private GitHubUpdater() {}

  public static void checkIfDue(final Activity activity, boolean forceOnLaunch) {
    if (dialogOpen) return;
    long now = System.currentTimeMillis();
    if (!forceOnLaunch && (now - lastCheckMemoryMs) < RECHECK_COOLDOWN_MS) return;
    lastCheckMemoryMs = now;
    activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_CHECK, now).apply();

    new Thread(() -> {
      try {
        HttpURLConnection conn = (HttpURLConnection) new URL(REPO_API).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "ForceRacingBot-Android");
        if (conn.getResponseCode() != 200) return;

        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
          String line;
          while ((line = br.readLine()) != null) sb.append(line);
        }
        JSONObject rel = new JSONObject(sb.toString());
        String tag = rel.optString("tag_name", "").trim();
        if (tag.isEmpty() || compareSemver(tag, BuildConfig.VERSION_NAME) <= 0) return;

        JSONArray assets = rel.optJSONArray("assets");
        if (assets == null) return;
        String apkUrl = null, shaUrl = null;
        for (int i = 0; i < assets.length(); i++) {
          JSONObject a = assets.getJSONObject(i);
          String name = a.optString("name", "");
          String dl = a.optString("browser_download_url", "");
          if (!dl.startsWith("https://")) continue;
          if (name.endsWith(".apk")) apkUrl = dl;
          else if (name.endsWith(".sha256")) shaUrl = dl;
        }
        if (apkUrl == null || shaUrl == null) return;

        final String finalApkUrl = apkUrl;
        final String expectedSha = fetchSha256(shaUrl);
        if (expectedSha == null) return;

        activity.runOnUiThread(() -> {
          if (activity.isFinishing() || dialogOpen) return;
          dialogOpen = true;
          showUpdateNotification(activity, tag);
          new AlertDialog.Builder(activity)
            .setTitle("Update available (" + tag + ")")
            .setMessage("A newer version of Force Racing Bot is ready to download and install.")
            .setCancelable(false)
            .setPositiveButton("Update", (d, w) -> {
              dialogOpen = false;
              android.widget.Toast.makeText(activity, "Downloading " + tag + " in background...", android.widget.Toast.LENGTH_SHORT).show();
              downloadAndInstall(activity, finalApkUrl, expectedSha, tag);
            })
            .setNegativeButton("Later", (d, w) -> dialogOpen = false)
            .show();
        });
      } catch (Exception ignored) {
        // Silent fallback on offline or GitHub API rate limits
      }
    }).start();
  }

  private static String fetchSha256(String shaUrl) {
    try {
      HttpURLConnection conn = (HttpURLConnection) new URL(shaUrl).openConnection();
      conn.setConnectTimeout(8000);
      conn.setReadTimeout(8000);
      if (conn.getResponseCode() != 200) return null;
      try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
        String line = br.readLine();
        if (line == null) return null;
        String token = line.trim().split("\\s+")[0].toLowerCase();
        return token.matches("^[0-9a-f]{64}$") ? token : null;
      }
    } catch (Exception e) {
      return null;
    }
  }

  private static void showUpdateNotification(Activity activity, String tag) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
      ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
      return;
    }
    NotificationManager nm = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
    if (nm == null) return;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Updates", NotificationManager.IMPORTANCE_DEFAULT);
      nm.createNotificationChannel(ch);
    }
    NotificationCompat.Builder b = new NotificationCompat.Builder(activity, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("Force Racing Bot " + tag + " available")
      .setContentText("Open the app to download and install the verified update.")
      .setAutoCancel(true);
    nm.notify(2026, b.build());
  }

  private static void downloadAndInstall(final Activity activity, String apkUrl, final String expectedSha, String tag) {
    if (!apkUrl.startsWith("https://")) return;
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()) {
      new AlertDialog.Builder(activity)
        .setTitle("Allow app installs")
        .setMessage("Enable \"Allow from this source\" for Force Racing Bot to install updates.")
        .setPositiveButton("Open Settings", (d, w) -> {
          Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.getPackageName()));
          activity.startActivity(intent);
        })
        .setNegativeButton("Cancel", null)
        .show();
      return;
    }

    final File outFile = new File(activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "force-racing-bot-" + tag + ".apk");
    if (outFile.exists()) outFile.delete();

    DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
    if (dm == null) return;
    DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl))
      .setTitle("Force Racing Bot " + tag)
      .setDescription("Downloading verified update")
      .setDestinationUri(Uri.fromFile(outFile))
      .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
    final long downloadId = dm.enqueue(req);

    BroadcastReceiver rx = new BroadcastReceiver() {
      @Override public void onReceive(Context ctx, Intent intent) {
        long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
        if (id != downloadId) return;
        try { activity.unregisterReceiver(this); } catch (Exception ignored) {}
        DownloadManager.Query q = new DownloadManager.Query().setFilterById(downloadId);
        try (Cursor c = dm.query(q)) {
          if (c != null && c.moveToFirst()) {
            int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (st == DownloadManager.STATUS_SUCCESSFUL && verifySha256(outFile, expectedSha)) {
              Uri contentUri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".fileprovider", outFile);
              Intent install = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(contentUri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
              activity.startActivity(install);
            }
          }
        } catch (Exception ignored) {}
      }
    };
    ContextCompat.registerReceiver(
      activity,
      rx,
      new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
      ContextCompat.RECEIVER_EXPORTED
    );
  }

  private static boolean verifySha256(File file, String expectedHex) {
    try (FileInputStream fis = new FileInputStream(file)) {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] buf = new byte[8192];
      int n;
      while ((n = fis.read(buf)) > 0) md.update(buf, 0, n);
      byte[] digest = md.digest();
      StringBuilder hex = new StringBuilder();
      for (byte b : digest) hex.append(String.format("%02x", b));
      return hex.toString().equalsIgnoreCase(expectedHex);
    } catch (Exception e) {
      return false;
    }
  }

  static int compareSemver(String a, String b) {
    int[] pa = parseVer(a), pb = parseVer(b);
    for (int i = 0; i < 3; i++) {
      if (pa[i] != pb[i]) return Integer.compare(pa[i], pb[i]);
    }
    return 0;
  }

  private static int[] parseVer(String v) {
    String clean = v.replaceFirst("^[vV]", "").split("-")[0];
    String[] parts = clean.split("\\.");
    int[] out = new int[]{0, 0, 0};
    for (int i = 0; i < Math.min(3, parts.length); i++) {
      try { out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); } catch (Exception ignored) {}
    }
    return out;
  }
}
