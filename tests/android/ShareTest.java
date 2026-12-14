package local.wifishare.tests;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

public class ShareTest extends Instrumentation {
    Bundle args;
    Activity activity;
    WebView web;
    StringBuilder report = new StringBuilder();
    public void onCreate(Bundle b) {
        args = b;
        start();
    }
    void check(boolean pass, String message) throws Exception {
        if (!pass)
            throw new Exception(message);
        report.append("PASS: " + message + "\n");
    }
    void walk(View v, List<View> all) {
        all.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), all);
        }
    }
    String js(final String script) throws Exception {
        final AtomicReference<String> answer = new AtomicReference<>();
        final CountDownLatch done = new CountDownLatch(1);
        runOnMainSync(() -> web.evaluateJavascript(script, s -> {
            answer.set(s);
            done.countDown();
        }));
        if (!done.await(5, TimeUnit.SECONDS))
            throw new Exception("JS timeout");
        return answer.get();
    }
    String value(String id) throws Exception {
        Object x =
            new JSONTokener(js("document.getElementById(" + JSONObject.quote(id)
                                + ")?document.getElementById(" + JSONObject.quote(id) + ").value:null"))
                .nextValue();
        return x == JSONObject.NULL ? null : x.toString();
    }
    void nativeDownload() throws Exception {
        String name = new JSONTokener(js("document.querySelector('a.download').download")).nextValue().toString();
        check(name.startsWith("传输 "), "Chinese filename and spaces are preserved");
        js("document.querySelector('a.download').click()");
        AtomicInteger max = new AtomicInteger(-1);
        StringBuilder message = new StringBuilder();
        for (int i = 0; i < 160; i++) {
            runOnMainSync(() -> {
                List<View> views=new ArrayList<>();
                walk(activity.findViewById(android.R.id.content),views);
                for(View v:views) {
                    if(v instanceof ProgressBar && v.isShown()) {
                        ProgressBar bar=(ProgressBar)v;
                        max.set(Math.max(max.get(),100*bar.getProgress()/bar.getMax()));
                    }
                    if(v instanceof TextView && "download-status".equals(v.getTag())){
                        message.setLength(0);message.append(((TextView)v).getText());
                    }
                }
            });
            if (max.get() == 100 || message.toString().contains("失败")) break;
            Thread.sleep(90);
        }
        check(max.get()==100,"Visible download progress reached 100% ("+message+")");
        ContentResolver resolver=activity.getContentResolver();
        android.net.Uri downloads=android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        try(android.database.Cursor c=resolver.query(downloads,new String[]{"_id","_size","is_pending","relative_path"},
                "_display_name=?",new String[]{name},null)){
            check(c!=null&&c.moveToFirst()&&c.getCount()==1,"Download button saved exactly one file");
            android.net.Uri file=ContentUris.withAppendedId(downloads,c.getLong(0));
            try{
                check(c.getInt(2)==0&&c.getString(3).equals("Download/QingDrop/"),"File is visible in Downloads");
                check(c.getLong(1)==12582912L,"File size matches the original 12 MiB");
                try(java.io.InputStream stream=resolver.openInputStream(file)){
                    byte[] b=new byte[65536];int n,total=0;
                    while((n=stream.read(b))!=-1){
                        for(int j=0;j<n;j++)if(b[j]!=(byte)(total+j))throw new Exception("File mismatch");
                        total+=n;
                    }
                    check(total==12582912,"Saved bytes match the original");
                }
            }finally{resolver.delete(file,null,null);}
        }
    }
    public void onStart() {
        Bundle result = new Bundle();
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName("local.wifishare.app", "local.wifishare.app.MainActivity"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = startActivitySync(intent);
            waitForIdleSync();
            runOnMainSync(() -> {
                List<View> views = new ArrayList<>();
                walk(activity.findViewById(android.R.id.content), views);
                for (View v : views)
                    if (v instanceof Button && ((Button) v).getText().toString().contains("手动")) {
                        v.performClick();
                        break;
                    }
                for (View v : views)
                    if (v instanceof EditText) {
                        EditText field = (EditText) v;
                        boolean url = (field.getInputType() & android.text.InputType.TYPE_MASK_VARIATION)
                            == android.text.InputType.TYPE_TEXT_VARIATION_URI;
                        field.setText(args.getString(url ? "server" : "password"));
                    }
                for (View v : views)
                    if (v instanceof Button && ((Button) v).getText().toString().equals("连接")) {
                        v.performClick();
                        break;
                    }
            });
            for (int i = 0; i < 35; i++) {
                runOnMainSync(() -> {
                    List<View> views = new ArrayList<>();
                    walk(activity.findViewById(android.R.id.content), views);
                    for (View v : views)
                        if (v instanceof WebView)
                            web = (WebView) v;
                });
                if (web != null)
                    break;
                Thread.sleep(400);
            }
            if (web == null) {
                runOnMainSync(() -> {
                    List<View> all = new ArrayList<>();
                    walk(activity.findViewById(android.R.id.content), all);
                    for (View v : all)
                        if (v instanceof TextView && !(v instanceof EditText))
                            report.append(((TextView) v).getText() + " ");
                });
            }
            check(web != null, "Android connects to desktop and creates WebView");
            boolean connected = false;
            for (int i = 0; i < 35; i++) {
                String s = js("document.getElementById('connection')?document.getElementById('connection')."
                              + "innerText:''");
                if (s.contains("已连接")) {
                    connected = true;
                    break;
                }
                Thread.sleep(400);
            }
            check(connected, "Authenticated LAN connection and file listing");
            check(js("document.querySelector('h1').textContent.trim()").contains("轻递") &&
                  js("!document.getElementById('mobileSettings').hidden").equals("true"),
                  "QingDrop header and native settings are available");
            nativeDownload();
            js("window.fileCheck='waiting';fetch('/sample.bin',{method:'PUT',body:new "
               + "Uint8Array([0,42,255])}).then(r=>{if(!r.ok)throw Error();return "
               + "fetch('/sample.bin')}).then(r=>r.arrayBuffer()).then(a=>window.fileCheck=Array.from(new "
               + "Uint8Array(a)).join(',')).catch(()=>window.fileCheck='failed');");
            for (int i = 0; i < 40 && js("window.fileCheck").contains("waiting"); i++) Thread.sleep(200);
            check(js("window.fileCheck").contains("0,42,255"), "Binary upload and download are identical");
            final String text = "APK 原生剪贴板验证 " + System.currentTimeMillis();
            final ClipboardManager clipboard =
                (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            runOnMainSync(() -> clipboard.setPrimaryClip(ClipData.newPlainText("test", text)));
            js("document.getElementById('textTab').click();document.getElementById('pasteButton').click();");
            for (int i = 0; i < 20 && !text.equals(value("draft")); i++) Thread.sleep(150);
            check(text.equals(value("draft")), "Native clipboard paste inserts exact Unicode text");
            js("document.getElementById('sendButton').click();");
            for (int i = 0; i < 30 && !text.equals(value("receivedText")); i++) Thread.sleep(200);
            check(text.equals(value("receivedText")),
                "Android sends text and receives persisted server message");
            runOnMainSync(() -> clipboard.setPrimaryClip(ClipData.newPlainText("test", "reset")));
            js("document.getElementById('copyButton').click();");
            Thread.sleep(300);
            AtomicReference<String> copied = new AtomicReference<>();
            runOnMainSync(
                () -> copied.set(clipboard.getPrimaryClip().getItemAt(0).coerceToText(activity).toString()));
            check(text.equals(copied.get()), "Native clipboard copy matches received message");
            result.putString("stream", report.toString() + "result=PASS\n");
            result.putString("result", "PASS");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable e) {
            result.putString("stream", report.toString() + "FAIL: " + e.toString());
            result.putString("result", "FAIL");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
