using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;

namespace OpenAugi
{
    /// <summary>An installed client version with everything the JVM needs.</summary>
    sealed class GameInstall
    {
        public string Root;
        public string Tag;
        public string Jar;
        public string MainClass;
        public string Arguments;
        public string AssetIndex;
        public readonly List<string> Classpath = new List<string>();

        public string NativesDir { get { return Path.Combine(Root, "natives"); } }
        public string AssetsDir { get { return Path.Combine(Root, "assets"); } }
        public string LibrariesDir { get { return Path.Combine(Root, "libraries"); } }
    }

    /// <summary>
    /// Keeps the launcher's game directory complete: the client from the latest GitHub release, the libraries and
    /// natives its version JSON lists, and the vanilla assets. Existing files are only re-downloaded when they are
    /// missing or wrong.
    /// </summary>
    static class GameFiles
    {
        const string Marker = "verified.sha256";

        public static async Task<GameInstall> EnsureClient(string root, Release release, string knownTag, Action<string, double> status,
            CancellationToken cancel)
        {
            string versions = Path.Combine(root, "versions");
            string tag = release != null ? release.Tag : knownTag;
            if (string.IsNullOrEmpty(tag) || !IsCurrent(Path.Combine(versions, Safe(tag)), release))
            {
                try
                {
                    if (release == null) throw new IOException("GitHub ist nicht erreichbar.");
                    await DownloadClient(Path.Combine(versions, Safe(tag)), release, status, cancel).ConfigureAwait(false);
                }
                catch (Exception error) when (!(error is OperationCanceledException))
                {
                    // Offline, or the release is still uploading: keep playing the newest complete version on disk.
                    string fallback = Directory.Exists(versions)
                        ? Directory.GetDirectories(versions).Where(IsComplete).OrderByDescending(Directory.GetLastWriteTimeUtc).Select(Path.GetFileName).FirstOrDefault()
                        : null;
                    if (fallback == null)
                    {
                        if (release == null) throw new IOException("GitHub ist nicht erreichbar und es ist noch keine OpenAugi-Version installiert.");
                        throw;
                    }
                    if (release != null) Log.Error("OpenAugi " + release.Tag + " konnte nicht installiert werden, starte " + fallback, error);
                    return Read(root, fallback, Path.Combine(versions, fallback));
                }
            }
            string dir = Path.Combine(versions, Safe(tag));
            var install = Read(root, tag, dir);
            RemoveOtherVersions(versions, Safe(tag));
            return install;
        }

        /// <summary>Complete, and still the file the release offers (an asset can be replaced under the same tag).</summary>
        static bool IsCurrent(string dir, Release release)
        {
            if (!IsComplete(dir)) return false;
            var jar = release != null ? release.Find(Brand.JarAsset) : null;
            if (jar == null || string.IsNullOrEmpty(jar.Sha256)) return true;
            try
            {
                return string.Equals(File.ReadAllText(Path.Combine(dir, Marker)).Trim(), jar.Sha256, StringComparison.OrdinalIgnoreCase);
            }
            catch (IOException)
            {
                return false;
            }
        }

        static string Safe(string tag)
        {
            foreach (char c in Path.GetInvalidFileNameChars()) tag = tag.Replace(c, '_');
            return tag;
        }

        static bool IsComplete(string dir)
        {
            string jar = Path.Combine(dir, Brand.JarAsset);
            return File.Exists(Path.Combine(dir, Marker)) && File.Exists(jar) && File.Exists(Path.Combine(dir, Brand.JsonAsset));
        }

        static async Task DownloadClient(string dir, Release release, Action<string, double> status, CancellationToken cancel)
        {
            var jar = release.Require(Brand.JarAsset);
            var json = release.Require(Brand.JsonAsset);
            if (jar.Sha256 == null) Log.Info("Warnung: GitHub liefert für " + jar.Name + " keine Prüfsumme, nur die Größe wird geprüft.");
            Directory.CreateDirectory(dir);
            Net.TryDelete(Path.Combine(dir, Marker));
            Log.Info("Lade OpenAugi " + release.Tag + " ...");
            await Net.Download(json.Url, Path.Combine(dir, Brand.JsonAsset), "SHA256", json.Sha256, json.Size, null, cancel).ConfigureAwait(false);
            long done = 0;
            await Net.Download(jar.Url, Path.Combine(dir, Brand.JarAsset), "SHA256", jar.Sha256, jar.Size, delta =>
            {
                done += delta;
                status("Lade OpenAugi " + release.Tag + " ... " + JavaRuntime.Mb(done) + " / " + JavaRuntime.Mb(jar.Size),
                    jar.Size > 0 ? (double)done / jar.Size : -1);
            }, cancel).ConfigureAwait(false);
            File.WriteAllText(Path.Combine(dir, Marker), jar.Sha256 ?? "");
            Log.Info("OpenAugi " + release.Tag + " installiert.");
        }

        static GameInstall Read(string root, string tag, string dir)
        {
            var json = Json.ParseObject(File.ReadAllText(Path.Combine(dir, Brand.JsonAsset)));
            var install = new GameInstall
            {
                Root = root,
                Tag = tag,
                Jar = Path.Combine(dir, Brand.JarAsset),
                MainClass = json.Str("mainClass"),
                Arguments = json.Str("minecraftArguments"),
                AssetIndex = json.Obj("assetIndex").Str("id"),
            };
            if (string.IsNullOrEmpty(install.MainClass) || string.IsNullOrEmpty(install.Arguments))
            {
                throw new FormatException(Brand.JsonAsset + " enthält keine Startdaten.");
            }
            return install;
        }

        static void RemoveOtherVersions(string versions, string keep)
        {
            foreach (string dir in Directory.GetDirectories(versions))
            {
                // A running game keeps its jar open; that folder goes on a later start.
                if (!string.Equals(Path.GetFileName(dir), keep, StringComparison.OrdinalIgnoreCase)) JavaRuntime.TryDeleteDirectory(dir);
            }
        }

        public static async Task EnsureLibraries(GameInstall install, Action<string, double> status, CancellationToken cancel)
        {
            status("Prüfe Bibliotheken ...", -1);
            var json = Json.ParseObject(File.ReadAllText(Path.Combine(Path.GetDirectoryName(install.Jar), Brand.JsonAsset)));
            install.Classpath.Clear();
            var natives = new List<KeyValuePair<string, string[]>>();
            foreach (var item in json.Arr("libraries"))
            {
                var library = item as Dictionary<string, object>;
                if (library == null || !Allowed(library)) continue;
                var downloads = library.Obj("downloads");
                var artifact = downloads.Obj("artifact");
                if (artifact != null)
                {
                    string file = await Library(install, artifact, cancel).ConfigureAwait(false);
                    install.Classpath.Add(file);
                }
                string classifier = library.Obj("natives").Str("windows");
                if (classifier != null)
                {
                    var native = downloads.Obj("classifiers").Obj(classifier.Replace("${arch}", "64"));
                    if (native == null) throw new FormatException("Natives für " + library.Str("name") + " fehlen.");
                    string file = await Library(install, native, cancel).ConfigureAwait(false);
                    var excludes = library.Obj("extract").Arr("exclude").Select(value => Convert.ToString(value)).ToArray();
                    natives.Add(new KeyValuePair<string, string[]>(file, excludes));
                }
            }
            install.Classpath.Add(install.Jar);
            Directory.CreateDirectory(install.NativesDir);
            foreach (var native in natives) Extract(native.Key, install.NativesDir, native.Value);
        }

        static async Task<string> Library(GameInstall install, Dictionary<string, object> download, CancellationToken cancel)
        {
            string relative = download.Str("path").Replace('/', Path.DirectorySeparatorChar);
            string file = Path.Combine(install.LibrariesDir, relative);
            string sha1 = download.Str("sha1");
            long size = download.Long("size");
            if (File.Exists(file) && (size <= 0 || new FileInfo(file).Length == size)
                && (sha1 == null || string.Equals(Net.FileHash(file, "SHA1"), sha1, StringComparison.OrdinalIgnoreCase)))
            {
                return file;
            }
            Log.Info("Lade " + Path.GetFileName(file));
            await Net.Download(download.Str("url"), file, "SHA1", sha1, size, null, cancel).ConfigureAwait(false);
            return file;
        }

        /// <summary>Mojang library rules: without rules a library applies everywhere, otherwise the last matching rule wins.</summary>
        static bool Allowed(Dictionary<string, object> library)
        {
            var rules = library.Arr("rules");
            if (rules.Length == 0) return true;
            bool allowed = false;
            foreach (var item in rules)
            {
                var rule = item as Dictionary<string, object>;
                if (rule == null) continue;
                var os = rule.Obj("os");
                bool matches = os == null || (os.Str("name") == null || os.Str("name") == "windows")
                    && (os.Str("arch") == null || os.Str("arch") == (Environment.Is64BitOperatingSystem ? "x64" : "x86"));
                if (matches) allowed = rule.Str("action") == "allow";
            }
            return allowed;
        }

        static void Extract(string jar, string target, string[] excludes)
        {
            using (var archive = ZipFile.OpenRead(jar))
            {
                foreach (var entry in archive.Entries)
                {
                    if (entry.FullName.EndsWith("/") || excludes.Any(prefix => entry.FullName.StartsWith(prefix, StringComparison.Ordinal))) continue;
                    string file = Path.GetFullPath(Path.Combine(target, entry.FullName.Replace('/', Path.DirectorySeparatorChar)));
                    if (!file.StartsWith(Path.GetFullPath(target) + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase)) continue;
                    if (File.Exists(file) && SameContent(entry, file)) continue;
                    Directory.CreateDirectory(Path.GetDirectoryName(file));
                    try
                    {
                        entry.ExtractToFile(file, true);
                    }
                    catch (IOException) when (File.Exists(file))
                    {
                        // A running game keeps its natives loaded; they are replaced on a later start.
                        Log.Info(entry.Name + " ist in Benutzung und bleibt vorerst unverändert.");
                    }
                }
            }
        }

        static bool SameContent(ZipArchiveEntry entry, string file)
        {
            if (new FileInfo(file).Length != entry.Length) return false;
            using (var expected = entry.Open())
            using (var actual = File.OpenRead(file))
            {
                var a = new byte[81920];
                var b = new byte[81920];
                while (true)
                {
                    int read = ReadFully(expected, a);
                    if (read != ReadFully(actual, b)) return false;
                    if (read == 0) return true;
                    for (int i = 0; i < read; i++)
                    {
                        if (a[i] != b[i]) return false;
                    }
                }
            }
        }

        static int ReadFully(Stream stream, byte[] buffer)
        {
            int total = 0;
            int read;
            while (total < buffer.Length && (read = stream.Read(buffer, total, buffer.Length - total)) > 0) total += read;
            return total;
        }

        /// <summary>
        /// True while a game started from <paramref name="root"/> runs, even one the launcher did not start (closed
        /// launcher, detached start): Windows keeps loaded DLLs locked against writing.
        /// </summary>
        public static bool NativesInUse(string root)
        {
            string dll = Path.Combine(root, "natives", "lwjgl64.dll");
            if (!File.Exists(dll)) return false;
            try
            {
                using (new FileStream(dll, FileMode.Open, FileAccess.ReadWrite, FileShare.ReadWrite | FileShare.Delete))
                {
                    return false;
                }
            }
            catch (IOException)
            {
                return true;
            }
            catch (UnauthorizedAccessException)
            {
                return false;
            }
        }

        public static async Task EnsureAssets(GameInstall install, Action<string, double> status, CancellationToken cancel)
        {
            status("Prüfe Assets ...", -1);
            var json = Json.ParseObject(File.ReadAllText(Path.Combine(Path.GetDirectoryName(install.Jar), Brand.JsonAsset)));
            var index = json.Obj("assetIndex");
            string indexFile = Path.Combine(install.AssetsDir, "indexes", install.AssetIndex + ".json");
            if (!File.Exists(indexFile) || !string.Equals(Net.FileHash(indexFile, "SHA1"), index.Str("sha1"), StringComparison.OrdinalIgnoreCase))
            {
                await Net.Download(index.Str("url"), indexFile, "SHA1", index.Str("sha1"), index.Long("size"), null, cancel).ConfigureAwait(false);
            }

            var objects = Json.ParseObject(File.ReadAllText(indexFile)).Obj("objects") ?? new Dictionary<string, object>();
            string shared = Path.Combine(Brand.MinecraftDir, "assets", "objects");
            var missing = new List<KeyValuePair<string, long>>();
            foreach (var item in objects.Values.OfType<Dictionary<string, object>>().Select(o => new KeyValuePair<string, long>(o.Str("hash"), o.Long("size"))).Distinct())
            {
                if (item.Key == null || item.Key.Length < 2) continue;
                string file = ObjectPath(install.AssetsDir, item.Key);
                if (File.Exists(file) && new FileInfo(file).Length == item.Value) continue;
                // Reuse what the official launcher already downloaded.
                string copy = Path.Combine(shared, item.Key.Substring(0, 2), item.Key);
                if (File.Exists(copy) && new FileInfo(copy).Length == item.Value)
                {
                    try
                    {
                        Directory.CreateDirectory(Path.GetDirectoryName(file));
                        File.Copy(copy, file + ".part", true);
                        if (string.Equals(Net.FileHash(file + ".part", "SHA1"), item.Key, StringComparison.OrdinalIgnoreCase))
                        {
                            if (File.Exists(file)) File.Delete(file);
                            File.Move(file + ".part", file);
                            continue;
                        }
                        Net.TryDelete(file + ".part");
                    }
                    catch (IOException)
                    {
                        Net.TryDelete(file + ".part");
                    }
                }
                missing.Add(item);
            }
            if (missing.Count == 0) return;

            long total = missing.Sum(item => item.Value);
            long done = 0;
            int finished = 0;
            Log.Info("Lade " + missing.Count + " Assets (" + JavaRuntime.Mb(total) + ") ...");
            using (var gate = new SemaphoreSlim(8))
            {
                var tasks = missing.Select(async item =>
                {
                    await gate.WaitAsync(cancel).ConfigureAwait(false);
                    try
                    {
                        string url = "https://resources.download.minecraft.net/" + item.Key.Substring(0, 2) + "/" + item.Key;
                        await Net.Download(url, ObjectPath(install.AssetsDir, item.Key), "SHA1", item.Key, item.Value, delta =>
                        {
                            long now = Interlocked.Add(ref done, delta);
                            status("Lade Assets ... " + JavaRuntime.Mb(now) + " / " + JavaRuntime.Mb(total), total > 0 ? (double)now / total : -1);
                        }, cancel).ConfigureAwait(false);
                        Interlocked.Increment(ref finished);
                    }
                    finally
                    {
                        gate.Release();
                    }
                }).ToList();
                await Task.WhenAll(tasks).ConfigureAwait(false);
            }
            Log.Info(finished + " Assets geladen.");
        }

        static string ObjectPath(string assetsDir, string hash)
        {
            return Path.Combine(assetsDir, "objects", hash.Substring(0, 2), hash);
        }
    }
}
