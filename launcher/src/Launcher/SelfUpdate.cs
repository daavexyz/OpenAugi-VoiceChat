using System;
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace OpenAugi
{
    /// <summary>
    /// Replaces the running launcher with the release's OpenAugi-Launcher.exe when their SHA-256 differ. Windows lets a
    /// running exe be renamed, so the old file moves aside and is deleted on the next start.
    /// </summary>
    static class SelfUpdate
    {
        static string Self
        {
            get { return Application.ExecutablePath; }
        }

        public static void CleanupPrevious()
        {
            Net.TryDelete(Self + ".old");
            Net.TryDelete(Self + ".new");
        }

        /// <summary>Returns true when a new launcher was started and this one should exit.</summary>
        public static async Task<bool> TryApply(Release release, CancellationToken cancel)
        {
            var asset = release.Find(Brand.LauncherAsset);
            if (asset == null || asset.Sha256 == null) return false;
            try
            {
                if (string.Equals(Net.FileHash(Self, "SHA256"), asset.Sha256, StringComparison.OrdinalIgnoreCase)) return false;
                Log.Info("Neue Launcher-Version gefunden (" + release.Tag + "), aktualisiere ...");
                string fresh = Self + ".new";
                string old = Self + ".old";
                await Net.Download(asset.Url, fresh, "SHA256", asset.Sha256, asset.Size, null, cancel).ConfigureAwait(false);
                Net.TryDelete(old);
                File.Move(Self, old);
                try
                {
                    File.Move(fresh, Self);
                }
                catch (Exception)
                {
                    File.Move(old, Self);
                    throw;
                }
                Process.Start(new ProcessStartInfo(Self, "--updated") { UseShellExecute = false });
                return true;
            }
            catch (Exception error) when (!(error is OperationCanceledException))
            {
                Log.Error("Launcher-Update übersprungen", error);
                return false;
            }
        }
    }
}
