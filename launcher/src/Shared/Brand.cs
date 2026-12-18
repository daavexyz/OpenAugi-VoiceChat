using System;
using System.IO;

namespace OpenAugi
{
    /// <summary>Names and locations shared by the launcher and the setup.</summary>
    static class Brand
    {
        public const string Repo = "daavexyz/OpenAugi-VoiceChat";
        public const string LauncherVersion = "1.0.0";
        public const string VersionId = "OpenAugi-1.8.9-VoiceChat";
        public const string ProfileName = "OpenAugi 1.8.9 VoiceChat";
        public const string ProfileKey = "openaugi_1_8_9_voicechat";
        public const string LauncherName = "OpenAugi Launcher";
        public const string LauncherExeName = "OpenAugi Launcher.exe";
        public const string LauncherAsset = "OpenAugi-Launcher.exe";
        public const string JarAsset = "OpenAugustus.jar";
        public const string JsonAsset = "OpenAugustus.json";
        public const string UninstallKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\OpenAugiLauncher";

        public static string AppData
        {
            get { return Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData); }
        }

        public static string LocalAppData
        {
            get { return Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData); }
        }

        /// <summary>The OpenAugi Launcher's game directory; launcher files live in its "launcher" folder.</summary>
        public static string LauncherRoot
        {
            get { return Path.Combine(AppData, ".openaugi"); }
        }

        public static string LauncherInstallDir
        {
            get { return Path.Combine(LocalAppData, "Programs", LauncherName); }
        }

        public static string MinecraftDir
        {
            get { return Path.Combine(AppData, ".minecraft"); }
        }

        public static string PrismDir
        {
            get { return Path.Combine(AppData, "PrismLauncher"); }
        }

        /// <summary>The Augustus folder of an ElectricLauncher install; its parent is that game directory.</summary>
        public static string ElectricAugustusDir
        {
            get { return Path.Combine(AppData, "ElectricLauncher", "data", "data", "augustus", "augustus"); }
        }
    }
}
