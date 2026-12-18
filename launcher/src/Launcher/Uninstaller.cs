using System;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

namespace OpenAugi
{
    /// <summary>Removes what the setup installed. Runs from "Apps &amp; Features" as "OpenAugi Launcher.exe --uninstall".</summary>
    static class Uninstaller
    {
        public static void Run()
        {
            using (var single = new Mutex(false, Program.MutexName))
            {
                bool owned;
                try
                {
                    owned = single.WaitOne(0);
                }
                catch (AbandonedMutexException)
                {
                    owned = true;
                }
                if (!owned)
                {
                    MessageBox.Show("Bitte schließe zuerst den OpenAugi Launcher.", Brand.LauncherName, MessageBoxButtons.OK, MessageBoxIcon.Information);
                    return;
                }
                try
                {
                    Uninstall();
                }
                finally
                {
                    single.ReleaseMutex();
                }
            }
        }

        static void Uninstall()
        {
            if (GameFiles.NativesInUse(Brand.LauncherRoot))
            {
                MessageBox.Show("Bitte schließe zuerst Minecraft.", Brand.LauncherName, MessageBoxButtons.OK, MessageBoxIcon.Information);
                return;
            }
            if (MessageBox.Show("OpenAugi Launcher deinstallieren?", Brand.LauncherName, MessageBoxButtons.OKCancel, MessageBoxIcon.Question)
                != DialogResult.OK)
            {
                return;
            }
            bool data = MessageBox.Show(
                "Auch die Spieldaten löschen?\n\n" + Brand.LauncherRoot + "\n\nDas sind Configs, Accounts, Welten und die Java-Laufzeiten des Launchers.",
                Brand.LauncherName, MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) == DialogResult.Yes;

            foreach (string link in Installed.Shortcuts()) Net.TryDelete(link);
            try
            {
                Registry.CurrentUser.DeleteSubKeyTree(Brand.UninstallKey, false);
            }
            catch (Exception)
            {
            }
            if (data)
            {
                try
                {
                    Directory.Delete(Brand.LauncherRoot, true);
                }
                catch (Exception error)
                {
                    MessageBox.Show("Die Spieldaten konnten nicht vollständig gelöscht werden:\n" + error.Message, Brand.LauncherName,
                        MessageBoxButtons.OK, MessageBoxIcon.Warning);
                }
            }
            MessageBox.Show("OpenAugi Launcher wurde entfernt.", Brand.LauncherName, MessageBoxButtons.OK, MessageBoxIcon.Information);

            // Only ever remove the folder the setup created, never wherever the exe was started from. Windows keeps the
            // running exe locked, so cmd retries for up to half a minute after this process has exited.
            string dir = Path.GetDirectoryName(Application.ExecutablePath);
            if (string.Equals(Path.GetFullPath(dir).TrimEnd('\\'), Path.GetFullPath(Brand.LauncherInstallDir).TrimEnd('\\'), StringComparison.OrdinalIgnoreCase))
            {
                string quoted = Shell.Quote(dir.TrimEnd('\\'));
                Process.Start(new ProcessStartInfo("cmd.exe", "/d /c for /l %i in (1,1,30) do @(ping -n 2 127.0.0.1 >nul & rmdir /s /q " + quoted
                    + " 2>nul & if not exist " + quoted + " exit)")
                {
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    WorkingDirectory = Path.GetTempPath(),
                });
            }
        }
    }
}
