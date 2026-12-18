using System;
using System.IO;
using System.Text.RegularExpressions;

namespace OpenAugi
{
    /// <summary>Timestamped log file plus a live feed for the window. Token-like strings never reach either.</summary>
    static class Log
    {
        const long MaxBytes = 1024 * 1024;
        static readonly object Gate = new object();
        static readonly Regex Secrets = new Regex(
            @"eyJ[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]*|\bM\.[A-Za-z0-9_.\-!*$]{20,}|\bEw[A-Za-z0-9+/=]{40,}|[A-Za-z0-9+/_\-]{80,}",
            RegexOptions.Compiled);
        static string path;

        public static event Action<string> Line;

        public static string FilePath
        {
            get { return path; }
        }

        public static void Open(string file)
        {
            lock (Gate)
            {
                try
                {
                    Directory.CreateDirectory(Path.GetDirectoryName(file));
                    var info = new FileInfo(file);
                    if (info.Exists && info.Length > MaxBytes) info.Delete();
                    path = file;
                }
                catch (Exception)
                {
                    path = null;
                }
            }
        }

        public static string Redact(string text)
        {
            return text == null ? null : Secrets.Replace(text, "<redacted>");
        }

        public static void Info(string message)
        {
            string line = "[" + DateTime.Now.ToString("HH:mm:ss") + "] " + Redact(message);
            lock (Gate)
            {
                if (path != null)
                {
                    try
                    {
                        File.AppendAllText(path, line + Environment.NewLine);
                    }
                    catch (Exception)
                    {
                        // Logging must never break an install or a launch.
                    }
                }
            }
            var handler = Line;
            if (handler != null) handler(line);
        }

        /// <summary>Detail for the log file only, e.g. stack traces of helper processes.</summary>
        public static void Detail(string message)
        {
            lock (Gate)
            {
                if (path == null) return;
                try
                {
                    File.AppendAllText(path, "[" + DateTime.Now.ToString("HH:mm:ss") + "] " + Redact(message) + Environment.NewLine);
                }
                catch (Exception)
                {
                }
            }
        }

        public static void Error(string message, Exception error)
        {
            Info(message + ": " + Describe(error));
            lock (Gate)
            {
                if (path == null) return;
                try
                {
                    File.AppendAllText(path, Redact(error.ToString()) + Environment.NewLine);
                }
                catch (Exception)
                {
                }
            }
        }

        public static string Describe(Exception error)
        {
            while (error is AggregateException && error.InnerException != null) error = error.InnerException;
            return error.Message;
        }
    }
}
