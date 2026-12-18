using System;
using System.Drawing;
using System.Threading;
using System.Windows.Forms;

namespace OpenAugi
{
    /// <summary>Microsoft device-code login through the client's own MinecraftAuth flow.</summary>
    sealed class LoginDialog : Form
    {
        readonly Accounts accounts;
        readonly string java;
        readonly string jar;
        readonly CancellationTokenSource cancel = new CancellationTokenSource();
        readonly Label code = Ui.Label("········", new Font("Consolas", 26f, FontStyle.Bold), Ui.Text);
        readonly Label status = Ui.Label("Fordere einen Code bei Microsoft an ...", Ui.Body, Ui.Muted);
        readonly ProgressLine progress = new ProgressLine { Value = -1 };
        readonly FlatButton copy = new FlatButton { Kind = ButtonKind.Primary, Text = "Code kopieren und Browser öffnen", Size = new Size(280, 40), Enabled = false };
        readonly FlatButton abort = new FlatButton { Text = "Abbrechen", Size = new Size(120, 40), DialogResult = DialogResult.Cancel };
        string userCode;
        string link;

        public Account Result { get; private set; }

        public LoginDialog(Accounts accounts, string java, string jar)
        {
            this.accounts = accounts;
            this.java = java;
            this.jar = jar;
            Text = "Microsoft-Konto hinzufügen";
            Ui.Style(this, new Size(520, 360));
            FormBorderStyle = FormBorderStyle.FixedDialog;
            MaximizeBox = false;
            MinimizeBox = false;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.CenterParent;
            CancelButton = abort;

            var title = Ui.Label("Mit Microsoft anmelden", Ui.Heading, Ui.Text);
            title.Location = new Point(28, 24);
            var steps = Ui.Label("1. Im Browser öffnet sich microsoft.com/link.\n2. Den Code eingeben und mit dem Konto anmelden, das Minecraft besitzt.\n"
                + "3. Danach erscheint das Konto hier und im Alt-Manager im Spiel.", Ui.Body, Ui.Muted);
            steps.Location = new Point(30, 68);
            var box = new Card { Location = new Point(28, 140), Size = new Size(464, 74) };
            code.AutoSize = false;
            code.Dock = DockStyle.Fill;
            code.TextAlign = ContentAlignment.MiddleCenter;
            code.BackColor = Ui.Surface;
            box.Padding = new Padding(8);
            box.Controls.Add(code);
            status.Location = new Point(28, 230);
            progress.Location = new Point(28, 256);
            progress.Width = 464;
            copy.Location = new Point(28, 290);
            abort.Location = new Point(520 - 28 - abort.Width, 290);
            copy.Click += (s, e) => OpenBrowser();
            Controls.AddRange(new Control[] { title, steps, box, status, progress, copy, abort });
        }

        protected override async void OnShown(EventArgs e)
        {
            base.OnShown(e);
            try
            {
                Result = await accounts.Login(java, jar, (user, uri, direct) =>
                {
                    try
                    {
                        BeginInvoke(new Action(() => ShowCode(user, direct ?? uri)));
                    }
                    catch (InvalidOperationException)
                    {
                        // The dialog was closed in the meantime.
                    }
                }, cancel.Token);
                DialogResult = DialogResult.OK;
            }
            catch (OperationCanceledException)
            {
            }
            catch (BridgeException error)
            {
                Log.Info("Microsoft-Anmeldung fehlgeschlagen (" + error.Code + "): " + error.Message);
                ShowError(error.Code == "auth_failed" && error.Message.IndexOf("expired", StringComparison.OrdinalIgnoreCase) >= 0
                    ? "Der Code ist abgelaufen. Schließe das Fenster und versuche es erneut."
                    : "Anmeldung fehlgeschlagen: " + error.Message);
            }
            catch (Exception error)
            {
                Log.Error("Microsoft-Anmeldung fehlgeschlagen", error);
                ShowError("Anmeldung fehlgeschlagen: " + Log.Describe(error));
            }
        }

        void ShowCode(string user, string url)
        {
            if (IsDisposed) return;
            userCode = user;
            link = url;
            code.Text = user;
            status.Text = "Warte auf die Anmeldung im Browser ...";
            copy.Enabled = true;
            OpenBrowser();
        }

        void OpenBrowser()
        {
            if (userCode == null) return;
            try
            {
                Clipboard.SetText(userCode);
            }
            catch (Exception)
            {
                // The code is still shown in the window.
            }
            Shell.Open(link);
        }

        void ShowError(string message)
        {
            if (IsDisposed) return;
            status.ForeColor = Ui.Danger;
            status.MaximumSize = new Size(464, 0);
            status.Text = message;
            progress.Value = 0;
            copy.Enabled = false;
            abort.Text = "Schließen";
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            cancel.Cancel();
            base.OnFormClosing(e);
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing) cancel.Dispose();
            base.Dispose(disposing);
        }
    }
}
