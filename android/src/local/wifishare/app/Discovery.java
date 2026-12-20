package local.wifishare.app;

import android.content.Context;
import android.net.*;
import android.net.nsd.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

final class Discovery {
    static final class Device {
        final String url, id, name;
        final boolean passwordRequired;
        Device(String u, JSONObject j) {
            url = u;
            id = j.optString("id");
            name = j.optString("name", "电脑");
            passwordRequired = j.optBoolean("passwordRequired", true);
        }
    }
    interface Callback {
        void found(Device device);
        void failed(String message);
    }
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final AtomicBoolean stopped = new AtomicBoolean();
    private NsdManager nsd;
    private NsdManager.DiscoveryListener listener;
    private final String expected;
    private final Callback callback;
    private Network network;
    Discovery(Context c, String id, Callback cb) {
        context = c;
        expected = id;
        callback = cb;
    }
    static Network wifi(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            if (cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && !cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
                return n;
        }
        return null;
    }
    static HttpURLConnection connection(Context context, String url) throws IOException {
        Network n = wifi(context);
        if (n == null)
            throw new IOException("Wi-Fi unavailable");
        HttpURLConnection c = (HttpURLConnection) n.openConnection(new URL(url), java.net.Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        return c;
    }
    static Device probe(Context context, String url) throws Exception {
        if (!url.equals(normalize(url)))
            throw new IOException("Invalid local address");
        HttpURLConnection c = connection(context, url + "/_ui/device.json");
        c.setConnectTimeout(4500);
        c.setReadTimeout(5000);
        try {
            if (c.getResponseCode() != 200)
                throw new IOException();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] b = new byte[1024];
                int n;
                while ((n = in.read(b)) != -1) {
                    out.write(b, 0, n);
                    if (out.size() > 4096)
                        throw new IOException();
                }
            }
            JSONObject j = new JSONObject(out.toString("UTF-8"));
            if (!"wifishare".equals(j.optString("app")) || !j.optString("id").matches("[a-f0-9]{32}"))
                throw new IOException();
            return new Device(url, j);
        } finally {
            c.disconnect();
        }
    }
    private void submit(String url) {
        if (stopped.get())
            return;
        try {
            workers.execute(() -> {
                if (stopped.get())
                    return;
                try {
                    Device d = probe(context, url);
                    if (!expected.isEmpty() && !expected.equals(d.id))
                        return;
                    if (stopped.compareAndSet(false, true)) {
                        main.post(() -> {
                            cleanup();
                            callback.found(d);
                        });
                    }
                } catch (Exception ignored) {
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }
    // A browser link may only prefill a private IPv4 address. Never accept a password in it.
    static String normalize(String input) {
        try {
            String s = input.trim();
            if (!s.contains("://"))
                s = "http://" + s;
            URI uri = new URI(s);
            String host = uri.getHost();
            if (host == null || uri.getUserInfo() != null || !"http".equals(uri.getScheme())
                || uri.getRawQuery() != null || uri.getFragment() != null)
                return null;
            if (!Arrays.asList("", "/", "/_ui/index.html").contains(uri.getRawPath()))
                return null;
            String[] parts = host.split("\\.", -1);
            if (parts.length != 4)
                return null;
            int[] ip = new int[4];
            for (int i = 0; i < 4; i++) {
                ip[i] = Integer.parseInt(parts[i]);
                if (ip[i] < 0 || ip[i] > 255 || !parts[i].equals(Integer.toString(ip[i])))
                    return null;
            }
            boolean lan =
                ip[0] == 10 || (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31) || (ip[0] == 192 && ip[1] == 168);
            int port = uri.getPort() < 0 ? 3923 : uri.getPort();
            if (!lan || port < 1 || port > 65535)
                return null;
            return "http://" + host + ":" + port;
        } catch (Exception e) {
            return null;
        }
    }
    void start(String cached) {
        network = wifi(context);
        if (network == null) {
            stop();
            callback.failed("请先让手机和电脑连接同一个 Wi-Fi。");
            return;
        }
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        LinkProperties lp = cm.getLinkProperties(network);
        if (lp == null) {
            stop();
            callback.failed("Wi-Fi 正在连接，请稍后重试。");
            return;
        }
        cm.bindProcessToNetwork(network);
        // Only try the last paired address on this subnet, plus advertised WiFiShare services.
        if (normalize(cached) != null)
            try {
                InetAddress previous = InetAddress.getByName(URI.create(cached).getHost());
                for (LinkAddress link : lp.getLinkAddresses())
                    if (link.getAddress() instanceof Inet4Address
                        && new IpPrefix(link.getAddress(), link.getPrefixLength()).contains(previous)) {
                        submit(cached);
                        break;
                    }
            } catch (Exception ignored) {
            }
        nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        listener = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String t) {}
            public void onDiscoveryStopped(String t) {}
            public void onStartDiscoveryFailed(String t, int e) {}
            public void onStopDiscoveryFailed(String t, int e) {}
            public void onServiceLost(NsdServiceInfo s) {}
            public void onServiceFound(NsdServiceInfo s) {
                if (stopped.get() || !s.getServiceName().startsWith("WiFiShare-"))
                    return;
                try {
                    nsd.resolveService(s, new NsdManager.ResolveListener() {
                        public void onResolveFailed(NsdServiceInfo s, int e) {}
                        public void onServiceResolved(NsdServiceInfo s) {
                            if (s.getHost() instanceof Inet4Address)
                                submit("http://" + s.getHost().getHostAddress() + ":" + s.getPort());
                        }
                    });
                } catch (Exception ignored) {
                }
            }
        };
        try {
            nsd.discoverServices("_http._tcp.", NsdManager.PROTOCOL_DNS_SD, listener);
        } catch (Exception ignored) {
        }
        main.postDelayed(() -> {
            if (stopped.compareAndSet(false, true)) {
                cleanup();
                callback.failed(
                    "电脑上点「连接手机」，确认当前 Wi-Fi。若已开启，可用手机相机扫码，或手动填写地址。");
            }
        }, 10500);
    }
    private void cleanup() {
        workers.shutdownNow();
        if (nsd != null && listener != null) {
            try {
                nsd.stopServiceDiscovery(listener);
            } catch (Exception ignored) {
            }
            listener = null;
        }
    }
    void stop() {
        stopped.set(true);
        cleanup();
        main.removeCallbacksAndMessages(null);
    }
}
