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
    @JavascriptInterface
    public void notify(String title, String body) {
      BotNotifier.show(getApplicationContext(), title, body);
    }

    @JavascriptInterface
    public void openExternal(String url) {
      runOnUiThread(() -> {
        if (url == null || url.trim().isEmpty()) return;
        try {
          Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()));
          i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
          startActivity(i);
        } catch (Exception ignored) {}
      });
    }

    @JavascriptInterface
    public void setSession(String accessToken, String refreshToken) {
      BotNotifier.saveTokens(getApplicationContext(), accessToken, refreshToken);
      BotNotifier.seedLatestIfUnset(getApplicationContext());
      BotAlertJobService.schedule(getApplicationContext());
    }

    @JavascriptInterface
    public void clearSession() {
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
