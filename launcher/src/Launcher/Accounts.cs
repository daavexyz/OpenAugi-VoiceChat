using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace OpenAugi
{
    sealed class Account
    {
        public string Name;
        public string Type;
        public bool LoggedIn;

        public bool Supported
        {
            get { return Accounts.MicrosoftTypes.Contains(Type); }
        }

        public string TypeLabel
        {
            get
            {
                switch (Type)
                {
                    case "MICROSOFT_DEVICE_CODE": return "Microsoft · Gerätecode";
                    case "MICROSOFT_EXTERNAL_BROWSER": return "Microsoft · Browser";
                    case "MICROSOFT_CREDENTIALS": return "Microsoft · E-Mail";
                    case "MICROSOFT_ACCESS_TOKEN": return "Microsoft · Access Token";
                    default: return Type;
                }
            }
        }
    }

    sealed class Session
    {
        public string Name;
        public string Uuid;
        public string AccessToken;
    }

    sealed class BridgeException : Exception
    {
        public readonly string Code;

        public BridgeException(string code, string message) : base(message)
        {
            Code = code;
        }
    }

    /// <summary>
    /// The account list is the in-game alt manager's file (augustus\settings\Accounts.json). Reading it needs no Java;
    /// logins, refreshes and removals go through the client's own code (net.augustus.launcher.LauncherBridge).
    /// </summary>
    sealed class Accounts
    {
        public static readonly HashSet<string> MicrosoftTypes = new HashSet<string>
        {
            "MICROSOFT_DEVICE_CODE", "MICROSOFT_EXTERNAL_BROWSER", "MICROSOFT_CREDENTIALS", "MICROSOFT_ACCESS_TOKEN",
        };

        readonly string gameDir;

        public Accounts(string gameDir)
        {
            this.gameDir = gameDir;
        }

        public string FilePath
        {
            get { return Path.Combine(gameDir, "augustus", "settings", "Accounts.json"); }
        }

        public List<Account> List()
        {
            var result = new List<Account>();
            if (!File.Exists(FilePath)) return result;
            string text = File.ReadAllText(FilePath, Encoding.UTF8);
            if (string.IsNullOrWhiteSpace(text)) return result;
            foreach (var entry in Json.ParseArray(text).OfType<Dictionary<string, object>>())
            {
                result.Add(new Account { Name = entry.Str("Name") ?? "", Type = entry.Str("Type") ?? "", LoggedIn = entry.Bool("LoggedIn") });
            }
            return result;
        }

        /// <summary>Starts the device-code login; <paramref name="onCode"/> receives (userCode, verificationUri, directUri).</summary>
        public async Task<Account> Login(string java, string jar, Action<string, string, string> onCode, CancellationToken cancel)
        {
            var result = await Run(java, jar, new[] { "login" }, e =>
            {
                if (e.Str("event") == "code") onCode(e.Str("userCode"), e.Str("verificationUri"), e.Str("directUri"));
            }, cancel).ConfigureAwait(false);
            return new Account { Name = result.Str("name"), Type = result.Str("type") };
        }

        public async Task<Session> Session(string java, string jar, Account account, CancellationToken cancel)
        {
            var result = await Run(java, jar, new[] { "session", "--name", account.Name, "--type", account.Type }, null, cancel).ConfigureAwait(false);
            var session = new Session { Name = result.Str("name"), Uuid = result.Str("uuid"), AccessToken = result.Str("accessToken") };
            if (string.IsNullOrEmpty(session.Name) || string.IsNullOrEmpty(session.Uuid) || string.IsNullOrEmpty(session.AccessToken))
            {
                throw new BridgeException("internal", "Die Anmeldung hat keine Sitzung geliefert.");
            }
            return session;
        }

        public Task Remove(string java, string jar, Account account, CancellationToken cancel)
        {
            return Run(java, jar, new[] { "remove", "--name", account.Name, "--type", account.Type }, null, cancel);
        }

        async Task<Dictionary<string, object>> Run(string java, string jar, string[] command, Action<Dictionary<string, object>> onEvent,
            CancellationToken cancel)
        {
            var args = new List<string> { "-Xmx256m", "-cp", Shell.ForJava(jar, gameDir), "net.augustus.launcher.LauncherBridge" };
            args.AddRange(command);
            args.Add("--gameDir");
            args.Add(Shell.ForJava(gameDir, gameDir));
            Directory.CreateDirectory(gameDir);
            var start = new ProcessStartInfo(Shell.ForJava(java), Shell.Join(args))
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                RedirectStandardInput = true,
                StandardOutputEncoding = Encoding.UTF8,
                StandardErrorEncoding = Encoding.UTF8,
                WorkingDirectory = gameDir,
            };
            Dictionary<string, object> last = null;
            Dictionary<string, object> error = null;
            var exited = new TaskCompletionSource<int>(TaskCreationOptions.RunContinuationsAsynchronously);
            using (var process = new Process { StartInfo = start, EnableRaisingEvents = true })
            {
                process.OutputDataReceived += (sender, line) =>
                {
                    if (string.IsNullOrWhiteSpace(line.Data)) return;
                    Dictionary<string, object> message;
                    try
                    {
                        message = Json.ParseObject(line.Data);
                    }
                    catch (Exception)
                    {
                        Log.Info("[bridge] " + line.Data);
                        return;
                    }
                    if (message.Str("event") == "error") error = message;
                    else last = message;
                    if (onEvent == null) return;
                    try
                    {
                        onEvent(message);
                    }
                    catch (Exception failure)
                    {
                        Log.Error("Fehler bei der Anmeldung", failure);
                    }
                };
                process.ErrorDataReceived += (sender, line) =>
                {
                    if (!string.IsNullOrWhiteSpace(line.Data)) Log.Detail("[bridge] " + line.Data);
                };
                process.Exited += (sender, args2) => exited.TrySetResult(0);
                process.Start();
                process.StandardInput.Close();
                process.BeginOutputReadLine();
                process.BeginErrorReadLine();
                using (cancel.Register(() =>
                {
                    try
                    {
                        if (!process.HasExited) process.Kill();
                    }
                    catch (Exception)
                    {
                    }
                }))
                {
                    await exited.Task.ConfigureAwait(false);
                }
                // Exited can fire before the last redirected line was delivered.
                process.WaitForExit();
                cancel.ThrowIfCancellationRequested();
                if (error != null) throw new BridgeException(error.Str("code"), error.Str("message"));
                if (process.ExitCode != 0 || last == null)
                {
                    throw new BridgeException("internal", "Der Login-Helfer wurde unerwartet beendet (Code " + process.ExitCode + ").");
                }
                return last;
            }
        }
    }
}
