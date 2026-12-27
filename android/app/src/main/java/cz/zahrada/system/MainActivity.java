package cz.zahrada.system;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Zobrazí web Zahradního systému a zapne hlídání oznámení. */
public class MainActivity extends Activity {
    private static final String WEB = "https://adamsustacek.github.io/zahrada-syst-m/";

    /** Je aplikace právě na obrazovce? Pak oznámení ukazuje sám web. */
    static volatile boolean viditelna = false;

    private WebView web;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle stav) {
        super.onCreate(stav);
        web = new WebView(this);
        web.setFitsSystemWindows(true);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest r) {
                // cizí odkazy se otevřou v prohlížeči, aby neměly přístup k aplikaci
                if (r.getUrl().toString().startsWith(WEB)) return false;
                startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl()));
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Most(), "ZahradaApp");
        android.widget.FrameLayout obal = new android.widget.FrameLayout(this);
        obal.setFitsSystemWindows(true);
        obal.addView(web);
        setContentView(obal);
        web.loadUrl(WEB);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    /** Volá web po přihlášení. */
    private class Most {
        @JavascriptInterface
        public void setUser(String login) {
            Ulozeno.prihlasit(MainActivity.this, login);
            runOnUiThread(() -> {
                HlidacService.spustit(MainActivity.this);
                povolitBaterii();
            });
        }
    }

    /** Jednou požádá, aby systém aplikaci neuspával. */
    @SuppressLint("BatteryLife")
    private void povolitBaterii() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm.isIgnoringBatteryOptimizations(getPackageName()) || Ulozeno.uzZadanoOBaterii(this)) return;
        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:" + getPackageName())));
    }

    @Override
    protected void onResume() {
        super.onResume();
        viditelna = true;
        // při otevření zkontroluje i novou verzi
        if (Ulozeno.uzivatel(this) != null) HlidacService.spustit(this);
    }

    @Override
    protected void onPause() {
        viditelna = false;
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }
}
