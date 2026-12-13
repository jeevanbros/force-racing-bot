package in.forceracing.bot;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    GitHubUpdater.checkIfDue(this, true);
  }

  @Override
  public void onResume() {
    super.onResume();
    GitHubUpdater.checkIfDue(this, false);
    if (bridge != null && bridge.getWebView() != null) {
      bridge.getWebView().setWebViewClient(new WebViewClient() {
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

  @Override
  public void onBackPressed() {
    if (bridge != null && bridge.getWebView() != null && bridge.getWebView().canGoBack()) {
      bridge.getWebView().goBack();
      return;
    }
    super.onBackPressed();
  }
}
