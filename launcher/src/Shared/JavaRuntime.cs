using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace OpenAugi
{
    /// <summary>Finds a Java runtime of a given major version or installs Eclipse Temurin from Adoptium.</summary>
    static class JavaRuntime
    {
        static readonly Regex ReleaseVersion = new Regex("^JAVA_VERSION=\"(?:1\\.)?(\\d+)", RegexOptions.Multiline);
        static readonly Regex CommandVersion = new Regex("version \"(?:1\\.)?(\\d+)");

        public static int Major(string javaExe)
        {
            try
            {
                if (!File.Exists(javaExe)) return 0;
                string release = Path.Combine(Path.GetDirectoryName(Path.GetDirectoryName(javaExe)), "release");
                if (File.Exists(release))
                {
                    var match = ReleaseVersion.Match(File.ReadAllText(release));
                    if (match.Success) return int.Parse(match.Groups[1].Value);
                }
                var start = new ProcessStartInfo(javaExe, "-version")
                {
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardError = true,
                    RedirectStandardOutput = true,
                };
                using (var process = Process.Start(start))
                {
                    var stderr = process.StandardError.ReadToEndAsync();
                    var stdout = process.StandardOutput.ReadToEndAsync();
                    if (!process.WaitForExit(20000))
                    {
                        try { process.Kill(); } catch (Exception) { }
                        return 0;
                    }
                    var output = CommandVersion.Match(stderr.Result + stdout.Result);
                    return process.ExitCode == 0 && output.Success ? int.Parse(output.Groups[1].Value) : 0;
                }
            }
            catch (Exception)
            {
                return 0;
            }
        }

        /// <summary>Candidates: explicit overrides (file or folder), the target folder, then system installs.</summary>
        public static string Find(int major, string targetDir, IEnumerable<string> overrides)
        {
            var candidates = new List<string>();
            foreach (string item in overrides ?? new string[0])
            {
                if (string.IsNullOrWhiteSpace(item)) continue;
                candidates.Add(Directory.Exists(item) ? Path.Combine(item, "bin", "java.exe") : item);
            }
            candidates.Add(Path.Combine(targetDir, "bin", "java.exe"));
            string javaHome = Environment.GetEnvironmentVariable("JAVA_HOME");
            if (!string.IsNullOrWhiteSpace(javaHome)) candidates.Add(Path.Combine(javaHome, "bin", "java.exe"));
            var programDirs = new[] { Environment.GetEnvironmentVariable("ProgramW6432"), Environment.GetEnvironmentVariable("ProgramFiles") }
                .Where(dir => !string.IsNullOrEmpty(dir)).Distinct(StringComparer.OrdinalIgnoreCase);
            foreach (string programs in programDirs)
            {
                foreach (string vendor in new[] { "Eclipse Adoptium", "Java", "Microsoft", "Zulu", "BellSoft" })
                {
                    string dir = Path.Combine(programs, vendor);
                    if (!Directory.Exists(dir)) continue;
                    try
                    {
                        candidates.AddRange(Directory.GetDirectories(dir).Select(sub => Path.Combine(sub, "bin", "java.exe")));
                    }
                    catch (Exception)
                    {
                    }
                }
            }
            foreach (string candidate in candidates.Distinct(StringComparer.OrdinalIgnoreCase))
            {
                if (!File.Exists(candidate)) continue;
                if (!IsX64(candidate))
                {
                    Log.Detail("Übersprungen (kein 64-Bit-Java): " + candidate);
                    continue;
                }
                if (Major(candidate) == major) return Path.GetFullPath(candidate);
            }
            return null;
        }

        /// <summary>
        /// The game ships only 64-bit natives, so a 32-bit (or ARM) Java cannot run it. Reads the machine type from the
        /// PE header of java.exe instead of starting it.
        /// </summary>
        public static bool IsX64(string javaExe)
        {
            try
            {
                using (var reader = new BinaryReader(File.OpenRead(javaExe)))
                {
                    if (reader.ReadUInt16() != 0x5A4D) return false;
                    reader.BaseStream.Position = 0x3C;
                    reader.BaseStream.Position = reader.ReadInt32();
                    if (reader.ReadUInt32() != 0x00004550) return false;
                    return reader.ReadUInt16() == 0x8664;
                }
            }
            catch (Exception)
            {
                return false;
            }
        }

        public static async Task<string> Ensure(int major, string targetDir, IEnumerable<string> overrides, Action<string, double> status,
            CancellationToken cancel)
        {
            status("Suche Java " + major + " ...", -1);
            string found = await Task.Run(() => Find(major, targetDir, overrides), cancel).ConfigureAwait(false);
            if (found != null)
            {
                Log.Info("Java " + major + ": " + found);
                return found;
            }
            return await Install(major, targetDir, status, cancel).ConfigureAwait(false);
        }

        /// <summary>Downloads the latest Temurin JRE (or JDK when no JRE exists) into <paramref name="targetDir"/>.</summary>
        public static async Task<string> Install(int major, string targetDir, Action<string, double> status, CancellationToken cancel)
        {
            status("Lade Java " + major + " ...", -1);
            Dictionary<string, object> package = null;
            foreach (string image in new[] { "jre", "jdk" })
            {
                string api = "https://api.adoptium.net/v3/assets/latest/" + major + "/hotspot?architecture=x64&image_type=" + image
                    + "&os=windows&vendor=eclipse";
                var assets = Json.ParseArray(await Net.GetString(api, cancel).ConfigureAwait(false));
                if (assets.Length == 0) continue;
                package = ((Dictionary<string, object>)assets[0]).Obj("binary").Obj("package");
                break;
            }
            string link = package.Str("link");
            string checksum = package.Str("checksum");
            long size = package.Long("size");
            if (package == null || link == null || !link.StartsWith("https://github.com/adoptium/", StringComparison.Ordinal)
                || checksum == null || !Regex.IsMatch(checksum, "^[0-9a-fA-F]{64}$"))
            {
                throw new IOException("Adoptium hat keine gültigen Download-Daten für Java " + major + " geliefert.");
            }

            string parent = Path.GetDirectoryName(Path.GetFullPath(targetDir));
            Directory.CreateDirectory(parent);
            string zip = targetDir + ".download.zip";
            string extract = targetDir + ".extract-" + Guid.NewGuid().ToString("N");
            long done = 0;
            await Net.Download(link, zip, "SHA256", checksum, size, delta =>
            {
                done += delta;
                status("Lade Java " + major + " ... " + Mb(done) + " / " + Mb(size), size > 0 ? (double)done / size : -1);
            }, cancel).ConfigureAwait(false);

            status("Entpacke Java " + major + " ...", -1);
            try
            {
                await Task.Run(() => ZipFile.ExtractToDirectory(zip, extract), cancel).ConfigureAwait(false);
                string home = Directory.GetDirectories(extract).FirstOrDefault(dir => File.Exists(Path.Combine(dir, "bin", "java.exe")));
                if (home == null || Major(Path.Combine(home, "bin", "java.exe")) != major)
                {
                    throw new IOException("Das heruntergeladene Java " + major + " lässt sich auf diesem System nicht starten.");
                }
                string previous = targetDir + ".previous-" + Guid.NewGuid().ToString("N");
                if (Directory.Exists(targetDir)) Directory.Move(targetDir, previous);
                try
                {
                    Directory.Move(home, targetDir);
                }
                catch (Exception)
                {
                    if (Directory.Exists(previous)) Directory.Move(previous, targetDir);
                    throw;
                }
                TryDeleteDirectory(previous);
            }
            finally
            {
                Net.TryDelete(zip);
                TryDeleteDirectory(extract);
            }
            string exe = Path.Combine(targetDir, "bin", "java.exe");
            Log.Info("Java " + major + " installiert: " + exe);
            return exe;
        }

        public static string Mb(long bytes)
        {
            return (bytes / 1048576.0).ToString("0.0", System.Globalization.CultureInfo.GetCultureInfo("de-DE")) + " MB";
        }

        public static void TryDeleteDirectory(string dir)
        {
            try
            {
                if (Directory.Exists(dir)) Directory.Delete(dir, true);
            }
            catch (Exception)
            {
            }
        }
    }
}
