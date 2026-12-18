using System;
using System.IO;
using System.Windows.Forms;

namespace OpenAugi
{
    static class Program
    {
        [STAThread]
        static void Main()
        {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Log.Open(Path.Combine(Path.GetTempPath(), "OpenAugi-Setup.log"));
            Application.ThreadException += (sender, e) =>
            {
                Log.Error("Unerwarteter Fehler", e.Exception);
                MessageBox.Show("Unerwarteter Fehler: " + Log.Describe(e.Exception) + "\n\nDetails stehen in " + Log.FilePath, "OpenAugi Setup",
                    MessageBoxButtons.OK, MessageBoxIcon.Error);
            };
            Application.Run(new SetupForm());
        }
    }
}
