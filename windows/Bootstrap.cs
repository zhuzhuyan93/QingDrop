using System;
using System.IO;
using System.IO.Compression;
using System.Diagnostics;
using System.Reflection;
using System.Windows.Forms;
static class Bootstrap
{
    [STAThread]
    static void Main(string[] args)
    {
        try
        {
            string dir =
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                             "WiFiShare", "app-1.3.0");
            Directory.CreateDirectory(dir);
            string marker = Path.Combine(dir, "installed-v3");
            if (!File.Exists(marker))
            {
                using (Stream stream = Assembly.GetExecutingAssembly().GetManifestResourceStream(
                           "payload.zip")) using (var zip = new ZipArchive(stream, ZipArchiveMode.Read))
                {
                    foreach (var entry in zip.Entries)
                    {
                        string target = Path.GetFullPath(Path.Combine(dir, entry.FullName));
                        if (!target.StartsWith(dir + Path.DirectorySeparatorChar,
                                               StringComparison.OrdinalIgnoreCase))
                            throw new Exception("Invalid package path");
                        Directory.CreateDirectory(Path.GetDirectoryName(target));
                        using (var input = entry.Open()) using (var output = File.Create(target))
                            input.CopyTo(output);
                    }
                }
                File.WriteAllText(marker, "1.3.0");
            }
            if (args.Length > 0 && args[0] == "--extract-only")
                return;
            Process.Start(
                new ProcessStartInfo { FileName = Path.Combine(dir, "QingDrop.Host.exe"),
                                       Arguments = args.Length > 0 && args[0] == "--stop" ? "--stop" : "",
                                       WorkingDirectory = dir, UseShellExecute = false });
        }
        catch (Exception e)
        {
            MessageBox.Show(e.Message, "轻递", MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
