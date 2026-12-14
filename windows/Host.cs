using System;
using System.IO;
using System.Linq;
using System.Text;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Security.Cryptography;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Web.Script.Serialization;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

public class Settings
{
    public string Username = "phone", Password = "", SharePath = "", TextPath = "", Python = "",
                  DeviceId = "";
    public int Port = 3923;
    public bool RequirePassword = true;
    public string ApprovedNetwork = "", SessionKey = "default";
    public int SettingsVersion = 0;
}
static class Program
{
    static Mutex mutex;
    [System.Runtime.InteropServices.DllImport("user32.dll",
                                              CharSet = System.Runtime.InteropServices.CharSet.Unicode)]
    static extern uint RegisterWindowMessage(string name);
    [System.Runtime.InteropServices.DllImport("user32.dll")]
    static extern bool PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);
    public static readonly uint ShowMessage = RegisterWindowMessage("WiFiShare.Desktop.Show.v1");
    public static readonly uint StopMessage = RegisterWindowMessage("WiFiShare.Desktop.Stop.v1");
    [System.Runtime.InteropServices.DllImport("user32.dll")]
    static extern bool ShowWindow(IntPtr h, int n);
    [System.Runtime.InteropServices.DllImport("user32.dll")]
    static extern bool SetForegroundWindow(IntPtr h);
    [STAThread]
    static void Main(string[] args)
    {
        if (args.Length > 0 && args[0] == "--stop")
        {
            PostMessage(new IntPtr(0xffff), StopMessage, IntPtr.Zero, IntPtr.Zero);
            return;
        }
        bool first;
        mutex = new Mutex(true, "Local\\WiFiShareDesktopV1", out first);
        if (!first)
        {
            PostMessage(new IntPtr(0xffff), ShowMessage, IntPtr.Zero, IntPtr.Zero);
            return;
        }
        Application.EnableVisualStyles();
        Application.SetCompatibleTextRenderingDefault(false);
        try
        {
            Application.Run(new ShareForm());
        }
        catch (Exception e)
        {
            MessageBox.Show(e.Message, "轻递", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
public class ShareForm : Form
{
    readonly string app = Application.StartupPath;
    readonly string data = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "WiFiShare", "data");
    readonly JavaScriptSerializer json = new JavaScriptSerializer();
    WebView2 view;
    NotifyIcon tray;
    Process backend;
    Settings settings;
    string address = "";
    NetworkState network;
    string lastNetworkKey = "";
    bool lanActive, changingNetwork;
    DateTime retryAfter = DateTime.MinValue;
    string CodePath
    {
        get {
            return Path.Combine(data, "connect.svg");
        }
    }
    string CurrentCode()
    {
        if (!lanActive || !File.Exists(CodePath))
            return null;
        try
        {
            return Convert.ToBase64String(File.ReadAllBytes(CodePath));
        }
        catch (IOException)
        {
            return null;
        }
    }
    System.Windows.Forms.Timer networkTimer;
    class NetworkState
    {
        public string Key, Name, IP, Subnet;
    }
    [System.Runtime.InteropServices.DllImport("wlanapi.dll")]
    static extern int WlanOpenHandle(uint version, IntPtr reserved, out uint negotiated, out IntPtr handle);
    [System.Runtime.InteropServices.DllImport("wlanapi.dll")]
    static extern int WlanQueryInterface(IntPtr handle, ref Guid id, int opcode, IntPtr reserved,
                                         out uint size, out IntPtr value, out int type);
    [System.Runtime.InteropServices.DllImport("wlanapi.dll")]
    static extern void WlanFreeMemory(IntPtr value);
    [System.Runtime.InteropServices.DllImport("wlanapi.dll")]
    static extern int WlanCloseHandle(IntPtr handle, IntPtr reserved);

    bool quitting;
    Label loading;
    float dpi = 1;
    int D(int value)
    {
        return (int)Math.Round(value * dpi);
    }
    public ShareForm()
    {
        AutoScaleMode = AutoScaleMode.None;
        using (var graphics = CreateGraphics())
        {
            dpi = graphics.DpiX / 96f;
        }
        Text = "轻递";
        ClientSize = new Size(D(440), D(710));
        MinimumSize = new Size(D(370), D(620));
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Color.FromArgb(245, 245, 247);
        if (File.Exists(Path.Combine(app, "app.ico")))
            Icon = new Icon(Path.Combine(app, "app.ico"));
        Font = new Font("Microsoft YaHei UI", 9);
        view = new WebView2 { Dock = DockStyle.Fill, DefaultBackgroundColor = BackColor };
        loading =
            new Label { Dock = DockStyle.Fill, Text = "正在开启共享…",
                        TextAlign = ContentAlignment.MiddleCenter, Font = new Font(Font.FontFamily, 13) };
        Controls.Add(view);
        Controls.Add(loading);
        loading.BringToFront();
        tray = new NotifyIcon { Text = "轻递", Icon = Icon, Visible = true };
        var menu = new ContextMenuStrip();
        menu.Items.Add("打开轻递", null, (s, e) => Restore());
        menu.Items.Add("连接手机", null, (s, e) => ConnectionDialog());
        menu.Items.Add("退出并停止共享", null,
                       (s, e) =>
                       {
                           quitting = true;
                           Close();
                       });
        tray.ContextMenuStrip = menu;
        tray.DoubleClick += (s, e) => Restore();
        Shown += async (s, e) => await Initialize();
        FormClosing += (s, e) =>
        {
            if (!quitting && e.CloseReason == CloseReason.UserClosing)
            {
                e.Cancel = true;
                Hide();
                tray.ShowBalloonTip(2500, "轻递", "仍在后台共享。双击托盘图标重新打开。",
                                    ToolTipIcon.Info);
                return;
            }
            quitting = true;
            if (networkTimer != null)
                networkTimer.Stop();
            NetworkChange.NetworkAddressChanged -= NetworkChanged;
            tray.Visible = false;
            tray.Dispose();
            StopServer();
        };
    }
    void Restore()
    {
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
    }
    protected override void WndProc(ref Message m)
    {
        if (m.Msg == Program.ShowMessage)
        {
            Restore();
            if (!lanActive && network != null)
                SendConnectionState(true);
            return;
        }
        if (m.Msg == Program.StopMessage)
        {
            quitting = true;
            Close();
            return;
        }
        base.WndProc(ref m);
    }
    string Quote(string x)
    {
        return "\"" + x.Replace("\"", "") + "\"";
    }
    void LoadSettings()
    {
        Directory.CreateDirectory(data);
        string path = Path.Combine(data, "settings.json");
        settings = File.Exists(path) ? json.Deserialize<Settings>(File.ReadAllText(path)) : new Settings();
        if (string.IsNullOrEmpty(settings.Password) ||
            (settings.SettingsVersion == 0 && settings.Password.StartsWith("Wifi-")))
        {
            byte[] bytes = new byte[4];
            using (var rng = RandomNumberGenerator.Create()) rng.GetBytes(bytes);
            settings.Password = (100000 + BitConverter.ToUInt32(bytes, 0) % 900000).ToString();
        }
        if (string.IsNullOrEmpty(settings.DeviceId))
            settings.DeviceId = Guid.NewGuid().ToString("N");
        if (string.IsNullOrEmpty(settings.SharePath))
            settings.SharePath = Path.Combine(data, "共享文件");
        if (string.IsNullOrEmpty(settings.TextPath))
            settings.TextPath = Path.Combine(data, "texts");
        Directory.CreateDirectory(settings.SharePath);
        Directory.CreateDirectory(settings.TextPath);
        settings.SettingsVersion = 1;
        SaveSettings();
        string ui = Path.Combine(data, "ui");
        Directory.CreateDirectory(ui);
        foreach (string file in Directory.GetFiles(Path.Combine(app, "ui")))
            File.Copy(file, Path.Combine(ui, Path.GetFileName(file)), true);
        PublishDevice();
    }
    Tuple<string, string> FindNetwork()
    {
        var all = NetworkInterface.GetAllNetworkInterfaces()
                      .Where(n => n.OperationalStatus == OperationalStatus.Up &&
                                  n.NetworkInterfaceType != NetworkInterfaceType.Loopback &&
                                  n.GetIPProperties().GatewayAddresses.Any(
                                      g => g.Address.AddressFamily == AddressFamily.InterNetwork &&
                                           !g.Address.Equals(IPAddress.Any)))
                      .OrderBy(n => n.NetworkInterfaceType == NetworkInterfaceType.Wireless80211 ? 0 : 1);
        foreach (var nic in all)
            foreach (var item in nic.GetIPProperties().UnicastAddresses)
                if (item.Address.AddressFamily == AddressFamily.InterNetwork)
                {
                    byte[] ip = item.Address.GetAddressBytes(), mask = item.IPv4Mask.GetAddressBytes(),
                           net = new byte[4];
                    int prefix = 0;
                    for (int i = 0; i < 4; i++)
                    {
                        net[i] = (byte)(ip[i] & mask[i]);
                        for (int k = 0; k < 8; k++)
                            if ((mask[i] & (1 << k)) != 0)
                                prefix++;
                    }
                    if (ip[0] == 10 || (ip[0] == 192 && ip[1] == 168) ||
                        (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31))
                        return Tuple.Create(item.Address.ToString(), new IPAddress(net) + "/" + prefix);
                }
        throw new Exception("请先连接 Wi-Fi，再重新打开 轻递。");
    }
    // Verify the listener that the phone actually uses, not just localhost.
    bool ServerReady(string host)
    {
        try
        {
            var request = (HttpWebRequest)WebRequest.Create("http://" + host + ":" + settings.Port +
                                                            "/_ui/device.json");
            request.Proxy = null;
            request.Timeout = 1200;
            request.ReadWriteTimeout = 1200;
            request.AllowAutoRedirect = false;
            request.KeepAlive = false;
            using (var response = request.GetResponse()) using (
                var reader = new StreamReader(response.GetResponseStream()))
            {
                var body =
                    new JavaScriptSerializer().Deserialize<Dictionary<string, object>>(reader.ReadToEnd());
                return (string)body["app"] == "wifishare" && (string)body["id"] == settings.DeviceId;
            }
        }
        catch
        {
            return false;
        }
    }
    void SaveSettings()
    {
        File.WriteAllText(Path.Combine(data, "settings.json"), json.Serialize(settings),
                          new UTF8Encoding(false));
    }
    void PublishDevice()
    {
        File.WriteAllText(
            Path.Combine(data, "ui", "device.json"),
            json.Serialize(new { app = "wifishare", id = settings.DeviceId, name = Environment.MachineName,
                                 version = "1.3.0", passwordRequired = settings.RequirePassword }),
            new UTF8Encoding(false));
    }
    // Windows may withhold WLAN details when location access is unavailable.
    static string ProfileName(NetworkInterface nic)
    {
        int index = nic.GetIPProperties().GetIPv4Properties().Index;
        try
        {
            using (var search = new System.Management.ManagementObjectSearcher(
                       @"root\StandardCimv2",
                       "SELECT Name FROM MSFT_NetConnectionProfile WHERE InterfaceIndex=" +
                           index)) using (var rows = search.Get())
            {
                foreach (System.Management.ManagementObject row in rows)
                    return Convert.ToString(row["Name"]);
            }
        }
        catch (System.Management.ManagementException)
        {
        }
        return null;
    }
    NetworkState ReadNetwork()
    {
        try
        {
            var tuple = FindNetwork();
            var nic = NetworkInterface.GetAllNetworkInterfaces().First(
                n => n.GetIPProperties().UnicastAddresses.Any(u => u.Address.ToString() == tuple.Item1));
            string name = nic.Name, key = nic.Id;
            IntPtr handle = IntPtr.Zero, value = IntPtr.Zero;
            uint version, size;
            int type;
            if (nic.NetworkInterfaceType == NetworkInterfaceType.Wireless80211)
            {
                try
                {
                    if (WlanOpenHandle(2, IntPtr.Zero, out version, out handle) == 0)
                    {
                        Guid id = new Guid(nic.Id);
                        if (WlanQueryInterface(handle, ref id, 7, IntPtr.Zero, out size, out value,
                                               out type) == 0 &&
                            size >= 556)
                        {
                            name = System.Runtime.InteropServices.Marshal
                                       .PtrToStringUni(IntPtr.Add(value, 8), 256)
                                       .TrimEnd('\0');
                            int length = System.Runtime.InteropServices.Marshal.ReadInt32(value, 520);
                            if (length >= 0 && length <= 32)
                            {
                                byte[] ssid = new byte[length];
                                System.Runtime.InteropServices.Marshal.Copy(IntPtr.Add(value, 524), ssid, 0,
                                                                            length);
                                key += "|" + Convert.ToBase64String(ssid);
                            }
                        }
                        else
                            name = ProfileName(nic);
                    }
                    else
                        name = ProfileName(nic);
                }
                finally
                {
                    if (value != IntPtr.Zero)
                        WlanFreeMemory(value);
                    if (handle != IntPtr.Zero)
                        WlanCloseHandle(handle, IntPtr.Zero);
                }
            }
            if (string.IsNullOrWhiteSpace(name))
                return null;
            key +=
                "|" + name + "|" +
                string.Join(
                    ",", nic.GetIPProperties().GatewayAddresses.Select(g => g.Address.ToString()).ToArray());
            return new NetworkState { Key = key, Name = name, IP = tuple.Item1, Subnet = tuple.Item2 };
        }
        catch
        {
            return null;
        }
    }
    void StopServer()
    {
        if (backend != null)
        {
            try
            {
                if (!backend.HasExited)
                {
                    backend.Kill();
                    backend.WaitForExit(3000);
                }
            }
            catch
            {
            }
            backend.Dispose();
            backend = null;
        }
        // Only recover a service launched with this user's exact configuration.
        string pidPath = Path.Combine(data, "server.pid");
        if (File.Exists(pidPath))
        {
            try
            {
                int id = int.Parse(File.ReadAllText(pidPath));
                using (var proc = new System.Management.ManagementObject("Win32_Process.Handle='" + id + "'"))
                {
                    proc.Get();
                    string command = Convert.ToString(proc["CommandLine"]);
                    if (command.IndexOf("\"" + Path.Combine(data, "server.conf") + "\"",
                                        StringComparison.OrdinalIgnoreCase) >= 0 &&
                        command.IndexOf("copyparty", StringComparison.OrdinalIgnoreCase) >= 0)
                    {
                        using (var recovered = Process.GetProcessById(id))
                        {
                            recovered.Kill();
                            recovered.WaitForExit(3000);
                        }
                    }
                }
            }
            catch
            {
            }
            File.Delete(pidPath);
        }
    }
    void StartServer(bool allowLan)
    {
        string bind = "127.0.0.1", allowed = "127.0.0.1/32";
        if (allowLan && network != null)
        {
            bind += "," + network.IP;
            allowed += "," + network.Subnet;
        }
        string account = settings.RequirePassword ? settings.Username : "*";
        if (File.Exists(CodePath))
            File.Delete(CodePath);
        string discovery = allowLan && network != null
                               ? "  zm\n  zm4\n  zm-on: " + network.Subnet +
                                     "\n  zms: h\n  zm-lh: /_ui/index.html\n  qr\n  qri: " + network.IP +
                                     "\n  qrl: _ui/index.html\n  qr-file: connect.svg:4:4\n"
                               : "";
        string sessions = Path.Combine(data, "sessions-" + settings.SessionKey + ".db");
        string config =
            "[global]\n  i: " + bind + "\n  p: " + settings.Port + "\n  ipa: " + allowed +
            "\n  name: WiFiShare-" + settings.DeviceId.Substring(0, 6) + "\n" + discovery +
            "  ses-db: " + sessions + "\n" +
            "  ban-pw: 5,1,5\n  usernames\n  http-only\n  no-robots\n  no-dav\n  no-logues\n  xvol\n  no-dot-mv\n  no-dot-ren\n  no-thumb\n  no-mtag-ff\n  no-ansi\n  hist: " +
            Path.Combine(data, "history") + "\n  html-head: @" + Path.Combine(app, "simple-head.html") +
            "\n\n[accounts]\n  " + settings.Username + ": " + settings.Password + "\n\n[/]\n  " +
            settings.SharePath + "\n  accs:\n    rw: " + account + "\n\n[/_ui]\n  " +
            Path.Combine(data, "ui") + "\n  accs:\n    r: *\n\n[/_text]\n  " + settings.TextPath +
            "\n  accs:\n    rw: " + account + "\n";
        string configPath = Path.Combine(data, "server.conf");
        File.WriteAllText(configPath, config, new UTF8Encoding(false));
        PublishDevice();
        var start = new ProcessStartInfo { FileName = Path.Combine(app, "copyparty.exe"),
                                           Arguments = "-c " + Quote(configPath),
                                           WorkingDirectory = data,
                                           UseShellExecute = false,
                                           CreateNoWindow = true,
                                           RedirectStandardOutput = true,
                                           RedirectStandardError = true };
        if (!string.IsNullOrEmpty(settings.Python) && File.Exists(settings.Python))
        {
            start.FileName = settings.Python;
            start.Arguments = Quote(Path.Combine(app, "copyparty.pyz")) + " -c " + Quote(configPath);
        }
        start.EnvironmentVariables["PYTHONUNBUFFERED"] = "1";
        backend = new Process { StartInfo = start };
        object logLock = new object();
        DataReceivedEventHandler handler = (s, e) =>
        {
            string line = e.Data;
            if (string.IsNullOrEmpty(line))
                return;
            if (line.Contains("@phone") && line.Contains("GET  /") && !line.Contains("127.0.0.1 "))
            {
                Interlocked.Exchange(ref lastRemoteUse, DateTime.UtcNow.Ticks);
            }
            if (line.Contains("listening @") || line.Contains("failed to announce copyparty services") ||
                line.Contains("address already in use"))
                lock (logLock)
                try
                {
                    File.AppendAllText(Path.Combine(data, "server.log"), line + Environment.NewLine);
                }
                catch (IOException)
                {
                }
        };
        backend.OutputDataReceived += handler;
        backend.ErrorDataReceived += handler;
        backend.Start();
        File.WriteAllText(Path.Combine(data, "server.pid"), backend.Id.ToString());
        backend.BeginOutputReadLine();
        backend.BeginErrorReadLine();
    }
    long lastRemoteUse;
    bool remoteActive;
    async Task RestartServer(bool allowLan)
    {
        lanActive = false;
        await Task.Run(() => StopServer());
        Interlocked.Exchange(ref lastRemoteUse, 0);
        if (quitting || IsDisposed)
            return;
        StartServer(allowLan);
        for (int i = 0; i < 45; i++)
        {
            await Task.Delay(200);
            if (quitting || IsDisposed)
                return;
            if (backend == null || backend.HasExited)
                break;
            if (await Task.Run(() => ServerReady("127.0.0.1") && (!allowLan || ServerReady(network.IP))))
            {
                lanActive = allowLan;
                return;
            }
        }
        StopServer();
        throw new Exception("共享服务暂时无法启动，请检查端口 " + settings.Port + " 后重试。");
    }
    async Task ApplyNetwork(bool approved)
    {
        try
        {
            await RestartServer(approved);
            return;
        }
        catch
        {
            if (!approved)
                throw;
            settings.ApprovedNetwork = "";
            SaveSettings();
        }
        await RestartServer(false);
        SendConnectionState(true);
        if (view.CoreWebView2 != null)
            SendError("局域网启动失败，已恢复为仅本机可用。请重新确认 Wi-Fi。");
    }
    void NetworkChanged(object sender, EventArgs e)
    {
        if (!IsDisposed && IsHandleCreated)
            try
            {
                BeginInvoke(new Action(async () => await CheckNetwork()));
            }
            catch
            {
            }
    }
    Task CheckNetwork()
    {
        if (changingNetwork || quitting || DateTime.UtcNow < retryAfter)
            return Task.FromResult(0);
        bool active = lanActive && DateTime.UtcNow.Ticks - Interlocked.Read(ref lastRemoteUse) <
                                       TimeSpan.FromSeconds(15).Ticks;
        if (active != remoteActive && view.CoreWebView2 != null)
        {
            remoteActive = active;
            view.CoreWebView2.PostWebMessageAsJson(
                json.Serialize(new { type = "remote-activity", active = active }));
        }
        return UpdateNetwork(ReadNetwork());
    }
    async Task UpdateNetwork(NetworkState next)
    {
        if (changingNetwork || quitting || DateTime.UtcNow < retryAfter)
            return;
        changingNetwork = true;
        try
        {
            bool same = (network == null && next == null) ||
                        (network != null && next != null && network.Key == next.Key &&
                         network.IP == next.IP && network.Subnet == next.Subnet);
            if (same && backend != null && !backend.HasExited)
                return;
            if (next != null)
            {
                if (lastNetworkKey.Length > 0 && lastNetworkKey != next.Key)
                {
                    settings.ApprovedNetwork = "";
                    SaveSettings();
                }
                lastNetworkKey = next.Key;
            }
            network = next;
            bool allowed = network != null && settings.ApprovedNetwork == network.Key;
            await ApplyNetwork(allowed);
            if (view.CoreWebView2 != null)
            {
                if (!lanActive && network != null)
                {
                    Restore();
                    ConnectionDialog();
                }
                else
                    SendConnectionState(false);
            }
        }
        catch (Exception e)
        {
            retryAfter = DateTime.UtcNow.AddSeconds(8);
            SendConnectionState(false);
            SendError(e.Message);
        }
        finally
        {
            changingNetwork = false;
        }
    }
    void NavigateHome()
    {
        view.CoreWebView2.Navigate("http://127.0.0.1:" + settings.Port + "/_ui/index.html");
    }
    async Task Initialize()
    {
        try
        {
            LoadSettings();
            network = ReadNetwork();
            lastNetworkKey = network == null ? settings.ApprovedNetwork : network.Key;
            if (network != null && settings.ApprovedNetwork != network.Key)
            {
                settings.ApprovedNetwork = "";
                SaveSettings();
            }
            await ApplyNetwork(network != null && settings.ApprovedNetwork == network.Key);
            var env = await CoreWebView2Environment.CreateAsync(null, Path.Combine(data, "webview"));
            await view.EnsureCoreWebView2Async(env);
            view.CoreWebView2.Settings.AreDefaultContextMenusEnabled = false;
            view.CoreWebView2.Settings.IsStatusBarEnabled = false;
            view.CoreWebView2.AddWebResourceRequestedFilter("http://127.0.0.1:" + settings.Port + "/*",
                                                            CoreWebView2WebResourceContext.All);
            view.CoreWebView2.WebResourceRequested += (s, e) =>
            {
                var uri = new Uri(e.Request.Uri);
                if (uri.Scheme == "http" && uri.Host == "127.0.0.1" && uri.Port == settings.Port)
                    e.Request.Headers.SetHeader("Authorization",
                                                "Basic " + Convert.ToBase64String(Encoding.UTF8.GetBytes(
                                                               settings.Username + ":" + settings.Password)));
            };
            view.CoreWebView2.NavigationStarting += (s, e) =>
            {
                Uri u;
                if (!Uri.TryCreate(e.Uri, UriKind.Absolute, out u) || u.Scheme != "http" ||
                    u.Host != "127.0.0.1" || u.Port != settings.Port ||
                    !(u.AbsolutePath == "/_ui/index.html" || u.Query == "?dl"))
                    e.Cancel = true;
            };
            view.CoreWebView2.NewWindowRequested += (s, e) => e.Handled = true;
            view.CoreWebView2.NavigationCompleted += async (s, e) =>
            {
                if (e.IsSuccess)
                {
                    await view.CoreWebView2.ExecuteScriptAsync(Bridge());
                    SendConnectionState(!lanActive && network != null);
                    loading.Hide();
                    view.BringToFront();
                    using (var graphics = CreateGraphics())
                    {
                        File.WriteAllText(
                            Path.Combine(data, "display-check.txt"),
                            "dpi=" + graphics.DpiX + ", client=" + ClientSize.Width + "x" +
                                ClientSize.Height + ", view=" + view.Width + "x" + view.Height +
                                ", browser=" +
                                await view.CoreWebView2.ExecuteScriptAsync(
                                    "JSON.stringify({width:innerWidth,height:innerHeight,ratio:devicePixelRatio})"));
                    }
                }
                else
                {
                    loading.Text = "页面暂时无法打开，请重新启动。";
                }
            };
            view.CoreWebView2.WebMessageReceived += OnMessage;
            view.CoreWebView2.DownloadStarting += (s, e) =>
            {
                using (var save = new SaveFileDialog())
                {
                    save.FileName = Path.GetFileName(e.ResultFilePath);
                    save.InitialDirectory = Path.Combine(
                        Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads");
                    if (save.ShowDialog(this) == DialogResult.OK)
                    {
                        e.ResultFilePath = save.FileName;
                        e.Handled = true;
                    }
                    else
                        e.Cancel = true;
                }
            };
            NavigateHome();
            networkTimer = new System.Windows.Forms.Timer { Interval = 2000 };
            networkTimer.Tick += async (s, e) => await CheckNetwork();
            networkTimer.Start();
            NetworkChange.NetworkAddressChanged += NetworkChanged;
        }
        catch (WebView2RuntimeNotFoundException)
        {
            loading.Text = "请安装 Microsoft Edge WebView2 Runtime 后重新打开。";
            MessageBox.Show(this, "这台电脑缺少 WebView2 Runtime。请从微软官网下载并安装后重新打开。",
                            "轻递");
        }
        catch (Exception e)
        {
            loading.Text = e.Message;
        }
    }
    string Bridge()
    {
        return "window.desktopReady();window.chrome.webview.addEventListener('message',function(e){if(e.data.type==='paste'){const el=document.getElementById('draft');if(!e.data.text){toast('剪贴板中没有文字');return;}el.setRangeText(e.data.text,el.selectionStart,el.selectionEnd,'end');el.focus();el.dispatchEvent(new Event('input'));}else if(e.data.type==='copied'){toast('已复制');}else if(e.data.type==='error'){toast(e.data.text);}});document.getElementById('pasteButton').onclick=function(){window.chrome.webview.postMessage({type:'paste'});};document.getElementById('copyButton').onclick=function(){window.chrome.webview.postMessage({type:'copy',text:document.getElementById('receivedText').value});};";
    }
    void SendError(string message)
    {
        if (view.CoreWebView2 != null)
            view.CoreWebView2.PostWebMessageAsJson(
                json.Serialize(new { type = "settings-error", text = message }));
    }
    void SendConnectionState(bool open)
    {
        if (view.CoreWebView2 == null || settings == null)
            return;
        address = network == null ? "" : "http://" + network.IP + ":" + settings.Port;
        view.CoreWebView2.PostWebMessageAsJson(
            json.Serialize(new { type = "connection-settings", open = open,
                                 network = network == null ? "未连接 Wi-Fi" : network.Name,
                                 networkKey = network == null ? "" : network.Key, pending = !lanActive,
                                 online = network != null, address = lanActive ? address : "",
                                 qr = CurrentCode(), password = settings.Password,
                                 requirePassword = lanActive ? settings.RequirePassword : true }));
    }
    async void OnMessage(object sender, CoreWebView2WebMessageReceivedEventArgs e)
    {
        try
        {
            Uri u = new Uri(e.Source);
            if (u.Host != "127.0.0.1" || u.Port != settings.Port || u.AbsolutePath != "/_ui/index.html")
                return;
            var message = json.Deserialize<Dictionary<string, object>>(e.WebMessageAsJson);
            string type = (string)message["type"];
            if (type == "paste")
                view.CoreWebView2.PostWebMessageAsJson(json.Serialize(
                    new { type = "paste", text = Clipboard.ContainsText() ? Clipboard.GetText() : "" }));
            else if (type == "copy")
            {
                string text = message.ContainsKey("text") ? (string)message["text"] : "";
                if (text.Length > 0 && text.Length <= 1000000)
                    Clipboard.SetText(text);
                view.CoreWebView2.PostWebMessageAsJson("{\"type\":\"copied\"}");
            }
            else if (type == "open-folder")
                Process.Start("explorer.exe", Quote(settings.SharePath));
            else if (type == "connection-settings")
                ConnectionDialog();
            else if (type == "save-settings")
            {
                if (changingNetwork)
                {
                    SendError("正在更新网络，请稍后再试。");
                    return;
                }
                NetworkState current = ReadNetwork();
                if (current == null || current.Key != (string)message["networkKey"])
                {
                    SendError("Wi-Fi 已变化，请重新确认当前网络。");
                    await CheckNetwork();
                    return;
                }
                bool required = (bool)message["requirePassword"];
                string password = ((string)message["password"]).Trim();
                if (required &&
                    (password.Length < 4 || password.Length > 32 || password.Any(c => char.IsControl(c))))
                {
                    SendError("密码请设置为 4–32 个字符。");
                    return;
                }
                changingNetwork = true;
                try
                {
                    network = current;
                    lastNetworkKey = network.Key;
                    bool credentialChanged =
                        settings.RequirePassword != required || (required && settings.Password != password);
                    settings.RequirePassword = required;
                    if (required)
                        settings.Password = password;
                    settings.ApprovedNetwork = "";
                    if (credentialChanged)
                        settings.SessionKey = Guid.NewGuid().ToString("N");
                    SaveSettings();
                    await ApplyNetwork(true);
                    if (lanActive)
                    {
                        settings.ApprovedNetwork = network.Key;
                        SaveSettings();
                        NavigateHome();
                    }
                }
                finally
                {
                    changingNetwork = false;
                }
            }
        }
        catch (Exception ex)
        {
            SendError(ex.Message);
        }
    }
    void ConnectionDialog()
    {
        Restore();
        SendConnectionState(true);
    }
}
