using System;
using System.IO;
using System.Net;
using System.Text;
using System.Reflection;
using System.Threading;
using System.Windows.Forms;
class HostBehaviourTests
{
    static ShareForm form;
    static object Call(string method, params object[] args)
    {
        return typeof(ShareForm)
            .GetMethod(method, BindingFlags.Instance | BindingFlags.NonPublic)
            .Invoke(form, args);
    }
    static void Set(string field, object value)
    {
        typeof(ShareForm)
            .GetField(field, BindingFlags.Instance | BindingFlags.NonPublic)
            .SetValue(form, value);
    }
    static string Get(string password)
    {
        var req = (HttpWebRequest)WebRequest.Create("http://127.0.0.1:3936/private-test.txt");
        req.Proxy = null;
        req.Timeout = 2000;
        if (password != null)
            req.Headers["Authorization"] =
                "Basic " + Convert.ToBase64String(Encoding.UTF8.GetBytes("phone:" + password));
        try
        {
            using (var r = req.GetResponse()) using (
                var reader = new StreamReader(r.GetResponseStream())) return reader.ReadToEnd();
        }
        catch (WebException e)
        {
            if (e.Response != null)
            {
                using (var r = (HttpWebResponse)e.Response) return "HTTP:" + (int)r.StatusCode;
            }
            throw;
        }
    }
    static void Assert(bool condition, string label)
    {
        if (!condition)
            throw new Exception(label);
        Console.WriteLine("PASS: " + label);
    }
    static void Start()
    {
        Call("StartServer", false);
        for (int i = 0; i < 40; i++)
        {
            Thread.Sleep(150);
            try
            {
                Get(null);
                return;
            }
            catch
            {
            }
        }
        throw new Exception("Test server failed to start");
    }
    [STAThread]
    static int Main(string[] args)
    {
        Application.EnableVisualStyles();
        try
        {
            form = new ShareForm();
            Set("data", Path.GetFullPath(args[0]));
            Set("app", Path.GetFullPath(args[1]));
            Call("LoadSettings");
            var settings = (Settings) typeof(ShareForm)
                               .GetField("settings", BindingFlags.Instance | BindingFlags.NonPublic)
                               .GetValue(form);
            settings.Port = 3936;
            settings.Python = args[2];
            File.WriteAllText(Path.Combine(settings.SharePath, "private-test.txt"), "private-test-payload");
            var network = Activator.CreateInstance(
                typeof(ShareForm).GetNestedType("NetworkState", BindingFlags.NonPublic), true);
            network.GetType().GetField("Name").SetValue(network, "Test Wi-Fi");
            network.GetType().GetField("Key").SetValue(network, "test-network");
            network.GetType().GetField("IP").SetValue(network, "127.0.0.2");
            network.GetType().GetField("Subnet").SetValue(network, "127.0.0.0/8");
            Assert(System.Text.RegularExpressions.Regex.IsMatch(settings.Password, "^[0-9]{6}$"),
                   "Fresh pairing password has six digits");
            Start();
            Assert(Get(null).StartsWith("HTTP:"), "Password enabled blocks anonymous file access");
            Assert(Get(settings.Password) == "private-test-payload", "Correct password authenticates");
            Assert(Get("wrong-pass").StartsWith("HTTP:"), "Incorrect password is rejected");
            string conf = File.ReadAllText(Path.Combine(args[0], "server.conf"));
            Assert(conf.Contains("i: 127.0.0.1\n") && !conf.Contains("  zm\n"),
                   "Before network approval only loopback is exposed and discovery is off");
            Call("StopServer");
            string old = settings.Password;
            settings.Password = "Test@9264";
            Call("SaveSettings");
            Start();
            Assert(Get(old).StartsWith("HTTP:"), "Old password stops authenticating after change");
            Assert(Get(settings.Password) == "private-test-payload", "Custom password authenticates");
            Call("StopServer");
            settings.RequirePassword = false;
            Call("SaveSettings");
            Start();
            Assert(Get(null) == "private-test-payload", "Password disabled permits anonymous file access");
            Call("StopServer");
            Call("LoadSettings");
            var reread = (Settings) typeof(ShareForm)
                             .GetField("settings", BindingFlags.Instance | BindingFlags.NonPublic)
                             .GetValue(form);
            Assert(!reread.RequirePassword && reread.Password == "Test@9264",
                   "Custom password and switch persist across restart");
            reread.ApprovedNetwork = "test-network";
            Set("lastNetworkKey", "a-different-wifi");
            var change = (System.Threading.Tasks.Task)Call("UpdateNetwork", network);
            while (!change.IsCompleted)
            {
                Application.DoEvents();
                Thread.Sleep(25);
            }
            change.GetAwaiter().GetResult();
            Assert(reread.ApprovedNetwork == "",
                   "Entering a different Wi-Fi clears prior approval, including revisiting a network");
            Assert(File.ReadAllText(Path.Combine(args[0], "server.conf")).Contains("i: 127.0.0.1\n"),
                   "Network change leaves sharing local until desktop confirmation");
            Assert(!(bool)Call("ServerReady", "127.0.0.2"),
                   "A working localhost must not pass LAN readiness");
            Call("StopServer");
            reread.RequirePassword = true;
            Call("StartServer", true);
            for (int i = 0; i < 30 && !(bool)Call("ServerReady", "127.0.0.2"); i++)
                Thread.Sleep(250);
            Assert((bool)Call("ServerReady", "127.0.0.2"),
                   "Approved listener serves the correct computer identity");
            Assert(File.Exists(Path.Combine(args[0], "connect.svg")),
                   "Approved network generates connection QR");
            Call("StopServer");
            Start();
            Assert(!File.Exists(Path.Combine(args[0], "connect.svg")),
                   "Returning to local mode removes the stale QR");
            return 0;
        }
        catch (Exception e)
        {
            Console.Error.WriteLine(e);
            return 1;
        }
        finally
        {
            if (form != null)
            {
                Call("StopServer");
                Set("quitting", true);
                form.Close();
                form.Dispose();
            }
        }
    }
}
