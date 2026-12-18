using System;
using System.IO;
using System.Linq;
using System.Threading;
using System.Windows.Forms;

namespace OpenAugi
{
    static class Program
    {
        public const string MutexName = @"Local\OpenAugiLauncher";

        [STAThread]
        static void Main(string[] args)
        {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            if (args.Contains("--uninstall"))
            {
                Uninstaller.Run();
                return;
            }

            using (var single = new Mutex(false, MutexName))
            {
                bool owned;
                try
                {
                    // After a self-update the previous process may still be closing.
                    owned = single.WaitOne(args.Contains("--updated") ? 10000 : 0);
                }
                catch (AbandonedMutexException)
                {
                    owned = true;
                }
                if (!owned)
                {
                    MessageBox.Show("Der OpenAugi Launcher läuft bereits.", Brand.LauncherName, MessageBoxButtons.OK, MessageBoxIcon.Information);
                    return;
                }
                try
                {
                    Log.Open(Path.Combine(Brand.LauncherRoot, "launcher", "launcher.log"));
                    Application.ThreadException += (sender, e) => Fatal(e.Exception);
                    AppDomain.CurrentDomain.UnhandledException += (sender, e) => Log.Error("Unerwarteter Fehler", e.ExceptionObject as Exception ?? new Exception("?"));
                    Application.Run(new MainForm());
                }
                finally
                {
                    single.ReleaseMutex();
                }
            }
        }

        static void Fatal(Exception error)
        {
            Log.Error("Unerwarteter Fehler", error);
            MessageBox.Show("Unerwarteter Fehler: " + Log.Describe(error) + "\n\nDetails stehen in " + Log.FilePath, Brand.LauncherName,
                MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
