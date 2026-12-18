using System;
using System.IO;

namespace OpenAugi
{
    /// <summary>Locations the setup writes to; shared by the setup and the uninstaller.</summary>
    static class Installed
    {
        public static string[] Shortcuts()
        {
            string name = Brand.LauncherName + ".lnk";
            return new[]
            {
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), name),
                Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), name),
            };
        }
    }
}
