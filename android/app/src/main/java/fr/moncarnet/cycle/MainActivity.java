package fr.moncarnet.cycle;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {

    private static final int REQ_EXPORT = 1;
    private static final int REQ_CHOOSE = 2;
    private static final int REQ_UNLOCK = 3;
    private static final int REQ_NOTIF = 4;

    private WebView web;
    private View lockScreen;
    private DbHelper dbh;
    private ValueCallback<Uri[]> chooserCb;
    private String pendingExport;

    private boolean unlocked;
    private boolean authRunning;
    /** Vrai pendant qu'un écran système ouvert par l'appli (fichiers, impression) est affiché. */
    private boolean external;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Pas de capture d'écran ni d'aperçu dans la liste des applis récentes
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dbh = new DbHelper(this);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true; // aucune navigation externe
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onJsConfirm(WebView v, String url, String msg, final JsResult r) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                        .setPositiveButton("Remplacer", (d, w) -> r.confirm())
                        .setNegativeButton("Annuler", (d, w) -> r.cancel())
                        .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (chooserCb != null) chooserCb.onReceiveValue(null);
                chooserCb = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    external = true;
                    startActivityForResult(i, REQ_CHOOSE);
                } catch (Exception e) {
                    external = false;
                    chooserCb = null;
                    return false;
                }
                return true;
            }
        });

        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        FrameLayout root = new FrameLayout(this);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(night ? 0xFF161014 : 0xFFFAF6F8);
        root.addView(web);
        lockScreen = buildLockScreen(night);
        root.addView(lockScreen);
        setContentView(root);
        web.loadUrl("file:///android_asset/index.html");
    }

    private View buildLockScreen(boolean night) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(night ? 0xFF161014 : 0xFFFAF6F8);
        l.setClickable(true);
        TextView t = new TextView(this);
        t.setText("Mon carnet est verrouillé");
        t.setTextSize(20);
        t.setTextColor(night ? 0xFFF4E9F0 : 0xFF2A1C26);
        t.setPadding(32, 32, 32, 48);
        Button btn = new Button(this);
        btn.setText("Déverrouiller");
        btn.setOnClickListener(v -> authenticate());
        l.addView(t);
        l.addView(btn, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return l;
    }

    private boolean secure() {
        return ((KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE)).isDeviceSecure();
    }

    private void showLocked(boolean locked) {
        lockScreen.setVisibility(locked ? View.VISIBLE : View.GONE);
        web.setVisibility(locked ? View.INVISIBLE : View.VISIBLE);
    }

    private void onUnlocked() {
        unlocked = true;
        authRunning = false;
        showLocked(false);
        web.evaluateJavascript("window.onResume&&window.onResume()", null);
    }

    private void authenticate() {
        if (authRunning) return;
        if (!secure()) {
            onUnlocked();
            return;
        }
        authRunning = true;
        if (Build.VERSION.SDK_INT >= 29) {
            BiometricPrompt.Builder b = new BiometricPrompt.Builder(this).setTitle("Mon carnet");
            if (Build.VERSION.SDK_INT >= 30) {
                b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else {
                b.setDeviceCredentialAllowed(true);
            }
            b.build().authenticate(new CancellationSignal(), getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                            onUnlocked();
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence msg) {
                            authRunning = false;
                        }
                    });
        } else {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            Intent i = km.createConfirmDeviceCredentialIntent("Mon carnet", null);
            if (i != null) startActivityForResult(i, REQ_UNLOCK);
            else onUnlocked();
        }
    }

    /** Retour par l'icône ou une notification : on redemande toujours le déverrouillage. */
    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!authRunning) {
            unlocked = false;
            promptShown = false;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        external = false;
        if (unlocked) {
            web.evaluateJavascript("window.onResume&&window.onResume()", null);
        } else {
            showLocked(secure());
            // La demande n'est lancée qu'une fois ; si elle est annulée, le bouton permet de réessayer
            if (!promptShown) {
                promptShown = true;
                authenticate();
            }
        }
    }

    private boolean promptShown;

    @Override
    protected void onStop() {
        super.onStop();
        // Reverrouillage dès que l'appli quitte l'écran
        if (!external && !authRunning && !isChangingConfigurations()) {
            unlocked = false;
            promptShown = false;
            showLocked(secure());
        }
    }

    @Override
    public void onBackPressed() {
        if (!unlocked) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("window.onBack?window.onBack():false", handled -> {
            if (!"true".equals(handled)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_UNLOCK) {
            authRunning = false;
            if (res == RESULT_OK) onUnlocked();
        } else if (req == REQ_CHOOSE) {
            if (chooserCb != null) {
                chooserCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
                chooserCb = null;
            }
        } else if (req == REQ_EXPORT) {
            if (res == RESULT_OK && data != null && data.getData() != null && pendingExport != null) {
                try (OutputStream os = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    os.write(pendingExport.getBytes(StandardCharsets.UTF_8));
                    Toast.makeText(this, "Sauvegarde enregistrée", Toast.LENGTH_SHORT).show();
                    web.evaluateJavascript("window.onExportDone&&window.onExportDone()", null);
                } catch (Exception e) {
                    Toast.makeText(this, "Échec de la sauvegarde", Toast.LENGTH_LONG).show();
                }
            }
            pendingExport = null;
        }
    }

    private boolean notificationsAllowed() {
        return ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).areNotificationsEnabled();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        if (req == REQ_NOTIF) web.evaluateJavascript("window.onResume&&window.onResume()", null);
    }

    /** Pont JavaScript <-> Android. */
    private class Bridge {
        /** Retourne null en cas d'erreur, pour que l'interface n'écrase rien. */
        @JavascriptInterface
        public String load() {
            try {
                return dbh.loadJson();
            } catch (Exception e) {
                return null;
            }
        }

        @JavascriptInterface
        public boolean save(String json) {
            try {
                dbh.saveJson(json);
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void schedule(String json) {
            Reminders.update(getApplicationContext(), json);
        }

        @JavascriptInterface
        public boolean isSecure() {
            return secure();
        }

        @JavascriptInterface
        public boolean notificationsAllowed() {
            return MainActivity.this.notificationsAllowed();
        }

        @JavascriptInterface
        public void requestNotifications() {
            runOnUiThread(() -> {
                external = true;
                boolean ask = Build.VERSION.SDK_INT >= 33
                        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        && !getPreferences(MODE_PRIVATE).getBoolean("asked", false);
                if (ask) {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
                } else if (Build.VERSION.SDK_INT >= 26) {
                    startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                }
            });
        }

        @JavascriptInterface
        public void exportJson(final String name, final String json) {
            runOnUiThread(() -> {
                pendingExport = json;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/json");
                i.putExtra(Intent.EXTRA_TITLE, name);
                external = true;
                startActivityForResult(i, REQ_EXPORT);
            });
        }

        @JavascriptInterface
        public void print() {
            runOnUiThread(() -> {
                external = true;
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                pm.print("Bilan", web.createPrintDocumentAdapter("Bilan"), new PrintAttributes.Builder().build());
            });
        }
    }
}
