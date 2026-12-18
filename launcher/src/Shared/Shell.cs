using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Runtime.InteropServices.ComTypes;
using System.Runtime.InteropServices;
using System.Text;

namespace OpenAugi
{
    static class Shell
    {
        public static void Open(string target)
        {
            try
            {
                Process.Start(new ProcessStartInfo(target) { UseShellExecute = true });
            }
            catch (Exception error)
            {
                Log.Error("Konnte " + target + " nicht öffnen", error);
            }
        }

        /// <summary>Quotes one argument so CommandLineToArgvW (and the JVM) read it back unchanged.</summary>
        public static string Quote(string arg)
        {
            if (arg.Length > 0 && arg.IndexOfAny(new[] { ' ', '\t', '\n', '\v', '"' }) < 0) return arg;
            var result = new StringBuilder("\"");
            int slashes = 0;
            foreach (char c in arg)
            {
                if (c == '\\')
                {
                    slashes++;
                    continue;
                }
                result.Append('\\', c == '"' ? slashes * 2 + 1 : slashes);
                slashes = 0;
                result.Append(c);
            }
            result.Append('\\', slashes * 2);
            return result.Append('"').ToString();
        }

        public static string Join(IEnumerable<string> args)
        {
            return string.Join(" ", args.Select(Quote));
        }

        /// <summary>
        /// A path Java 8 can read from its command line. Its launcher reads arguments and its own location in the ANSI
        /// code page, so a user name like "Łukasz" on a German Windows turns into "?ukasz". Such paths are passed
        /// relative to <paramref name="workingDir"/> (the process's working directory) or as 8.3 short names.
        /// </summary>
        public static string ForJava(string path, string workingDir = null)
        {
            if (FitsAnsi(path)) return path;
            if (workingDir != null)
            {
                string full = System.IO.Path.GetFullPath(path).TrimEnd('\\');
                string root = System.IO.Path.GetFullPath(workingDir).TrimEnd('\\');
                if (string.Equals(full, root, StringComparison.OrdinalIgnoreCase)) return ".";
                if (full.StartsWith(root + "\\", StringComparison.OrdinalIgnoreCase))
                {
                    string relative = full.Substring(root.Length + 1);
                    if (FitsAnsi(relative)) return relative;
                }
            }
            var buffer = new StringBuilder(1024);
            int length = GetShortPathNameW(path, buffer, buffer.Capacity);
            if (length > 0 && length < buffer.Capacity && FitsAnsi(buffer.ToString())) return buffer.ToString();
            Log.Info("Warnung: Java 8 kann den Pfad " + path + " nicht lesen (Sonderzeichen, keine 8.3-Kurznamen).");
            return path;
        }

        static bool FitsAnsi(string text)
        {
            var ansi = Encoding.Default;
            return ansi.GetString(ansi.GetBytes(text)) == text;
        }

        [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
        static extern int GetShortPathNameW(string longPath, StringBuilder shortPath, int bufferLength);

        /// <summary>Splits user-entered JVM arguments on spaces, honouring double quotes.</summary>
        public static List<string> Split(string text)
        {
            var parts = new List<string>();
            if (string.IsNullOrWhiteSpace(text)) return parts;
            var current = new StringBuilder();
            bool quoted = false;
            bool any = false;
            foreach (char c in text)
            {
                if (c == '"')
                {
                    quoted = !quoted;
                    any = true;
                }
                else if (char.IsWhiteSpace(c) && !quoted)
                {
                    if (any) parts.Add(current.ToString());
                    current.Clear();
                    any = false;
                }
                else
                {
                    current.Append(c);
                    any = true;
                }
            }
            if (any) parts.Add(current.ToString());
            return parts;
        }

        public static void CreateShortcut(string link, string target, string arguments, string description)
        {
            var shortcut = (IShellLinkW)new ShellLink();
            try
            {
                shortcut.SetPath(target);
                shortcut.SetArguments(arguments ?? "");
                shortcut.SetWorkingDirectory(System.IO.Path.GetDirectoryName(target));
                shortcut.SetDescription(description);
                shortcut.SetIconLocation(target, 0);
                ((IPersistFile)shortcut).Save(link, false);
            }
            finally
            {
                Marshal.ReleaseComObject(shortcut);
            }
        }

        [ComImport, Guid("00021401-0000-0000-C000-000000000046")]
        class ShellLink
        {
        }

        [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("000214F9-0000-0000-C000-000000000046")]
        interface IShellLinkW
        {
            void GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder file, int maxPath, IntPtr findData, int flags);
            void GetIDList(out IntPtr idList);
            void SetIDList(IntPtr idList);
            void GetDescription([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder name, int maxName);
            void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string name);
            void GetWorkingDirectory([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder dir, int maxPath);
            void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string dir);
            void GetArguments([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder args, int maxPath);
            void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string args);
            void GetHotkey(out short hotkey);
            void SetHotkey(short hotkey);
            void GetShowCmd(out int showCmd);
            void SetShowCmd(int showCmd);
            void GetIconLocation([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder iconPath, int maxIconPath, out int icon);
            void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string iconPath, int icon);
            void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string relativePath, int reserved);
            void Resolve(IntPtr hwnd, int flags);
            void SetPath([MarshalAs(UnmanagedType.LPWStr)] string file);
        }
    }
}
