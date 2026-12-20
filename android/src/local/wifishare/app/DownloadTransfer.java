package local.wifishare.app;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.*;
import java.util.concurrent.*;

/** One normal GET on a healthy LAN. Only split verified, slow or interrupted transfers. */
public final class DownloadTransfer {
    public interface Source {
        HttpURLConnection open() throws IOException;
    }
    public interface Observer {
        void progress(long received, long total, int retry);
    }
    public static final class Failure extends IOException {
        Failure(String message) { super(message); }
    }

    private static final int STREAMS = 4;
    private static final int MIN_SPLIT_BYTES = 384 * 1024;
    private static final int MAX_STALLS = 5;
    private final Source source;
    private final Observer observer;
    private final Set<HttpURLConnection> active = Collections.newSetFromMap(
        new ConcurrentHashMap<HttpURLConnection, Boolean>());
    private volatile boolean stopped;
    private long total = -1, received;
    private String validator, header;

    public DownloadTransfer(Source source, Observer observer) {
        this.source = source;
        this.observer = observer;
    }

    public void cancel() {
        stopped = true;
        // disconnect() can block in the socket layer. Never run it on the Android UI thread.
        new Thread(() -> {
            for (HttpURLConnection c : active) c.disconnect();
        }, "qingdrop-stop").start();
    }

    private void check() throws InterruptedIOException {
        if (stopped || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private synchronized void update(int bytes, int retry) throws IOException {
        check();
        received += bytes;
        observer.progress(received, total, retry);
    }

    private void headers(HttpURLConnection c, long offset, long end) throws IOException {
        int code = c.getResponseCode();
        if (code == 401 || code == 403) throw new Failure("登录已失效，请重新连接电脑");
        if (code == 404) throw new Failure("电脑上的文件已移动或删除");
        if (code == 408 || code == 502 || code == 503 || code == 504)
            throw new IOException("temporary HTTP " + code);
        if (code != 200 && code != 206 && code != 416)
            throw new Failure("电脑无法发送文件（HTTP " + code + "）");
        String encoding = c.getContentEncoding();
        if (encoding != null && !encoding.equalsIgnoreCase("identity"))
            throw new Failure("请刷新文件列表后重新下载");
        if (end < 0) {
            if (code != 200 || c.getContentLengthLong() < 0)
                throw new Failure("无法确认文件大小，请刷新后再试");
            total = c.getContentLengthLong();
            String tag = c.getHeaderField("ETag");
            header = tag != null && tag.startsWith("\"") ? "ETag" : "Last-Modified";
            String value = c.getHeaderField(header);
            if ("bytes".equalsIgnoreCase(c.getHeaderField("Accept-Ranges"))
                    && value != null && !value.trim().isEmpty()) validator = value;
            return;
        }
        String expected = "bytes " + offset + "-" + (end - 1) + "/" + total;
        if (code != 206 || !expected.equals(c.getHeaderField("Content-Range"))
                || c.getContentLengthLong() != end - offset || !validator.equals(c.getHeaderField(header)))
            throw new Failure("文件已变化或无法续传，请刷新后重新下载");
    }

    private static void store(FileChannel file, byte[] block, int length, long offset) throws Failure {
        try {
            ByteBuffer buffer = ByteBuffer.wrap(block, 0, length);
            while (buffer.hasRemaining()) {
                int n = file.write(buffer, offset);
                if (n <= 0) throw new IOException();
                offset += n;
            }
        } catch (IOException error) {
            throw new Failure("手机写入失败，请检查剩余空间");
        }
    }

    /** A negative end indicates the initial full GET. Positive ends are exclusive. */
    private long part(FileChannel file, long start, long end) throws IOException {
        int stalls = 0;
        long offset = start;
        final boolean first = end < 0;
        for (;;) {
            check();
            long before = offset;
            HttpURLConnection c = null;
            try {
                c = source.open();
                active.add(c);
                check();
                c.setConnectTimeout(9000);
                c.setReadTimeout(14000);
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("Accept-Encoding", "identity");
                if (end >= 0) {
                    c.setRequestProperty("Range", "bytes=" + offset + "-" + (end - 1));
                    c.setRequestProperty("If-Range", validator);
                }
                headers(c, offset, end);
                if (end < 0) {
                    update(0, 0);
                    end = total;
                }
                if (offset == end) return offset;
                long since = System.nanoTime();
                try (InputStream input = c.getInputStream()) {
                    byte[] block = new byte[128 * 1024];
                    while (offset < end) {
                        check();
                        int n = input.read(block, 0, (int)Math.min(block.length, end - offset));
                        if (n < 0) throw new EOFException();
                        if (n == 0) continue;
                        check();
                        store(file, block, n, offset);
                        offset += n;
                        update(n, 0);
                        long ms = (System.nanoTime() - since) / 1000000;
                        if (first && validator != null && end - offset >= MIN_SPLIT_BYTES
                                && ms >= 1800 && offset - before < 256L * ms)
                            return offset;
                    }
                }
                return offset;
            } catch (Failure permanent) {
                throw permanent;
            } catch (IOException transientError) {
                check();
                if (offset == end) return offset;
                if (end >= 0 && validator == null) {
                    if (offset != 0) throw new Failure("连接中断，电脑不支持安全续传，请重试");
                    end = -1;
                }
                if (offset > before) stalls = 0;
                if (++stalls > MAX_STALLS) throw new Failure("Wi-Fi 多次无响应，请靠近路由器后重试");
                update(0, stalls);
                if (first && end - offset >= MIN_SPLIT_BYTES && validator != null)
                    return offset;
            } finally {
                if (c != null) {
                    active.remove(c);
                    c.disconnect();
                }
            }
            for (int i = 0; i < Math.min(40, 4 << (stalls - 1)); i++) {
                check();
                try { Thread.sleep(100); }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException();
                }
            }
        }
    }

    private void ranges(FileChannel file, long offset) throws IOException {
        long remaining = total - offset;
        ExecutorService pool = Executors.newFixedThreadPool(STREAMS);
        CompletionService<Long> completions = new ExecutorCompletionService<>(pool);
        boolean ok = false;
        try {
            for (int i = 0; i < STREAMS; i++) {
                final long start = offset + remaining / STREAMS * i;
                final long end = i == STREAMS - 1 ? total : start + remaining / STREAMS;
                completions.submit(() -> part(file, start, end));
            }
            for (int i = 0; i < STREAMS; i++) completions.take().get();
            ok = true;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException)cause;
            throw new IOException(cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        } finally {
            if (!ok) cancel();
            pool.shutdownNow();
        }
    }

    public long copy(FileChannel file) throws IOException {
        long offset = part(file, 0, -1);
        if (offset < total) ranges(file, offset);
        check();
        if (received != total || file.size() != total)
            throw new Failure("文件传输不完整，请重试");
        return total;
    }
}
