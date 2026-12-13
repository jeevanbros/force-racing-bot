package in.forceracing.bot;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
  private boolean bridgeAttached = false;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    BotNotifier.ensureChannel(this);
    BotAlertJobService.schedule(this);
    GitHubUpdater.checkIfDue(this, true);
    new Handler(Looper.getMainLooper()).postDelayed(this::promptNotificationsIfNeeded, 1200);
  }

  private void promptNotificationsIfNeeded() {
    if (isFinishing()) return;
    if (Build.VERSION.SDK_INT >= 33) {
      if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 201);
      }
    }
  }

  @Override
  public void onResume() {
    super.onResume();
    GitHubUpdater.checkIfDue(this, false);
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
          startActivity(new Intent(Intent.ACTION_VIEW, uri));
          return true;
        }
      });
    }
  }

  private final class NativeBridge {
    @JavascriptInterface
    public void notify(String title, String body) {
      BotNotifier.show(getApplicationContext(), title, body);
    }

    @JavascriptInterface
    public void setSession(String accessToken, String refreshToken) {
      BotNotifier.saveTokens(getApplicationContext(), accessToken, refreshToken);
      BotAlertJobService.schedule(getApplicationContext());
    }

    @JavascriptInterface
    public void clearSession() {
      BotNotifier.clearTokens(getApplicationContext());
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
    public void checkForUpdates() {
      GitHubUpdater.checkIfDue(MainActivity.this, true);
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
