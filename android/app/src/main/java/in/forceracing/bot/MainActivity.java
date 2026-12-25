package in.forceracing.bot;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
  private boolean bridgeAttached = false;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    BotNotifier.ensureChannel(this);
    BotAlertJobService.schedule(this);
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
      ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 201);
    }
    GitHubUpdater.checkIfDue(this, true);
  }

  @Override
  public void onResume() {
    super.onResume();
    BotNotifier.setForegroundActive(true);
    GitHubUpdater.checkIfDue(this, true);
    if (bridge != null && bridge.getWebView() != null) {
      WebView wv = bridge.getWebView();
      if (!bridgeAttached) {
        wv.addJavascriptInterface(new NativeBridge(), "ForceRacingNative");
        bridgeAttached = true;
      }
      wv.setWebViewClient(new WebViewClient() {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
          Uri uri = request.getUrl();
          String host = uri.getHost() != null ? uri.getHost() : "";
          if ("https".equalsIgnoreCase(uri.getScheme()) &&
              (host.equals("force-racing.force-racing.workers.dev") || host.equals("forceracing.in"))) {
            return false;
          }
          String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "";
          if (!"https".equals(scheme) && !"mailto".equals(scheme) && !"tel".equals(scheme)) {
            return true;
          }
          try {
            Intent ext = new Intent(Intent.ACTION_VIEW, uri);
            ext.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(ext);
          } catch (Exception ignored) {}
          return true;
        }
      });
    }
  }

  @Override
  public void onPause() {
    BotNotifier.setForegroundActive(false);
    super.onPause();
  }

  private final class NativeBridge {
    private boolean isTrustedOrigin() {
      if (bridge == null || bridge.getWebView() == null) return false;
      String currentUrl = bridge.getWebView().getUrl();
      if (currentUrl == null) return false;
      try {
        Uri u = Uri.parse(currentUrl);
        String scheme = u.getScheme() != null ? u.getScheme().toLowerCase() : "";
        String host = u.getHost() != null ? u.getHost().toLowerCase() : "";
        if ("https".equals(scheme) && ("force-racing.force-racing.workers.dev".equals(host) || "forceracing.in".equals(host))) return true;
        if (("http".equals(scheme) || "https".equals(scheme) || "capacitor".equals(scheme)) && "localhost".equals(host)) return true;
      } catch (Exception ignored) {}
      return false;
    }

    @JavascriptInterface
    public void notify(String title, String body) {
      if (!isTrustedOrigin()) return;
      BotNotifier.show(getApplicationContext(), title, body);
    }

    @JavascriptInterface
    public void openExternal(String url) {
      if (!isTrustedOrigin()) return;
      runOnUiThread(() -> {
        if (url == null || url.trim().isEmpty()) return;
        try {
          Uri parsed = Uri.parse(url.trim());
          String scheme = parsed.getScheme() != null ? parsed.getScheme().toLowerCase() : "";
          if (!"https".equals(scheme) && !"mailto".equals(scheme) && !"tel".equals(scheme)) return;
          Intent i = new Intent(Intent.ACTION_VIEW, parsed);
          i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
          startActivity(i);
        } catch (Exception ignored) {}
      });
    }

    @JavascriptInterface
    public void setSession(String accessToken, String refreshToken) {
      if (!isTrustedOrigin()) return;
      BotNotifier.saveTokens(getApplicationContext(), accessToken, refreshToken);
      BotNotifier.seedLatestIfUnset(getApplicationContext());
      BotAlertJobService.schedule(getApplicationContext());
    }

    @JavascriptInterface
    public void clearSession() {
      if (!isTrustedOrigin()) return;
      BotNotifier.clearTokens(getApplicationContext());
    }

    @JavascriptInterface
    public void requestCamera() {
      runOnUiThread(() -> {
        if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
          ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.CAMERA}, 202);
        }
      });
    }

    @JavascriptInterface
    public void requestNotifications() {
      runOnUiThread(() -> {
        if (Build.VERSION.SDK_INT >= 33) {
          if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (ActivityCompat.shouldShowRequestPermissionRationale(MainActivity.this, Manifest.permission.POST_NOTIFICATIONS)) {
              ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 201);
            } else {
              ActivityCompat.requestPermissions(MainActivity.this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 201);
            }
            return;
          }
        }
        if (!NotificationManagerCompat.from(MainActivity.this).areNotificationsEnabled()) {
          Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
          startActivity(i);
        }
      });
    }

    @JavascriptInterface
    public String getAppVersion() {
      return BuildConfig.VERSION_NAME;
    }

    @JavascriptInterface
    public void checkForUpdates() {
      GitHubUpdater.checkIfDue(MainActivity.this, true);
    }

    @JavascriptInterface
    public void setStatusBarTheme(boolean isLight, String colorHex) {
      runOnUiThread(() -> {
        try {
          if (colorHex != null && colorHex.startsWith("#")) {
            getWindow().setStatusBarColor(Color.parseColor(colorHex));
          }
          WindowInsetsControllerCompat wic = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
          if (wic != null) {
            wic.setAppearanceLightStatusBars(isLight);
          }
        } catch (Exception ignored) {}
      });
    }
  }

  @Override
  public void onBackPressed() {
    if (bridge != null && bridge.getWebView() != null && bridge.getWebView().canGoBack()) {
      bridge.getWebView().goBack();
      return;
    }
    super.onBackPressed();
  }
}
