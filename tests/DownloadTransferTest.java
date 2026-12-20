import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import local.wifishare.app.DownloadTransfer;

/** Loopback-only tests. Use short responses to model an interrupted Wi-Fi download. */
public class DownloadTransferTest {
    static final byte[] file = new byte[1188686];
    static final String modified = "Sun, 20 Dec 2026 04:19:44 GMT";
    static final int cut = 37001;
    static final AtomicInteger requests = new AtomicInteger();
    static final List<Integer> offsets = new CopyOnWriteArrayList<>();
    static final AtomicBoolean sessionOK = new AtomicBoolean(true);
    static volatile String scenario;
    static URL url;

    static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    static void serve(com.sun.net.httpserver.HttpExchange e) throws IOException {
        String mode = scenario;
        int index = requests.incrementAndGet();
        String range = e.getRequestHeaders().getFirst("Range");
        try {
            if ("auth".equals(mode)) { e.sendResponseHeaders(403, -1); return; }
            if ("busy".equals(mode) && index == 1) { e.sendResponseHeaders(503, -1); return; }
            int start = 0, end = file.length - 1;
            if (range != null) {
                String[] parts = range.substring(6).split("-");
                start = Integer.parseInt(parts[0]);
                end = Integer.parseInt(parts[1]);
                offsets.add(start);
                if (!modified.equals(e.getRequestHeaders().getFirst("If-Range"))) sessionOK.set(false);
            }
            if (!"session=test".equals(e.getRequestHeaders().getFirst("Cookie"))) sessionOK.set(false);
            boolean changed = range != null && "changed".equals(mode);
            e.getResponseHeaders().add("Last-Modified", changed ? "Mon, 21 Dec 2026 04:19:44 GMT" : modified);
            e.getResponseHeaders().add("Accept-Ranges", "bytes");
            if (range != null) {
                int claimed = "wrong-range".equals(mode) ? start + 1 : start;
                e.getResponseHeaders().add("Content-Range", "bytes " + claimed + "-" + end + "/" + file.length);
            }
            int length = end - start + 1;
            if ("empty".equals(mode)) {
                e.getResponseHeaders().set("Content-Length", "0");
                e.sendResponseHeaders(200, -1);
                return;
            }
            e.sendResponseHeaders(range == null || "ignored".equals(mode) ? 200 : 206, length);
            if ("slow".equals(mode) && index == 1) {
                e.getResponseBody().write(file, 0, cut);
                e.getResponseBody().flush();
                try { Thread.sleep(2300); } catch (InterruptedException ignored) { }
                e.getResponseBody().write(file, cut, length - cut);
                return;
            }
            boolean drop = Arrays.asList("resume", "changed", "wrong-range", "ignored", "cancel").contains(mode)
                && (index == 1 || ("resume".equals(mode) && start == cut));
            e.getResponseBody().write(file, start, drop ? cut : length);
        } finally {
            e.close();
        }
    }

    static void run(String mode, boolean success) throws Exception {
        scenario = mode;
        requests.set(0);
        offsets.clear();
        sessionOK.set(true);
        Path temp = Files.createTempFile("qingdrop-", ".part");
        AtomicLong progress = new AtomicLong();
        DownloadTransfer[] task = new DownloadTransfer[1];
        task[0] = new DownloadTransfer(() -> {
            HttpURLConnection c = (HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
            c.setRequestProperty("Cookie", "session=test");
            return c;
        }, (n, total, retry) -> {
            check(n >= progress.getAndSet(n) && (total < 0 ? n == 0 : n <= total), "non-monotonic progress");
            if ("cancel".equals(mode)) task[0].cancel();
        });
        try (FileOutputStream out = new FileOutputStream(temp.toFile())) {
            try {
                long n = task[0].copy(out.getChannel());
                check(success, "accepted an unsafe response: " + mode);
                byte[] reference = "empty".equals(mode) ? new byte[0] : file;
                check(n == reference.length && progress.get() == n, "wrong size");
                check(Arrays.equals(reference, Files.readAllBytes(temp)), "data mismatch");
            } catch (IOException e) {
                if (success) throw e;
            }
            check(sessionOK.get(), "headers were lost");
            if (mode.equals("resume")) check(offsets.contains(cut) && offsets.contains(cut*2), "wrong offsets");
            if (mode.equals("slow")) check(offsets.size() == 4, "slow path did not split");
            if (mode.equals("fast") || mode.equals("auth") || mode.equals("cancel"))
                check(requests.get() == 1, "unexpected retry");
            System.out.println("PASS " + mode + " (" + requests.get() + " requests)");
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static void main(String[] args) throws Exception {
        new Random(17).nextBytes(file);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService pool = Executors.newCachedThreadPool();
        server.setExecutor(pool);
        server.createContext("/", DownloadTransferTest::serve);
        server.start();
        try {
            url = new URL("http://127.0.0.1:" + server.getAddress().getPort() + "/sample.zip?dl");
            for (String name : new String[]{"fast", "empty", "busy", "resume", "slow"}) run(name, true);
            for (String name : new String[]{"wrong-range", "ignored", "changed", "auth", "cancel"}) run(name, false);
        } finally {
            server.stop(0);
            pool.shutdownNow();
        }
    }
}
