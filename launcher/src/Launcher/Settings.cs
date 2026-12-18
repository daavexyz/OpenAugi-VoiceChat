using System;
using System.IO;
using System.Runtime.InteropServices;
using System.Web.Script.Serialization;

namespace OpenAugi
{
    /// <summary>Launcher preferences in &lt;game dir&gt;\launcher\settings.json.</summary>
    sealed class Settings
    {
        public int MemoryMb;
        public string JvmArgs = "";
        public bool CloseOnStart;
        public string AccountName;
        public string AccountType;
        public string ClientTag;
        public bool ImportOffered;

        [ScriptIgnore]
        public string FilePath;

        public static Settings Load(string file)
        {
            Settings settings = null;
            try
            {
                if (File.Exists(file)) settings = new JavaScriptSerializer().Deserialize<Settings>(File.ReadAllText(file));
            }
            catch (Exception error)
            {
                Log.Error("Einstellungen konnten nicht gelesen werden", error);
            }
            settings = settings ?? new Settings();
            settings.FilePath = file;
            if (settings.MemoryMb < 1024) settings.MemoryMb = DefaultMemory();
            return settings;
        }

        public void Save()
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(FilePath));
                File.WriteAllText(FilePath + ".tmp", new JavaScriptSerializer().Serialize(this));
                if (File.Exists(FilePath)) File.Replace(FilePath + ".tmp", FilePath, null);
                else File.Move(FilePath + ".tmp", FilePath);
            }
            catch (Exception error)
            {
                Log.Error("Einstellungen konnten nicht gespeichert werden", error);
            }
        }

        [StructLayout(LayoutKind.Sequential)]
        sealed class MemoryStatus
        {
            public uint Length = (uint)Marshal.SizeOf(typeof(MemoryStatus));
            public uint Load;
            public ulong TotalPhys;
            public ulong AvailPhys;
            public ulong TotalPageFile;
            public ulong AvailPageFile;
            public ulong TotalVirtual;
            public ulong AvailVirtual;
            public ulong AvailExtendedVirtual;
        }

        [DllImport("kernel32.dll", SetLastError = true)]
        static extern bool GlobalMemoryStatusEx([In, Out] MemoryStatus buffer);

        public static ulong TotalMemoryMb()
        {
            try
            {
                var status = new MemoryStatus();
                return GlobalMemoryStatusEx(status) ? status.TotalPhys / 1048576 : 0;
            }
            catch (Exception)
            {
                return 0;
            }
        }

        static int DefaultMemory()
        {
            ulong total = TotalMemoryMb();
            return total >= 15000 ? 4096 : total >= 7500 ? 3072 : 2048;
        }
    }
}
