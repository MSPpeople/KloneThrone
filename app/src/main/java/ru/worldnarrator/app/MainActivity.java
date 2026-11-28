package ru.worldnarrator.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;

/**
 * «Мир-рассказчик» на телефоне: обёртка вокруг страницы, которую отдаёт программа на вашем ПК.
 * Всё считает ПК (ИИ и файлы миров остаются на нём), приложение только показывает страницу.
 * Три экрана: ввод адреса ПК, сама страница, ошибка связи.
 */
public class MainActivity extends Activity {
    private static final String PREFS = "world_narrator";
    private static final String KEY_URL = "url";
    private static final int REQ_FILE = 41;
    private static final int BG = Color.parseColor("#0E1014");
    private static final int FG = Color.parseColor("#E8EAF0");
    private static final int MUTED = Color.parseColor("#9AA3B5");
    private static final int ACCENT = Color.parseColor("#F0A93E");

    private SharedPreferences prefs;
    private FrameLayout root;
    private WebView web;
    private LinearLayout setupView;
    private LinearLayout errorView;
    private EditText addressInput;
    private TextView setupNote;
    private TextView errorText;
    private ValueCallback<Uri[]> filePicker;
    private boolean loadFailed;

    // ------------------------------------------------------------------ запуск
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);

        buildWebView();
        buildSetupView();
        buildErrorView();

        String url = prefs.getString(KEY_URL, "");
        if (url.isEmpty()) {
            showSetup("");
        } else {
            openServer(url);
        }
    }

    // ------------------------------------------------------------------ страница
    private void buildWebView() {
        web = new WebView(this);
        web.setBackgroundColor(BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // здесь страница хранит вход и оформление
        s.setAllowFileAccess(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setSupportZoom(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap icon) {
                loadFailed = false;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (!loadFailed) {
                    showWeb();
                }
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) {
                    loadFailed = true;
                    showError(String.valueOf(err.getDescription()));
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri target = req.getUrl();
                Uri server = Uri.parse(prefs.getString(KEY_URL, ""));
                if (target.getHost() != null && target.getHost().equals(server.getHost())) {
                    return false;               // свои страницы остаются в приложении
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, target));    // чужие ссылки открывает браузер
                } catch (ActivityNotFoundException ignored) {
                    // нечем открыть: просто ничего не делаем
                }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (filePicker != null) {
                    filePicker.onReceiveValue(null);
                }
                filePicker = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);    // выбор аватарки и других файлов
                } catch (ActivityNotFoundException e) {
                    filePicker = null;
                    toast("Не нашлось программы для выбора файла");
                    return false;
                }
                return true;
            }
        });
        web.setVisibility(View.GONE);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------------ экран адреса
    private void buildSetupView() {
        setupView = column();
        setupView.addView(text("Мир-рассказчик", 26, FG, true));
        setupView.addView(text("Введите адрес ПК, на котором запущен «Мир-рассказчик». Это тот адрес, который вы "
                + "открывали в браузере телефона, например 192.168.1.5:8765. Телефон и ПК должны быть в одной сети "
                + "(или соединены через Radmin, Tailscale и т. п.). Адрес показан в окне на ПК: Настройки, телефонный "
                + "доступ.", 15, MUTED, false), gap(12));

        addressInput = new EditText(this);
        addressInput.setHint("192.168.1.5:8765");
        addressInput.setHintTextColor(MUTED);
        addressInput.setTextColor(FG);
        addressInput.setSingleLine(true);
        addressInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addressInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressInput.setOnEditorActionListener((v, action, ev) -> {
            connect();
            return true;
        });
        setupView.addView(addressInput, gap(20));

        Button go = button("Подключиться");
        go.setOnClickListener(v -> connect());
        setupView.addView(go, gap(14));

        setupNote = text("", 14, Color.parseColor("#FF6B6B"), false);
        setupView.addView(setupNote, gap(10));

        setupView.setVisibility(View.GONE);
        root.addView(setupView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void connect() {
        String url = normalize(addressInput.getText().toString());
        if (url.isEmpty() || Uri.parse(url).getHost() == null || Uri.parse(url).getHost().isEmpty()) {
            setupNote.setText("Введите адрес, например 192.168.1.5:8765");
            return;
        }
        setupNote.setText("");
        prefs.edit().putString(KEY_URL, url).apply();
        openServer(url);
    }

    /** Добавляет http://, если схема не указана; остальное (порт, путь) остаётся как введено. */
    static String normalize(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) {
            return "";
        }
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        return s;
    }

    // ------------------------------------------------------------------ экран ошибки
    private void buildErrorView() {
        errorView = column();
        errorView.addView(text("Нет связи с ПК", 22, FG, true));
        errorText = text("", 15, MUTED, false);
        errorView.addView(errorText, gap(10));
        errorView.addView(text("Проверьте, что «Мир-рассказчик» запущен на ПК, включён телефонный доступ и телефон "
                + "в той же сети.", 15, MUTED, false), gap(10));
        Button retry = button("Повторить");
        retry.setOnClickListener(v -> openServer(prefs.getString(KEY_URL, "")));
        errorView.addView(retry, gap(20));
        Button change = button("Изменить адрес");
        change.setOnClickListener(v -> showSetup(prefs.getString(KEY_URL, "")));
        errorView.addView(change, gap(10));
        errorView.setVisibility(View.GONE);
        root.addView(errorView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
    }

    // ------------------------------------------------------------------ переключение экранов
    private void openServer(String url) {
        loadFailed = false;
        setupView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        web.loadUrl(url);
    }

    private void showWeb() {
        setupView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
    }

    private void showSetup(String current) {
        web.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        setupView.setVisibility(View.VISIBLE);
        addressInput.setText(current.replaceFirst("^http://", ""));
        setupNote.setText("");
    }

    private void showError(String why) {
        web.setVisibility(View.GONE);
        setupView.setVisibility(View.GONE);
        errorText.setText(why);
        errorView.setVisibility(View.VISIBLE);
    }

    // ------------------------------------------------------------------ системные кнопки и результаты
    @Override
    public void onBackPressed() {
        if (setupView.getVisibility() == View.VISIBLE && !prefs.getString(KEY_URL, "").isEmpty()) {
            openServer(prefs.getString(KEY_URL, ""));
        } else if (web.getVisibility() == View.VISIBLE && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == REQ_FILE && filePicker != null) {
            filePicker.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            filePicker = null;
            return;
        }
        super.onActivityResult(request, result, data);
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    // ------------------------------------------------------------------ мост для страницы
    /** Страница вызывает эти методы как window.AndroidApp.…; доступны только странице вашего ПК. */
    public class Bridge {
        @JavascriptInterface
        public void changeServer() {
            runOnUiThread(() -> showSetup(prefs.getString(KEY_URL, "")));
        }

        @JavascriptInterface
        public String server() {
            return prefs.getString(KEY_URL, "");
        }

        @JavascriptInterface
        public void saveFile(String name, String mime, String base64) {
            try {
                String safe = name == null ? "file" : name.replaceAll("[^A-Za-z0-9._-]", "_");
                if (safe.length() > 80) {
                    safe = safe.substring(safe.length() - 80);
                }
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                cv.put(MediaStore.Downloads.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/WorldNarrator");
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) {
                    throw new IllegalStateException("не удалось создать файл");
                }
                try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                    if (os == null) {
                        throw new IllegalStateException("не удалось открыть файл");
                    }
                    os.write(Base64.decode(base64, Base64.DEFAULT));
                }
                toast("Сохранено: Загрузки/WorldNarrator/" + safe);
            } catch (Exception e) {
                toast("Не удалось сохранить: " + e.getMessage());
            }
        }

        @JavascriptInterface
        public void toast(String message) {
            MainActivity.this.toast(message);
        }
    }

    private void toast(String message) {
        runOnUiThread(() -> Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show());
    }

    // ------------------------------------------------------------------ мелочи интерфейса
    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(dp(24), dp(24), dp(24), dp(24));
        c.setBackgroundColor(BG);
        return c;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor("#1A1203"));
        b.setBackgroundColor(ACCENT);
        return b;
    }

    private LinearLayout.LayoutParams gap(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(topDp);
        return p;
    }
}
