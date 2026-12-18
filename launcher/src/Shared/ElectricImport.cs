using System;
using System.Collections.Generic;
using System.IO;

namespace OpenAugi
{
    /// <summary>
    /// Copies an ElectricLauncher Augustus install into another game directory: the whole "augustus" folder
    /// (configs, accounts, module settings, ...) and the Minecraft settings. Everything that would be replaced is
    /// moved into "openaugi-import-backup\&lt;time&gt;" first.
    /// </summary>
    static class ElectricImport
    {
        // The names the client reads: Augustus keeps its own options files apart from vanilla's options.txt.
        static readonly string[] SettingFiles = { "optionsEL.txt", "optionsofEL.txt", "optionsshaders.txt", "servers.dat" };
        static readonly string[] MergedFolders = { "resourcepacks", "shaderpacks" };

        /// <summary>The detected Augustus folder, or null when ElectricLauncher is not installed.</summary>
        public static string Detect()
        {
            return IsAugustusFolder(Brand.ElectricAugustusDir) ? Brand.ElectricAugustusDir : null;
        }

        /// <summary>Accepts the Augustus folder itself or the game folder that contains it.</summary>
        public static string Normalize(string folder)
        {
            if (string.IsNullOrWhiteSpace(folder)) return null;
            folder = Path.GetFullPath(folder.Trim()).TrimEnd(Path.DirectorySeparatorChar);
            if (IsAugustusFolder(folder)) return folder;
            string nested = Path.Combine(folder, "augustus");
            return IsAugustusFolder(nested) ? nested : null;
        }

        static bool IsAugustusFolder(string folder)
        {
            return Directory.Exists(Path.Combine(folder, "settings")) || Directory.Exists(Path.Combine(folder, "configs"));
        }

        public static void Run(string augustusDir, string targetGameDir, bool clientData, bool minecraftSettings, Action<string> report)
        {
            augustusDir = Normalize(augustusDir);
            if (augustusDir == null) throw new DirectoryNotFoundException("Im gewählten Ordner gibt es keine Augustus-Daten (settings oder configs).");
            targetGameDir = Path.GetFullPath(targetGameDir).TrimEnd(Path.DirectorySeparatorChar);
            if (SamePath(Path.GetDirectoryName(augustusDir), targetGameDir))
            {
                throw new InvalidOperationException("Quelle und Ziel sind derselbe Ordner.");
            }
            string sourceGame = SettingsFolder(augustusDir);
            Directory.CreateDirectory(targetGameDir);
            string backup = Path.Combine(targetGameDir, "openaugi-import-backup", DateTime.Now.ToString("yyyy-MM-dd_HH-mm-ss"));
            var copied = new List<string>();

            if (clientData)
            {
                string target = Path.Combine(targetGameDir, "augustus");
                if (Directory.Exists(target) && Directory.GetFileSystemEntries(target).Length > 0)
                {
                    Directory.CreateDirectory(backup);
                    try
                    {
                        Directory.Move(target, Path.Combine(backup, "augustus"));
                    }
                    catch (IOException error)
                    {
                        throw new IOException("Der Ordner " + target + " ist gesperrt. Bitte Minecraft schließen und erneut versuchen.", error);
                    }
                    report("Alte OpenAugi-Daten gesichert: " + backup);
                }
                int files = CopyTree(augustusDir, target, report);
                copied.Add("augustus (" + files + " Dateien)");
            }

            if (minecraftSettings && SamePath(sourceGame, targetGameDir))
            {
                report("Die Minecraft-Einstellungen liegen schon im Zielordner: " + targetGameDir);
            }
            else if (minecraftSettings)
            {
                report("Minecraft-Einstellungen aus " + sourceGame);
                foreach (string name in SettingFiles)
                {
                    string source = Path.Combine(sourceGame, name);
                    if (!File.Exists(source)) continue;
                    string target = Path.Combine(targetGameDir, name);
                    if (File.Exists(target))
                    {
                        Directory.CreateDirectory(backup);
                        File.Copy(target, Path.Combine(backup, name), true);
                    }
                    File.Copy(source, target, true);
                    copied.Add(name);
                }
                foreach (string name in MergedFolders)
                {
                    string source = Path.Combine(sourceGame, name);
                    if (!Directory.Exists(source)) continue;
                    int files = CopyTree(source, Path.Combine(targetGameDir, name), report);
                    if (files > 0) copied.Add(name + " (" + files + " Dateien)");
                }
            }

            report(copied.Count == 0 ? "Nichts zu übernehmen gefunden." : "Übernommen: " + string.Join(", ", copied));
        }

        /// <summary>
        /// Where the Minecraft settings for an Augustus folder live: next to it (OpenAugi, Prism) or, for
        /// ElectricLauncher, in the ".minecraft" folder beside the ElectricLauncher folder, which it uses as game directory.
        /// </summary>
        static string SettingsFolder(string augustusDir)
        {
            string parent = Path.GetDirectoryName(augustusDir);
            if (HasSettings(parent)) return parent;
            for (var dir = new DirectoryInfo(augustusDir); dir.Parent != null; dir = dir.Parent)
            {
                if (!string.Equals(dir.Name, "ElectricLauncher", StringComparison.OrdinalIgnoreCase)) continue;
                string minecraft = Path.Combine(dir.Parent.FullName, ".minecraft");
                if (HasSettings(minecraft)) return minecraft;
                break;
            }
            return parent;
        }

        static bool HasSettings(string folder)
        {
            foreach (string name in SettingFiles)
            {
                if (File.Exists(Path.Combine(folder, name))) return true;
            }
            return false;
        }

        static bool SamePath(string a, string b)
        {
            return string.Equals(Path.GetFullPath(a).TrimEnd(Path.DirectorySeparatorChar), Path.GetFullPath(b).TrimEnd(Path.DirectorySeparatorChar),
                StringComparison.OrdinalIgnoreCase);
        }

        static int CopyTree(string source, string target, Action<string> report)
        {
            int count = 0;
            var pending = new Stack<string>();
            pending.Push(source);
            while (pending.Count > 0)
            {
                string dir = pending.Pop();
                string destination = Path.Combine(target, dir.Substring(source.Length).TrimStart(Path.DirectorySeparatorChar));
                Directory.CreateDirectory(destination);
                foreach (string sub in Directory.GetDirectories(dir))
                {
                    // Skip junctions and symlinks so a loop or a link out of the folder is never followed.
                    if ((File.GetAttributes(sub) & FileAttributes.ReparsePoint) == 0) pending.Push(sub);
                }
                foreach (string file in Directory.GetFiles(dir))
                {
                    File.Copy(file, Path.Combine(destination, Path.GetFileName(file)), true);
                    if (++count % 200 == 0) report(count + " Dateien kopiert ...");
                }
            }
            return count;
        }
    }
}
