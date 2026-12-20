package local.wifishare.app;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.*;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private WebView web;
    private LinearLayout root;
    private String server = "";
    private ValueCallback<Uri[]> fileCallback;
    private PhoneDownload downloadJob;
    private LinearLayout downloadPanel;
    private TextView downloadName, downloadStatus, downloadAction, downloadClose;
    private ProgressBar downloadProgress;
    private final int blue = Color.rgb(0, 122, 255), bg = Color.rgb(245, 245, 247);
    private SharedPreferences prefs;
    private boolean onConnectScreen;
    private Discovery discovery;
    private Discovery.Device selected;
    private TextView connectionInfo, computerName;
    private EditText passwordField, addressField;
    private Button connectButton;
    private volatile int connectionGeneration = 0;
    private boolean connecting;
    private boolean manualMode;
    private final Handler reconnectHandler = new Handler(Looper.getMainLooper());
    private android.net.ConnectivityManager.NetworkCallback networkCallback;
    private String wifiFingerprint = "";
    private int dp(int n) {
        return (int) (n * getResources().getDisplayMetrics().density + .5f);
    }
    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("connection", MODE_PRIVATE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setOnApplyWindowInsetsListener((v, i) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bar =
                    i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(bar.left, bar.top, bar.right, bar.bottom);
            } else {
                v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            }
            return i;
        });
        setContentView(root);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        server = prefs.getString("server", "");
        if (!handleLink(getIntent()))
            showConnect(null);
        android.net.ConnectivityManager cm =
            (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        networkCallback = new android.net.ConnectivityManager.NetworkCallback() {
            @Override
            public void onLinkPropertiesChanged(android.net.Network n, android.net.LinkProperties lp) {
                String key = n.toString() + lp.getLinkAddresses().toString();
                runOnUiThread(() -> {
                    if (wifiFingerprint.isEmpty()) {
                        wifiFingerprint = key;
                        return;
                    }
                    if (!key.equals(wifiFingerprint)) {
                        wifiFingerprint = key;
                        showConnect("Wi-Fi 已切换，正在重新查找电脑…");
                    }
                });
            }
        };
        cm.registerNetworkCallback(new android.net.NetworkRequest.Builder()
                                       .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
                                       .build(),
            networkCallback);
    }
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLink(intent);
    }
    private boolean handleLink(Intent intent) {
        if (!Intent.ACTION_VIEW.equals(intent.getAction()))
            return false;
        Uri uri = intent.getData();
        if (uri == null || !uri.isHierarchical() || !"wifishare".equals(uri.getScheme())
            || !"connect".equals(uri.getHost()))
            return false;
        String target = Discovery.normalize(uri.getQueryParameter("server"));
        if (target == null)
            return false;
        if (!onConnectScreen && web != null && target.equals(server))
            return true;
        showConnect("核对电脑地址后，输入密码并连接。免密网络可直接点连接。");
        enterAddress(target);
        return true;
    }
    private void enterAddress(String target) {
        manualMode = true;
        if (discovery != null)
            discovery.stop();
        selected = null;
        addressField.setVisibility(View.VISIBLE);
        addressField.setText(target);
        addressField.selectAll();
        connectButton.setEnabled(true);
        connectButton.setAlpha(1f);
        computerName.setText("电脑地址");
        if (target.isEmpty())
            addressField.requestFocus();
        else
            passwordField.requestFocus();
    }
    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        return v;
    }
    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(14));
        return d;
    }
    private void showConnect(String error) {
        cancelDownload();
        reconnectHandler.removeCallbacksAndMessages(null);
        if (discovery != null)
            discovery.stop();
        final int generation = ++connectionGeneration;
        connecting = false;
        selected = null;
        manualMode = false;
        onConnectScreen = true;
        root.removeAllViews();
        if (web != null) {
            web.stopLoading();
            web.removeJavascriptInterface("WiFiNative");
            web.destroy();
            web = null;
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(26), dp(42), dp(26), dp(24));
        scroll.addView(box);
        root.addView(scroll);
        TextView title = label("轻递", 26, Color.rgb(29, 29, 31));
        android.graphics.drawable.Drawable logo = getDrawable(R.drawable.ic_launcher);
        logo.setBounds(0, 0, dp(40), dp(40));
        title.setCompoundDrawables(logo, null, null, null);
        title.setCompoundDrawablePadding(dp(12));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setTypeface(null, Typeface.BOLD);
        box.addView(title);
        TextView sub = label("在电脑上打开轻递，点「连接手机」确认 Wi-Fi。", 14, Color.GRAY);
        sub.setPadding(0, dp(12), 0, dp(30));
        box.addView(sub);
        computerName = label("正在查找电脑…", 18, Color.rgb(29, 29, 31));
        computerName.setPadding(dp(18), dp(20), dp(18), dp(20));
        computerName.setBackground(rounded(Color.WHITE));
        box.addView(computerName, new LinearLayout.LayoutParams(-1, -2));
        TextView passwordLabel = label("连接密码", 13, Color.GRAY);
        passwordLabel.setPadding(0, dp(24), 0, 0);
        box.addView(passwordLabel);
        LinearLayout.LayoutParams field = new LinearLayout.LayoutParams(-1, dp(54));
        field.setMargins(0, dp(8), 0, dp(22));
        passwordField = new EditText(this);
        passwordField.setSingleLine();
        passwordField.setTextSize(18);
        passwordField.setInputType(
            android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordField.setHint("输入连接密码，免密可留空");
        passwordField.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        passwordField.setBackground(rounded(Color.WHITE));
        passwordField.setPadding(dp(14), dp(10), dp(14), dp(10));
        box.addView(passwordField, new LinearLayout.LayoutParams(field));
        connectButton = new Button(this);
        connectButton.setText("连接");
        connectButton.setTextColor(Color.WHITE);
        connectButton.setTextSize(16);
        connectButton.setAllCaps(false);
        connectButton.setBackground(rounded(blue));
        connectButton.setEnabled(false);
        connectButton.setAlpha(.5f);
        box.addView(connectButton, new LinearLayout.LayoutParams(-1, dp(54)));
        connectionInfo = label(error == null ? "配对一次，下次自动连接。" : error, 13, Color.GRAY);
        connectionInfo.setPadding(0, dp(18), 0, 0);
        box.addView(connectionInfo);
        LinearLayout options = new LinearLayout(this);
        options.setPadding(0, dp(14), 0, 0);
        Button retry = new Button(this);
        retry.setText("重新查找");
        retry.setTextColor(blue);
        retry.setBackgroundColor(Color.TRANSPARENT);
        retry.setOnClickListener(v -> showConnect(null));
        options.addView(retry);
        Button manual = new Button(this);
        manual.setText("手动填写地址");
        manual.setTextColor(blue);
        manual.setBackgroundColor(Color.TRANSPARENT);
        options.addView(manual);
        box.addView(options);
        addressField = new EditText(this);
        addressField.setSingleLine();
        addressField.setTextSize(16);
        addressField.setInputType(
            android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        addressField.setText(server);
        addressField.setSelectAllOnFocus(true);
        addressField.setHint("例如 192.168.1.8:3923");
        addressField.setBackground(rounded(Color.WHITE));
        addressField.setPadding(dp(14), dp(10), dp(14), dp(10));
        addressField.setVisibility(View.GONE);
        box.addView(addressField, box.indexOfChild(computerName) + 1, new LinearLayout.LayoutParams(field));
        manual.setOnClickListener(v -> {
            if (connecting)
                return;
            enterAddress(server);
            addressField.requestFocus();
            connectionInfo.setText("输入电脑上显示的地址。默认端口可省略。");
        });
        passwordField.setOnEditorActionListener((v, action, event) -> {
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE && connectButton.isEnabled()) {
                connectButton.performClick();
                return true;
            }
            return false;
        });
        connectButton.setOnClickListener(v -> {
            String target =
                selected == null ? Discovery.normalize(addressField.getText().toString()) : selected.url;
            if (target == null) {
                connectionInfo.setText("请输入电脑端显示的局域网地址。");
                return;
            }
            connectTo(target, passwordField.getText().toString(), generation, false);
        });
        findComputer(generation);
    }
    private void findComputer(int generation) {
        if (discovery != null)
            discovery.stop();
        discovery = new Discovery(this, prefs.getString("deviceId", ""), new Discovery.Callback() {
            public void found(Discovery.Device d) {
                if (generation != connectionGeneration || isFinishing() || manualMode)
                    return;
                selected = d;
                computerName.setText(d.name);
                connectButton.setEnabled(true);
                connectButton.setAlpha(1f);
                String saved = d.id.equals(prefs.getString("deviceId", "")) ? PairingStore.read(prefs) : "";
                if (!d.passwordRequired || !saved.isEmpty()) {
                    connectionInfo.setText("已找到电脑，正在连接…");
                    connectTo(d.url, saved, generation, true);
                } else {
                    connectionInfo.setText("已找到电脑，输入连接密码即可。");
                    passwordField.requestFocus();
                }
            }
            public void failed(String message) {
                if (generation != connectionGeneration || manualMode)
                    return;
                computerName.setText("暂未找到电脑");
                connectionInfo.setText(message);
                reconnectHandler.postDelayed(() -> {
                    if (generation == connectionGeneration && onConnectScreen && !manualMode
                        && !isFinishing())
                        findComputer(generation);
                }, 5000);
            }
        });
        discovery.start(server);
    }
    static class LoginRejected extends java.io.IOException {}
    private void connectTo(String target, String password, int generation, boolean automatic) {
        if (connecting)
            return;
        if (Discovery.normalize(target) == null) {
            connectionInfo.setText("请填写电脑显示的局域网地址。");
            return;
        }
        connecting = true;
        connectButton.setEnabled(false);
        connectButton.setText("连接中…");
        final String pairedId = prefs.getString("deviceId", "");
        new Thread(() -> {
            try {
                Discovery.Device device = Discovery.probe(this, target);
                if (generation != connectionGeneration)
                    return;
                if (automatic && device.passwordRequired && !device.id.equals(pairedId))
                    throw new java.io.IOException("Device changed");
                if (device.passwordRequired) {
                    if (password.isEmpty())
                        throw new LoginRejected();
                    login(target, password);
                } else {
                    CookieManager.getInstance().setCookie(target, "cppws=; Max-Age=0; Path=/");
                }
                if (generation != connectionGeneration)
                    return;
                // Keep the remembered secret tied to exactly one paired computer.
                if (!device.id.equals(pairedId) || !device.passwordRequired)
                    prefs.edit().remove("credential").remove("iv").commit();
                if (device.passwordRequired) {
                    try {
                        PairingStore.save(prefs, password);
                    } catch (Exception failed) {
                        prefs.edit().remove("credential").remove("iv").commit();
                    }
                }
                runOnUiThread(() -> {
                    if (generation != connectionGeneration || isFinishing())
                        return;
                    server = target;
                    prefs.edit().putString("server", server).putString("deviceId", device.id).apply();
                    connecting = false;
                    showWeb();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (generation != connectionGeneration)
                        return;
                    connecting = false;
                    connectButton.setEnabled(true);
                    connectButton.setAlpha(1f);
                    connectButton.setText("连接");
                    if (e instanceof LoginRejected) {
                        connectionInfo.setText(password.isEmpty()
                                ? "这台电脑需要密码，请在电脑的「连接手机」中查看。"
                                : "密码未通过验证，请输入电脑上当前显示的密码。");
                        passwordField.requestFocus();
                    } else if (Discovery.wifi(this) == null)
                        connectionInfo.setText("手机没有连上 Wi-Fi。");
                    else
                        connectionInfo.setText("无法访问这台电脑。请确认电脑显示「共享已开启」，并检查地址和 "
                                               + "Wi-Fi 是否允许设备互访。");
                });
            }
        }, "pair-computer").start();
    }
    private void login(String target, String pw) throws Exception {
        String boundary = "WiFiShare" + System.nanoTime();
        String body = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"act\"\r\n\r\nlogin\r\n--"
            + boundary + "\r\nContent-Disposition: form-data; name=\"uname\"\r\n\r\nphone\r\n--" + boundary
            + "\r\nContent-Disposition: form-data; name=\"cppwd\"\r\n\r\n" + pw + "\r\n--" + boundary
            + "--\r\n";
        HttpURLConnection c = Discovery.connection(this, target + "/");
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        byte[] data = body.getBytes("UTF-8");
        c.setFixedLengthStreamingMode(data.length);
        try (java.io.OutputStream out = c.getOutputStream()) {
            out.write(data);
        }
        c.getResponseCode();
        List<String> newCookies = new ArrayList<>();
        StringBuilder cookieHeader = new StringBuilder();
        for (Map.Entry<String, List<String>> e : c.getHeaderFields().entrySet())
            if ("Set-Cookie".equalsIgnoreCase(e.getKey()))
                for (String cookie : e.getValue()) {
                    newCookies.add(cookie);
                    cookieHeader.append(cookie.split(";", 2)[0]).append("; ");
                }
        c.disconnect();
        if (newCookies.isEmpty())
            throw new LoginRejected();
        HttpURLConnection check = Discovery.connection(this, target + "/?ls");
        check.setConnectTimeout(8000);
        check.setReadTimeout(12000);
        check.setRequestProperty("Cookie", cookieHeader.toString());
        try {
            if (check.getResponseCode() != 200)
                throw new LoginRejected();
            java.io.ByteArrayOutputStream result = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = check.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    result.write(buffer, 0, n);
                    if (result.size() > 8000000)
                        throw new Exception("listing too large");
                }
            }
            if (!"phone".equals(new JSONObject(result.toString("UTF-8")).optString("acct")))
                throw new LoginRejected();
        } finally {
            check.disconnect();
        }
        for (String cookie : newCookies) CookieManager.getInstance().setCookie(target, cookie);
        CookieManager.getInstance().flush();
    }
    private boolean trusted(String url) {
        try {
            URI a = new URI(server), b = new URI(url);
            return a.getScheme().equals(b.getScheme()) && a.getHost().equals(b.getHost())
                && a.getPort() == b.getPort();
        } catch (Exception e) {
            return false;
        }
    }
    private void showWeb() {
        if (discovery != null)
            discovery.stop();
        ++connectionGeneration;
        onConnectScreen = false;
        root.removeAllViews();
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(18), 0, dp(12), 0);
        TextView settings = label("连接设置", 12, Color.GRAY);
        settings.setPadding(dp(12), dp(10), dp(12), dp(10));
        settings.setOnClickListener(v
            -> new AlertDialog.Builder(this)
                .setTitle("连接电脑")
                .setMessage(server)
                .setPositiveButton("更换电脑",
                    (d, w) -> {
                        prefs.edit().clear().apply();
                        server = "";
                        showConnect(null);
                    })
                .setNegativeButton("取消", null)
                .show());
        toolbar.addView(settings);
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(38)));
        createDownloadPanel();
        web = new WebView(this);
        web.setBackgroundColor(bg);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void connectionSettings() {
                runOnUiThread(() -> {
                    if (web != null && trusted(web.getUrl()))
                        settings.performClick();
                });
            }
            @JavascriptInterface
            public void saveFile(String url) {
                runOnUiThread(()->{
                    if(web!=null && trusted(web.getUrl()) && "/_ui/index.html".equals(Uri.parse(web.getUrl()).getPath()))
                        download(url);
                });
            }
            @JavascriptInterface
            public void paste() {
                runOnUiThread(() -> {
                    if (web == null || !trusted(web.getUrl()))
                        return;
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    String text = "";
                    if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0)
                        text = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this).toString();
                    web.evaluateJavascript("window.nativePaste(" + JSONObject.quote(text) + ")", null);
                });
            }
            @JavascriptInterface
            public void copy(String text) {
                runOnUiThread(() -> {
                    if (web == null || !trusted(web.getUrl()))
                        return;
                    ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                        .setPrimaryClip(ClipData.newPlainText("共享文本", text));
                    web.evaluateJavascript("window.nativeCopied()", null);
                });
            }
        }, "WiFiNative");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (trusted(url) && request.getUrl().getPath().equals("/_ui/index.html"))
                    return false;
                if (trusted(url) && "dl".equals(request.getUrl().getQuery())) {
                    download(url);
                    return true;
                }
                return true;
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                if (web == v && trusted(url) && Uri.parse(url).getPath().equals("/_ui/index.html"))
                    v.evaluateJavascript(bridge() +
                        "!!document.getElementById('mobileSettings')", ready -> {
                            if (web == v)
                                toolbar.setVisibility("true".equals(ready) ? View.GONE : View.VISIBLE);
                        });
            }
            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame() && v == web)
                    showConnect("电脑暂时无法连接，请确认共享服务已开启。");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams p) {
                if (fileCallback != null)
                    fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(intent, 100);
                } catch (ActivityNotFoundException e) {
                    fileCallback.onReceiveValue(null);
                    fileCallback = null;
                }
                return true;
            }
        });
        web.setDownloadListener((url, ua, cd, mime, len) -> download(url));
        web.loadUrl(server + "/_ui/index.html");
    }
    private String bridge() {
        return "if(!window.wifiSaveInstalled){window.wifiSaveInstalled=true;"
               + "document.addEventListener('click',function(e){const a=e.target.closest('a.download');"
               + "if(!a||a.origin!==location.origin||a.search!=='?dl')return;"
               + "e.preventDefault();e.stopImmediatePropagation();WiFiNative.saveFile(a.href);},true);}"
               + "window.nativePaste=function(text){const "
               + "el=document.getElementById('draft');if(!text){toast('剪贴板中没有文字');return;}el."
               + "setRangeText(text,el.selectionStart,el.selectionEnd,'end');el.focus();el.dispatchEvent(new "
               + "Event('input'));};window.nativeCopied=function(){toast('已复制');};document.getElementById("
               + "'pasteButton').onclick=function(){WiFiNative.paste();};document.getElementById('copyButton'"
               + ").onclick=function(){WiFiNative.copy(document.getElementById('receivedText').value);};";
    }
    private void createDownloadPanel(){
        downloadPanel=new LinearLayout(this);
        downloadPanel.setOrientation(LinearLayout.VERTICAL);
        downloadPanel.setBackground(rounded(Color.WHITE));
        downloadPanel.setPadding(dp(16),dp(6),dp(10),dp(14));
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        downloadName=label("",14,Color.rgb(29,29,31));
        downloadName.setSingleLine(true);
        downloadName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        row.addView(downloadName,new LinearLayout.LayoutParams(0,-2,1));
        downloadAction=label("取消",14,blue);
        downloadClose=label("×",22,Color.GRAY);
        downloadClose.setContentDescription("关闭下载提示");
        for(TextView action:new TextView[]{downloadAction,downloadClose}){
            action.setGravity(Gravity.CENTER);
            action.setMinWidth(dp(44));
            action.setMinHeight(dp(44));
            row.addView(action);
        }
        downloadPanel.addView(row);
        downloadProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(blue));
        downloadProgress.setMax(1000);
        downloadProgress.setContentDescription("下载进度");
        downloadPanel.addView(downloadProgress,new LinearLayout.LayoutParams(-1,dp(10)));
        downloadStatus=label("",12,Color.rgb(92,92,102));
        downloadStatus.setTag("download-status");
        downloadStatus.setPadding(0,dp(5),0,0);
        downloadStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        downloadPanel.addView(downloadStatus);
        downloadPanel.setVisibility(View.GONE);
        downloadClose.setOnClickListener(v->downloadPanel.setVisibility(View.GONE));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(dp(20),dp(3),dp(20),0);
        root.addView(downloadPanel,lp);
    }
    private void cancelDownload(){
        if(downloadJob!=null)downloadJob.cancel();
        downloadJob=null;
        transferActive(false);
    }
    private void transferActive(boolean active) {
        if (downloadPanel != null) downloadPanel.setKeepScreenOn(active);
        if (web != null) web.evaluateJavascript("window.qingDropDownloading=" + active, null);
    }
    // Use the same units as the shared file list in ui/app.js.
    private String formatBytes(long amount) {
        if (amount < 1024) return amount + " B";
        if (amount < 1048576) return Math.round(amount / 1024.0) + " KB";
        if (amount < 1073741824) return String.format(Locale.ROOT, "%.1f MB", amount / 1048576.0);
        return String.format(Locale.ROOT, "%.1f GB", amount / 1073741824.0);
    }
    private void download(String url){
        if(web==null||!trusted(url))return;
        Uri target=Uri.parse(url);
        String name=target.getLastPathSegment();
        if(!"dl".equals(target.getEncodedQuery())||target.getUserInfo()!=null||target.getFragment()!=null
            ||name==null||name.isEmpty()||name.equals(".")||name.equals("..")||name.contains("/")
            ||name.contains("\\")||target.getPath().startsWith("/_ui/")||target.getPath().startsWith("/_text/")){
            Toast.makeText(this,"下载地址无效，请刷新文件列表",Toast.LENGTH_SHORT).show();
            return;
        }
        if(downloadJob!=null){
            Toast.makeText(this,"请等待当前下载完成，或先点取消",Toast.LENGTH_SHORT).show();return;
        }
        final int generation=connectionGeneration;
        transferActive(true);
        downloadPanel.setVisibility(View.VISIBLE);
        downloadName.setText(name);
        downloadStatus.setText("正在连接电脑…");
        downloadProgress.setIndeterminate(true);
        downloadProgress.setVisibility(View.VISIBLE);
        downloadClose.setVisibility(View.GONE);
        downloadAction.setEnabled(true);
        downloadAction.setText("取消");
        downloadAction.setOnClickListener(v->{
            if(downloadJob==null)return;
            downloadAction.setEnabled(false);downloadStatus.setText("正在取消…");
            downloadJob.cancel();
        });
        downloadJob=new PhoneDownload(this,url,name,CookieManager.getInstance().getCookie(url),
            new PhoneDownload.Listener(){
                public void progress(long done,long total,long speed,int retry){
                    if(generation!=connectionGeneration||downloadJob==null||!downloadAction.isEnabled())return;
                    downloadProgress.setIndeterminate(total<=0);
                    String suffix = retry > 0 ? "  ·  正在重连 " + retry + "/5"
                        : speed > 0 ? "  ·  " + formatBytes(speed) + "/s" : "";
                    if(total>0){
                        int value=(int)Math.min(999,done*1000.0/total);
                        downloadProgress.setProgress(value);
                        downloadStatus.setText((value/10)+"%  ·  "+formatBytes(done)+" / "+formatBytes(total)+suffix);
                    }else downloadStatus.setText("已下载 "+formatBytes(done)+suffix);
                }
                public void complete(Uri uri,String actual,String mime,long bytes){
                    if(generation!=connectionGeneration)return;
                    downloadJob=null;
                    transferActive(false);
                    downloadProgress.setIndeterminate(false);
                    downloadProgress.setProgress(1000);
                    downloadName.setText(actual);
                    downloadStatus.setText("100%  ·  "+formatBytes(bytes)+"  ·  已保存到 下载/QingDrop");
                    downloadAction.setEnabled(true);
                    downloadAction.setText("打开");
                    downloadClose.setVisibility(View.VISIBLE);
                    downloadAction.setOnClickListener(v->{
                        try{
                            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                        }catch(RuntimeException e){
                            Toast.makeText(MainActivity.this,"可在文件管理的 下载/QingDrop 中查看",Toast.LENGTH_LONG).show();
                        }
                    });
                }
                public void failed(String message,boolean cancelled){
                    if(generation!=connectionGeneration)return;
                    downloadJob=null;
                    transferActive(false);
                    downloadProgress.setVisibility(View.GONE);
                    downloadStatus.setText(cancelled?"已取消下载":"下载失败 · "+message);
                    downloadAction.setEnabled(true);
                    downloadAction.setText(cancelled?"重新下载":"重试");
                    downloadAction.setOnClickListener(v->download(url));
                    downloadClose.setVisibility(View.VISIBLE);
                }
            });
        new Thread(downloadJob,"wifi-share-download").start();
    }
    @Override
    protected void onActivityResult(int r, int c, Intent data) {
        super.onActivityResult(r, c, data);
        if (r == 100 && fileCallback != null) {
            Uri[] uris = null;
            if (c == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    uris = new Uri[n];
                    for (int i = 0; i < n; i++) uris[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null)
                    uris = new Uri[] {data.getData()};
            }
            fileCallback.onReceiveValue(uris);
            fileCallback = null;
        }
    }
    @Override
    public void onBackPressed() {
        if (onConnectScreen)
            super.onBackPressed();
        else
            new AlertDialog.Builder(this)
                .setMessage(downloadJob==null?"退出 轻递？":"退出将取消当前下载，确定退出？")
                .setPositiveButton("退出", (d, w) -> finish())
                .setNegativeButton("取消", null)
                .show();
    }
    @Override
    protected void onDestroy() {
        cancelDownload();
        ++connectionGeneration;
        ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).bindProcessToNetwork(null);
        reconnectHandler.removeCallbacksAndMessages(null);
        if (discovery != null)
            discovery.stop();
        if (networkCallback != null)
            try {
                ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE))
                    .unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
        if (fileCallback != null)
            fileCallback.onReceiveValue(null);
        if (web != null) {
            web.removeJavascriptInterface("WiFiNative");
            web.destroy();
        }
        super.onDestroy();
    }
}
