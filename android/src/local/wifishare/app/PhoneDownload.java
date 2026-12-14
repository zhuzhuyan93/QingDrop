package local.wifishare.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Stream a file over the same Wi-Fi as the login, and publish it only after the last byte. */
final class PhoneDownload implements Runnable {
    interface Listener {
        void progress(long bytes, long total);
        void complete(Uri uri, String actualName, String mime, long bytes);
        void failed(String message, boolean cancelled);
    }

    private final Context context;
    private final String url, name, cookies;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private volatile HttpURLConnection connection;
    private boolean published;

    PhoneDownload(Context context, String url, String name, String cookies, Listener listener) {
        this.context=context.getApplicationContext();
        this.url=url;
        this.name=name;
        this.cookies=cookies;
        this.listener=listener;
    }

    void cancel() {
        if(!cancelled.compareAndSet(false,true))return;
        HttpURLConnection active=connection;
        if(active!=null)new Thread(active::disconnect,"cancel-download").start();
    }

    private static class Failure extends IOException {
        Failure(String message){super(message);}
    }
    private void checkCancelled() throws IOException {
        if(cancelled.get())throw new IOException("cancelled");
    }
    private void notifyProgress(long count,long total){
        main.post(()->listener.progress(count,total));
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
            HttpURLConnection c=Discovery.connection(context,url);
            connection=c;
            c.setConnectTimeout(6000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept-Encoding","identity");
            if(cookies!=null&&!cookies.isEmpty())c.setRequestProperty("Cookie",cookies);
            int status=c.getResponseCode();
            if(status==401||status==403)throw new Failure("登录已失效，请重新连接电脑");
            if(status==404)throw new Failure("电脑上的文件已移动或删除");
            if(status!=200)throw new Failure("电脑无法发送文件（HTTP "+status+"）");
            long total=c.getContentLengthLong();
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
            long count=0,lastUpdate=0;
            try(OutputStream out=resolver.openOutputStream(pending,"w")){
                if(out==null)throw new Failure("手机无法写入下载目录");
                writing=false;
                try(InputStream in=c.getInputStream()){
                    byte[] buffer=new byte[131072];
                    int size;
                    while((size=in.read(buffer))!=-1){
                        checkCancelled();
                        writing=true;out.write(buffer,0,size);writing=false;
                        count+=size;
                        long now=SystemClock.elapsedRealtime();
                        if(now-lastUpdate>=100){
                            notifyProgress(count,total);
                            lastUpdate=now;
                        }
                    }
                }
                writing=true;
                out.flush();
            }
            checkCancelled();
            if(total>=0&&total!=count)throw new Failure("文件传输不完整，请重试");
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
        }catch(Failure e){
            error=e.getMessage();
        }catch(Exception e){
            if(writing||e instanceof SecurityException)error="无法写入手机，请检查下载目录和剩余空间";
        }finally{
            if(!published&&pending!=null)try{resolver.delete(pending,null,null);}catch(RuntimeException ignored){}
            if(connection!=null)connection.disconnect();
            connection=null;
            if(!published){
                final String message=error;
                main.post(()->listener.failed(message,cancelled.get()));
            }
        }
    }
}
