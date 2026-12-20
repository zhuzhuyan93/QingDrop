package local.wifishare.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.IOException;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Stream a file over the same Wi-Fi as the login, and publish it only after the last byte. */
final class PhoneDownload implements Runnable {
    interface Listener {
        void progress(long bytes, long total, long speed, int retry);
        void complete(Uri uri, String actualName, String mime, long bytes);
        void failed(String message, boolean cancelled);
    }

    private final Context context;
    private final String url, name, cookies;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final DownloadTransfer transfer;
    private long lastUpdate, lastSample, lastBytes, bytesPerSecond;
    private boolean published;

    PhoneDownload(Context context, String url, String name, String cookies, Listener listener) {
        this.context=context.getApplicationContext();
        this.url=url;
        this.name=name;
        this.cookies=cookies;
        this.listener=listener;
        transfer = new DownloadTransfer(() -> {
            HttpURLConnection c = Discovery.connection(this.context, this.url);
            if (this.cookies != null && !this.cookies.isEmpty())
                c.setRequestProperty("Cookie", this.cookies);
            return c;
        }, this::notifyProgress);
    }

    void cancel() {
        if(!cancelled.compareAndSet(false,true))return;
        transfer.cancel();
    }

    private static class Failure extends IOException {
        Failure(String message){super(message);}
    }
    private void checkCancelled() throws IOException {
        if(cancelled.get())throw new IOException("cancelled");
    }
    private void notifyProgress(long count, long total, int retry) {
        long now = SystemClock.elapsedRealtime();
        if (lastSample == 0) lastSample = now;
        if (now - lastSample >= 900) {
            bytesPerSecond = (count - lastBytes) * 1000 / (now - lastSample);
            lastBytes = count;
            lastSample = now;
        }
        if (retry == 0 && now - lastUpdate < 220 && count != total) return;
        lastUpdate = now;
        long speed = bytesPerSecond;
        main.post(() -> listener.progress(count, total, speed, retry));
    }

    private String mimeType(){
        int dot=name.lastIndexOf('.');
        String type=dot<0?null:MimeTypeMap.getSingleton().getMimeTypeFromExtension(
            name.substring(dot+1).toLowerCase(Locale.ROOT));
        return type==null?"application/octet-stream":type;
    }

    @Override public void run(){
        ContentResolver resolver=context.getContentResolver();
        Uri pending=null;
        String error="连接中断，请检查 Wi-Fi 后重试";
        boolean writing=false;
        try {
            checkCancelled();
            String mime=mimeType();
            checkCancelled();
            ContentValues values=new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/QingDrop/");
            values.put(MediaStore.MediaColumns.IS_PENDING,1);
            writing=true;
            pending=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
            if(pending==null)throw new Failure("无法创建下载文件，请检查剩余空间");
            ParcelFileDescriptor fd = resolver.openFileDescriptor(pending, "rw");
            if (fd == null) throw new Failure("手机无法写入下载目录");
            long count;
            try (FileOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(fd)) {
                writing = false;
                count = transfer.copy(out.getChannel());
                writing = true;
                out.flush();
            }
            checkCancelled();
            String actual=name;
            try(Cursor info=resolver.query(pending,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
                if(info!=null&&info.moveToFirst())actual=info.getString(0);
            }
            checkCancelled();
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(pending,values,null,null)!=1)throw new Failure("手机未能保存完整文件");
            published=true;
            final long length=count;
            final Uri finished=pending;
            final String displayName=actual;
            main.post(()->listener.complete(finished,displayName,mime,length));
        }catch(Failure | DownloadTransfer.Failure e){
            error=e.getMessage();
        }catch(Exception e){
            if(writing||e instanceof SecurityException)error="无法写入手机，请检查下载目录和剩余空间";
        }finally{
            if(!published&&pending!=null)try{resolver.delete(pending,null,null);}catch(RuntimeException ignored){}
            if(!published){
                final String message=error;
                main.post(()->listener.failed(message,cancelled.get()));
            }
        }
    }
}
