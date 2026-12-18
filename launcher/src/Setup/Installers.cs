using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using Microsoft.Win32;

namespace OpenAugi
{
    enum Target
    {
        Launcher,
        Prism,
        Minecraft,
    }

    /// <summary>
    /// The three install targets. Prism and the official launcher get the same files the PowerShell installers
    /// write (install-prism.ps1, install-minecraft.ps1); downloads are checked against GitHub's SHA-256 digests.
    /// </summary>
    static class Installers
    {
        /// <summary>Installs <paramref name="target"/> and returns the game directory the import should go to.</summary>
        public static async Task<string> Run(Target target, string folder, Action<string, double> status, CancellationToken cancel)
        {
            string work = Path.Combine(Path.GetTempPath(), "openaugi-setup-" + Guid.NewGuid().ToString("N"));
            try
            {
                switch (target)
                {
                    case Target.Launcher:
                        return await Task.Run(() => InstallLauncher(status), cancel).ConfigureAwait(false);
                    case Target.Prism:
                        return await InstallPrism(folder, work, status, cancel).ConfigureAwait(false);
                    default:
                        return await InstallMinecraft(folder, work, status, cancel).ConfigureAwait(false);
                }
            }
            finally
            {
                JavaRuntime.TryDeleteDirectory(work);
            }
        }

        static bool Running(string processName)
        {
            var processes = Process.GetProcessesByName(processName);
            foreach (var process in processes) process.Dispose();
            return processes.Length > 0;
        }

        // ------------------------------------------------------------ OpenAugi Launcher

        static string InstallLauncher(Action<string, double> status)
        {
            status("Installiere den OpenAugi Launcher ...", -1);
            if (Running(Path.GetFileNameWithoutExtension(Brand.LauncherExeName)))
            {
                throw new InvalidOperationException("Bitte den OpenAugi Launcher schließen und erneut auf Installieren klicken.");
            }
            string dir = Brand.LauncherInstallDir;
            string exe = Path.Combine(dir, Brand.LauncherExeName);
            Directory.CreateDirectory(dir);
            using (var embedded = typeof(Installers).Assembly.GetManifestResourceStream("OpenAugi.Launcher.exe"))
            {
                if (embedded == null) throw new InvalidOperationException("Dem Setup fehlt der Launcher.");
                using (var output = File.Create(exe + ".tmp")) embedded.CopyTo(output);
            }
            Replace(exe + ".tmp", exe);
            Log.Info("Launcher installiert: " + exe);

            foreach (string link in Installed.Shortcuts())
            {
                try
                {
                    Directory.CreateDirectory(Path.GetDirectoryName(link));
                    Shell.CreateShortcut(link, exe, "", "Minecraft 1.8.9 mit OpenAugi starten");
                    Log.Info("Verknüpfung: " + link);
                }
                catch (Exception error)
                {
                    Log.Error("Verknüpfung " + link + " nicht angelegt", error);
                }
            }

            using (var key = Registry.CurrentUser.CreateSubKey(Brand.UninstallKey))
            {
                key.SetValue("DisplayName", Brand.LauncherName);
                key.SetValue("DisplayIcon", exe + ",0");
                key.SetValue("DisplayVersion", Brand.LauncherVersion);
                key.SetValue("Publisher", "OpenAugi");
                key.SetValue("InstallLocation", dir);
                key.SetValue("UninstallString", Shell.Quote(exe) + " --uninstall");
                key.SetValue("NoModify", 1, RegistryValueKind.DWord);
                key.SetValue("NoRepair", 1, RegistryValueKind.DWord);
                key.SetValue("EstimatedSize", (int)(new FileInfo(exe).Length / 1024), RegistryValueKind.DWord);
            }
            Directory.CreateDirectory(Brand.LauncherRoot);
            return Brand.LauncherRoot;
        }

        // ------------------------------------------------------------ Prism Launcher

        public static bool IsPrismFolder(string folder)
        {
            return !string.IsNullOrEmpty(folder) && (File.Exists(Path.Combine(folder, "prismlauncher.cfg")) || Directory.Exists(Path.Combine(folder, "instances")));
        }

        static async Task<string> InstallPrism(string prismDir, string work, Action<string, double> status, CancellationToken cancel)
        {
            if (!IsPrismFolder(prismDir))
            {
                throw new DirectoryNotFoundException("Prism Launcher wurde in " + prismDir + " nicht gefunden. Starte Prism einmal oder wähle den richtigen Ordner.");
            }
            if (Running("prismlauncher")) throw new InvalidOperationException("Bitte den Prism Launcher schließen und erneut auf Installieren klicken.");

            status("Suche das neueste Release ...", -1);
            var release = await Release.Latest(cancel).ConfigureAwait(false);
            string jar = await DownloadAsset(release, Brand.JarAsset, work, status, cancel).ConfigureAwait(false);

            string javaDir = Path.Combine(prismDir, "java");
            var prismJava = Directory.Exists(javaDir) ? Directory.GetDirectories(javaDir) : new string[0];
            string java8 = await JavaRuntime.Ensure(8, Path.Combine(prismDir, "openaugi-jdk8"),
                new[] { Environment.GetEnvironmentVariable("OPENAUGI_JDK8") }.Concat(prismJava), status, cancel).ConfigureAwait(false);
            string java25 = await JavaRuntime.Ensure(25, Path.Combine(prismDir, "openaugi-jdk25"),
                new[] { UserJava25(), Environment.GetEnvironmentVariable("OPENAUGI_JAVA25") }.Concat(prismJava), status, cancel).ConfigureAwait(false);

            status("Richte die Prism-Instanz ein ...", -1);
            string meta = Path.Combine(prismDir, "meta", "net.minecraft", "1.8.9.json");
            var minecraft = Json.ParseObject(File.Exists(meta)
                ? File.ReadAllText(meta)
                : await Net.GetString("https://meta.prismlauncher.org/v1/net.minecraft/1.8.9.json", cancel).ConfigureAwait(false));
            minecraft["mainJar"] = new Dictionary<string, object>
            {
                { "name", "custom:customjar:1" }, { "MMC-hint", "local" }, { "MMC-displayname", "OpenAugi" },
            };
            minecraft["libraries"] = new object[0];
            minecraft.Remove("logging");
            var pack = new Dictionary<string, object>
            {
                {
                    "components", new object[]
                    {
                        new Dictionary<string, object>
                        {
                            { "cachedName", "LWJGL 2" }, { "cachedVersion", "2.9.4-nightly-20150209" }, { "cachedVolatile", true },
                            { "dependencyOnly", true }, { "uid", "org.lwjgl" }, { "version", "2.9.4-nightly-20150209" },
                        },
                        new Dictionary<string, object>
                        {
                            { "cachedName", "Minecraft" },
                            { "cachedRequires", new object[] { new Dictionary<string, object> { { "suggests", "2.9.4-nightly-20150209" }, { "uid", "org.lwjgl" } } } },
                            { "cachedVersion", "1.8.9" }, { "important", true }, { "uid", "net.minecraft" }, { "version", "1.8.9" },
                        },
                    }
                },
                { "formatVersion", 1 },
            };

            string instance = Path.Combine(prismDir, "instances", Brand.VersionId);
            Directory.CreateDirectory(Path.Combine(instance, "patches"));
            Directory.CreateDirectory(Path.Combine(instance, "libraries"));
            string dotMinecraft = Path.Combine(instance, ".minecraft");
            string gameDir = Directory.Exists(dotMinecraft) ? dotMinecraft : Path.Combine(instance, "minecraft");
            Directory.CreateDirectory(gameDir);
            WriteText(Path.Combine(instance, "mmc-pack.json"), Json.Write(pack));
            WriteText(Path.Combine(instance, "patches", "net.minecraft.json"), Json.Write(minecraft));
            CopyFile(jar, Path.Combine(instance, "libraries", "customjar-1.jar"));
            WriteInstanceConfig(Path.Combine(instance, "instance.cfg"), java8, java25);
            Log.Info("Prism-Instanz eingerichtet: " + instance);
            return gameDir;
        }

        /// <summary>Sets the keys the instance needs and keeps everything else (memory, window size, play time).</summary>
        static void WriteInstanceConfig(string file, string java8, string java25)
        {
            var lines = File.Exists(file) ? File.ReadAllLines(file).ToList() : new List<string>();
            if (!lines.Any(line => line.Trim() == "[General]")) lines.Insert(0, "[General]");
            string env = Json.Write(new Dictionary<string, string> { { "OPENAUGI_JAVA25", java25 } });
            SetIni(lines, "ConfigVersion", "1.3", true);
            SetIni(lines, "InstanceType", "OneSix", false);
            SetIni(lines, "name", Brand.ProfileName, true);
            SetIni(lines, "iconKey", "default", true);
            SetIni(lines, "OverrideJavaLocation", "true", false);
            SetIni(lines, "AutomaticJava", "false", false);
            SetIni(lines, "JavaPath", IniQuote(java8), false);
            SetIni(lines, "OverrideJavaArgs", "true", true);
            SetIni(lines, "JvmArgs", "", true);
            SetIni(lines, "OverrideEnv", "true", false);
            SetIni(lines, "Env", IniQuote(env), false);
            WriteText(file, string.Join(Environment.NewLine, lines) + Environment.NewLine);
        }

        static string IniQuote(string value)
        {
            return "\"" + value.Replace("\\", "\\\\").Replace("\"", "\\\"") + "\"";
        }

        static void SetIni(List<string> lines, string key, string value, bool onlyIfMissing)
        {
            int start = lines.FindIndex(line => line.Trim() == "[General]");
            int end = lines.FindIndex(start + 1, line => line.TrimStart().StartsWith("["));
            if (end < 0) end = lines.Count;
            for (int i = start + 1; i < end; i++)
            {
                if (!lines[i].StartsWith(key + "=", StringComparison.Ordinal)) continue;
                if (!onlyIfMissing) lines[i] = key + "=" + value;
                return;
            }
            int insert = end;
            while (insert > start + 1 && lines[insert - 1].Trim().Length == 0) insert--;
            lines.Insert(insert, key + "=" + value);
        }

        // ------------------------------------------------------------ Minecraft Launcher

        static async Task<string> InstallMinecraft(string mcDir, string work, Action<string, double> status, CancellationToken cancel)
        {
            if (Running("MinecraftLauncher") || Running("Minecraft"))
            {
                throw new InvalidOperationException("Bitte den Minecraft Launcher schließen und erneut auf Installieren klicken, sonst überschreibt er das Profil.");
            }
            Directory.CreateDirectory(mcDir);
            status("Suche das neueste Release ...", -1);
            var release = await Release.Latest(cancel).ConfigureAwait(false);
            string json = await DownloadAsset(release, Brand.JsonAsset, work, status, cancel).ConfigureAwait(false);
            string jar = await DownloadAsset(release, Brand.JarAsset, work, status, cancel).ConfigureAwait(false);
            string java8 = await JavaRuntime.Ensure(8, Path.Combine(mcDir, "openaugi-jdk8"),
                new[] { Environment.GetEnvironmentVariable("OPENAUGI_JDK8") }, status, cancel).ConfigureAwait(false);
            string java25 = await JavaRuntime.Ensure(25, Path.Combine(mcDir, "openaugi-jdk25"),
                new[] { UserJava25(), Environment.GetEnvironmentVariable("OPENAUGI_JAVA25") }, status, cancel).ConfigureAwait(false);

            status("Richte das Launcher-Profil ein ...", -1);
            var version = Json.ParseObject(File.ReadAllText(json));
            if (version.Str("mainClass") == null) throw new FormatException(Brand.JsonAsset + " enthält keine Minecraft-Hauptklasse.");
            version["id"] = Brand.VersionId;
            string versionDir = Path.Combine(mcDir, "versions", Brand.VersionId);
            Directory.CreateDirectory(versionDir);
            WriteText(Path.Combine(versionDir, Brand.VersionId + ".json"), Json.Write(version));
            CopyFile(jar, Path.Combine(versionDir, Brand.VersionId + ".jar"));

            var files = new[] { "launcher_profiles.json", "launcher_profiles_microsoft_store.json" }
                .Where(name => File.Exists(Path.Combine(mcDir, name))).ToList();
            if (files.Count == 0) files.Add("launcher_profiles.json");
            string now = DateTime.UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'");
            foreach (string name in files)
            {
                string path = Path.Combine(mcDir, name);
                Dictionary<string, object> data;
                if (File.Exists(path))
                {
                    data = Json.ParseObject(File.ReadAllText(path));
                    File.Copy(path, path + ".openaugi-backup", true);
                }
                else
                {
                    data = new Dictionary<string, object>
                    {
                        { "profiles", new Dictionary<string, object>() }, { "settings", new Dictionary<string, object>() }, { "version", 3 },
                    };
                }
                var profiles = data.Obj("profiles") ?? new Dictionary<string, object>();
                var profile = profiles.Obj(Brand.ProfileKey) ?? new Dictionary<string, object>();
                if (profile.Str("created") == null) profile["created"] = now;
                if (profile.Str("icon") == null) profile["icon"] = "Enchanting_Table";
                profile["javaDir"] = java8;
                profile["lastUsed"] = now;
                profile["lastVersionId"] = Brand.VersionId;
                profile["name"] = Brand.ProfileName;
                profile["type"] = "custom";
                profiles[Brand.ProfileKey] = profile;
                data["profiles"] = profiles;
                WriteText(path, Json.Write(data));
                Log.Info("Launcher-Profil in " + name + " aktualisiert.");
            }

            // The official launcher cannot pass environment variables; the client finds Java 25 through this one.
            await Task.Run(() => Environment.SetEnvironmentVariable("OPENAUGI_JAVA25", java25, EnvironmentVariableTarget.User), cancel).ConfigureAwait(false);
            return mcDir;
        }

        // ------------------------------------------------------------ helpers

        static string UserJava25()
        {
            return Environment.GetEnvironmentVariable("OPENAUGI_JAVA25", EnvironmentVariableTarget.User);
        }

        static async Task<string> DownloadAsset(Release release, string name, string work, Action<string, double> status, CancellationToken cancel)
        {
            var asset = release.Require(name);
            if (asset.Sha256 == null) Log.Info("Warnung: GitHub liefert für " + name + " keine Prüfsumme, nur die Größe wird geprüft.");
            string file = Path.Combine(work, name);
            long done = 0;
            await Net.Download(asset.Url, file, "SHA256", asset.Sha256, asset.Size, delta =>
            {
                done += delta;
                status("Lade " + name + " (" + release.Tag + ") ... " + JavaRuntime.Mb(done) + " / " + JavaRuntime.Mb(asset.Size),
                    asset.Size > 0 ? (double)done / asset.Size : -1);
            }, cancel).ConfigureAwait(false);
            Log.Info(name + " " + release.Tag + " geladen und geprüft.");
            return file;
        }

        static void WriteText(string file, string text)
        {
            File.WriteAllText(file + ".tmp", text, new System.Text.UTF8Encoding(false));
            Replace(file + ".tmp", file);
        }

        static void CopyFile(string source, string target)
        {
            File.Copy(source, target + ".tmp", true);
            Replace(target + ".tmp", target);
        }

        static void Replace(string temp, string target)
        {
            if (File.Exists(target)) File.Replace(temp, target, null);
            else File.Move(temp, target);
        }
    }
}
