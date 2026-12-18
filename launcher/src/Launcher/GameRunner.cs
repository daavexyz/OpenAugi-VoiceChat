using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;

namespace OpenAugi
{
    /// <summary>Builds the JVM command line and starts the game.</summary>
    static class GameRunner
    {
        public static Process Start(GameInstall install, Settings settings, Session session, string java8, string java25, bool detached,
            string outputLog)
        {
            var args = new List<string>
            {
                "-Xmx" + settings.MemoryMb + "M",
                "-XX:+UnlockExperimentalVMOptions",
                "-XX:+UseG1GC",
                "-XX:G1NewSizePercent=20",
                "-XX:G1ReservePercent=20",
                "-XX:MaxGCPauseMillis=50",
                "-XX:G1HeapRegionSize=32M",
                // Same switch the official launcher passes: Intel drivers pick their faster game profile.
                "-XX:HeapDumpPath=MojangTricksIntelDriversForPerformance_javaw.exe_minecraft.exe.heapdump",
                "-Djava.library.path=" + Shell.ForJava(install.NativesDir, install.Root),
                "-Dminecraft.launcher.brand=openaugi-launcher",
                "-Dminecraft.launcher.version=" + Brand.LauncherVersion,
                // The launcher installs updates itself before every start.
                "-Dopenaugi.autoUpdate=false",
            };
            args.AddRange(Shell.Split(settings.JvmArgs));
            args.Add("-cp");
            args.Add(string.Join(";", install.Classpath.Select(entry => Shell.ForJava(entry, install.Root))));
            args.Add(install.MainClass);
            var values = new Dictionary<string, string>
            {
                { "auth_player_name", session.Name },
                { "version_name", Brand.VersionId },
                { "game_directory", Shell.ForJava(install.Root, install.Root) },
                { "assets_root", Shell.ForJava(install.AssetsDir, install.Root) },
                { "assets_index_name", install.AssetIndex },
                { "auth_uuid", session.Uuid },
                { "auth_access_token", session.AccessToken },
                { "auth_session", "token:" + session.AccessToken + ":" + session.Uuid },
                { "user_properties", "{}" },
                { "user_type", "msa" },
                { "version_type", "release" },
            };
            foreach (string part in install.Arguments.Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries))
            {
                string value = part;
                foreach (var pair in values) value = value.Replace("${" + pair.Key + "}", pair.Value);
                args.Add(value);
            }

            string javaExe = detached ? Path.Combine(Path.GetDirectoryName(java8), "javaw.exe") : java8;
            if (!File.Exists(javaExe)) javaExe = java8;
            javaExe = Shell.ForJava(javaExe);
            string commandLine = Shell.Join(args);
            Log.Info("Starte: " + Shell.Quote(javaExe) + " " + commandLine.Replace(session.AccessToken, "<token>"));

            var start = new ProcessStartInfo(javaExe, commandLine)
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                WorkingDirectory = install.Root,
                RedirectStandardOutput = !detached,
                RedirectStandardError = !detached,
            };
            start.EnvironmentVariables["OPENAUGI_JAVA25"] = Shell.ForJava(java25);
            var process = new Process { StartInfo = start, EnableRaisingEvents = true };
            if (!detached)
            {
                var writer = new StreamWriter(outputLog, false, new UTF8Encoding(false)) { AutoFlush = true };
                var gate = new object();
                DataReceivedEventHandler sink = (sender, line) =>
                {
                    if (line.Data == null) return;
                    lock (gate)
                    {
                        try
                        {
                            writer.WriteLine(line.Data.Replace(session.AccessToken, "<token>"));
                        }
                        catch (ObjectDisposedException)
                        {
                        }
                    }
                };
                process.OutputDataReceived += sink;
                process.ErrorDataReceived += sink;
                process.Exited += (sender, e) =>
                {
                    // Let the readers drain before the file closes.
                    try
                    {
                        process.WaitForExit();
                    }
                    catch (Exception)
                    {
                    }
                    lock (gate) writer.Dispose();
                };
            }
            process.Start();
            if (!detached)
            {
                process.BeginOutputReadLine();
                process.BeginErrorReadLine();
            }
            return process;
        }
    }
}
