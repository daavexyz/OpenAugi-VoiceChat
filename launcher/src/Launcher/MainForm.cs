using System;
using System.Collections.Concurrent;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace OpenAugi
{
    sealed class Prepared
    {
        public string Java8;
        public string Java25;
        public GameInstall Game;
    }

    sealed class MainForm : Form
    {
        readonly string root = Brand.LauncherRoot;
        readonly Settings settings;
        readonly Accounts accounts;
        readonly CancellationTokenSource closing = new CancellationTokenSource();
        readonly ConcurrentDictionary<string, Image> avatars = new ConcurrentDictionary<string, Image>(StringComparer.OrdinalIgnoreCase);
        readonly Stopwatch statusClock = Stopwatch.StartNew();
        Task<Prepared> preparing;
        Process game;
        bool busy;
        long lastStatus = -1000;
        int hiddenAccounts;

        readonly NavButton navPlay = new NavButton { Text = "Spielen" };
        readonly NavButton navAccounts = new NavButton { Text = "Accounts" };
        readonly NavButton navSettings = new NavButton { Text = "Einstellungen" };
        readonly Panel pagePlay = new Panel { Dock = DockStyle.Fill };
        readonly Panel pageAccounts = new Panel { Dock = DockStyle.Fill, Visible = false };
        readonly Panel pageSettings = new Panel { Dock = DockStyle.Fill, Visible = false };

        readonly FlatButton play = new FlatButton { Kind = ButtonKind.Primary, Text = "SPIELEN", Size = new Size(220, 56), Radius = 10 };
        readonly Label version = Ui.Label("Version wird geprüft ...", Ui.Body, Ui.Muted);
        readonly Label accountLine = Ui.Label("Kein Konto gewählt", Ui.Body, Ui.Text);
        readonly Label status = Ui.Label("", Ui.Body, Ui.Muted);
        readonly ProgressLine progress = new ProgressLine();
        readonly TextBox logBox = new TextBox
        {
            Multiline = true, ReadOnly = true, BorderStyle = BorderStyle.None, ScrollBars = ScrollBars.Vertical,
            BackColor = Ui.Surface, ForeColor = Ui.Muted, Font = Ui.Mono, Dock = DockStyle.Fill, WordWrap = true,
        };
        readonly Label chipName = Ui.Label("Kein Konto", Ui.Strong, Ui.Text);
        readonly Label chipType = Ui.Label("Accounts öffnen", Ui.Small, Ui.Muted);
        readonly Panel chipAvatar = new Panel { Size = new Size(36, 36) };

        readonly ListBox accountList = new ListBox
        {
            Dock = DockStyle.Fill, BorderStyle = BorderStyle.None, BackColor = Ui.Surface, ForeColor = Ui.Text,
            DrawMode = DrawMode.OwnerDrawFixed, ItemHeight = 58, IntegralHeight = false,
        };
        readonly FlatButton addAccount = new FlatButton { Kind = ButtonKind.Primary, Text = "Microsoft-Konto hinzufügen", Size = new Size(240, 40) };
        readonly FlatButton useAccount = new FlatButton { Text = "Zum Spielen nutzen", Size = new Size(180, 40) };
        readonly FlatButton removeAccount = new FlatButton { Kind = ButtonKind.Danger, Text = "Entfernen", Size = new Size(120, 40) };
        readonly Label accountsNote = Ui.Label("", Ui.Small, Ui.Faint);

        readonly List<FlatButton> memoryChips = new List<FlatButton>();
        readonly Field jvmArgs = new Field();
        readonly Toggle closeOnStart = new Toggle { Text = "Launcher nach dem Spielstart schließen", Width = 420 };

        const int PageWidth = 960 - 232 - 72;
        const int PageHeight = 600 - 60;

        public MainForm()
        {
            settings = Settings.Load(Path.Combine(root, "launcher", "settings.json"));
            accounts = new Accounts(root);
            Text = Brand.LauncherName;
            Ui.Style(this, new Size(960, 600));
            MinimumSize = new Size(860, 560);
            BuildSidebar();
            var content = new Panel { Dock = DockStyle.Fill, Padding = new Padding(36, 30, 36, 30), BackColor = Ui.Window };
            Controls.Add(content);
            content.BringToFront();
            // Anchored children keep their distance to the edges, so every page gets its final size before it is filled.
            foreach (var page in new[] { pagePlay, pageAccounts, pageSettings }) page.Size = new Size(PageWidth, PageHeight);
            BuildPlayPage();
            BuildAccountsPage();
            BuildSettingsPage();
            content.Controls.Add(pageSettings);
            content.Controls.Add(pageAccounts);
            content.Controls.Add(pagePlay);
            ShowPage(navPlay);
            Ui.DarkScrollbars(logBox);
            Ui.DarkScrollbars(accountList);
            Log.Line += AppendLog;
        }

        // ---------------------------------------------------------------- layout

        void BuildSidebar()
        {
            var side = new Panel { Size = new Size(232, 600), BackColor = Ui.Sidebar };
            var logo = new PictureBox { Image = Ui.LoadImage("OpenAugi.logo.png"), SizeMode = PictureBoxSizeMode.Zoom, Size = new Size(40, 40), Location = new Point(24, 26) };
            var name = Ui.Label("OpenAugi", Ui.Font(15f, true), Ui.Text);
            name.Location = new Point(72, 24);
            var sub = Ui.Label("1.8.9 · VoiceChat", Ui.Small, Ui.Muted);
            sub.Location = new Point(74, 52);
            navPlay.Location = new Point(24, 108);
            navAccounts.Location = new Point(24, 152);
            navSettings.Location = new Point(24, 196);
            navPlay.Click += (s, e) => ShowPage(navPlay);
            navAccounts.Click += (s, e) => ShowPage(navAccounts);
            navSettings.Click += (s, e) => ShowPage(navSettings);

            var chip = new Panel { Size = new Size(200, 56), Location = new Point(16, 600 - 112), Anchor = AnchorStyles.Bottom | AnchorStyles.Left, Cursor = Cursors.Hand };
            chip.Paint += (s, e) =>
            {
                e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
                Ui.FillRounded(e.Graphics, Ui.Surface, new RectangleF(0.5f, 0.5f, chip.Width - 1, chip.Height - 1), 10);
            };
            chip.BackColor = Ui.Sidebar;
            chipAvatar.Location = new Point(10, 10);
            chipAvatar.BackColor = Ui.Surface;
            chipAvatar.Paint += (s, e) => DrawAvatar(e.Graphics, new Rectangle(0, 0, 36, 36), CurrentAccount() != null ? CurrentAccount().Name : null, Ui.Surface);
            chipName.Location = new Point(54, 10);
            chipName.MaximumSize = new Size(140, 0);
            chipName.AutoEllipsis = true;
            chipType.Location = new Point(54, 29);
            chip.Controls.AddRange(new Control[] { chipAvatar, chipName, chipType });
            foreach (Control control in new Control[] { chip, chipAvatar, chipName, chipType }) control.Click += (s, e) => ShowPage(navAccounts);
            chipName.BackColor = chipType.BackColor = Ui.Surface;

            var footer = Ui.Label("Launcher " + Brand.LauncherVersion, Ui.Small, Ui.Faint);
            footer.Location = new Point(24, 600 - 40);
            footer.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
            side.Controls.AddRange(new Control[] { logo, name, sub, navPlay, navAccounts, navSettings, chip, footer });
            side.Dock = DockStyle.Left;
            Controls.Add(side);
        }

        static Label Title(Panel page, string title, string subtitle)
        {
            var heading = Ui.Label(title, Ui.Heading, Ui.Text);
            heading.Location = new Point(0, 0);
            var sub = Ui.Label(subtitle, Ui.Body, Ui.Muted);
            sub.Location = new Point(2, 40);
            page.Controls.Add(heading);
            page.Controls.Add(sub);
            return sub;
        }

        void BuildPlayPage()
        {
            Title(pagePlay, "Spielen", "Minecraft 1.8.9 mit OpenAugi, VoiceChat und Modern UI.");
            int width = PageWidth;
            var hero = new Card { Location = new Point(0, 82), Size = new Size(width, 196), Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
            var name = Ui.Label("OpenAugi", Ui.Font(22f, true), Ui.Text);
            name.Location = new Point(22, 18);
            version.Location = new Point(25, 62);
            accountLine.Location = new Point(25, 88);
            play.Location = new Point(width - 24 - play.Width, 24);
            play.Anchor = AnchorStyles.Top | AnchorStyles.Right;
            play.Font = Ui.Font(13f, true);
            play.Click += async (s, e) => await Play();
            status.Location = new Point(24, 134);
            status.AutoSize = false;
            status.AutoEllipsis = true;
            status.Size = new Size(width - 48, 22);
            status.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
            progress.Location = new Point(24, 164);
            progress.Width = width - 48;
            progress.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
            foreach (Control control in new Control[] { name, version, accountLine, status }) control.BackColor = Ui.Surface;
            progress.BackColor = Ui.Surface;
            hero.Controls.AddRange(new Control[] { name, version, accountLine, play, status, progress });

            var logTitle = Ui.Label("Verlauf", Ui.Strong, Ui.Text);
            logTitle.Location = new Point(2, 296);
            var logCard = new Card { Location = new Point(0, 324), Size = new Size(width, PageHeight - 324), Padding = new Padding(14, 12, 6, 12) };
            logCard.Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
            logCard.Controls.Add(logBox);
            pagePlay.Controls.AddRange(new Control[] { hero, logTitle, logCard });
        }

        void BuildAccountsPage()
        {
            Title(pageAccounts, "Accounts", "Dieselbe Liste wie im Alt-Manager im Spiel. Gestartet wird mit dem aktiven Microsoft-Konto.");
            int width = PageWidth;
            var card = new Card { Location = new Point(0, 82), Size = new Size(width, PageHeight - 82 - 64 - 28), Padding = new Padding(8) };
            card.Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
            card.Controls.Add(accountList);
            accountList.DrawItem += DrawAccount;
            accountList.DoubleClick += (s, e) => UseSelectedAccount();
            accountList.SelectedIndexChanged += (s, e) => UpdateAccountButtons();

            int y = PageHeight - 44;
            addAccount.Location = new Point(0, y);
            useAccount.Location = new Point(addAccount.Right + 10, y);
            removeAccount.Location = new Point(useAccount.Right + 10, y);
            foreach (Control control in new Control[] { addAccount, useAccount, removeAccount }) control.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
            accountsNote.AutoSize = false;
            accountsNote.AutoEllipsis = true;
            accountsNote.Location = new Point(2, card.Bottom + 6);
            accountsNote.Size = new Size(width - 4, 20);
            accountsNote.Anchor = AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right;
            addAccount.Click += async (s, e) => await AddAccount();
            useAccount.Click += (s, e) => UseSelectedAccount();
            removeAccount.Click += async (s, e) => await RemoveAccount();
            pageAccounts.Controls.AddRange(new Control[] { card, addAccount, useAccount, removeAccount, accountsNote });
        }

        void BuildSettingsPage()
        {
            Title(pageSettings, "Einstellungen", "Gilt für Spiele, die über diesen Launcher starten.");
            int width = PageWidth;
            var game = new Card { Location = new Point(0, 82), Size = new Size(width, 206), Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
            var ramTitle = Ui.Label("Arbeitsspeicher", Ui.Strong, Ui.Text);
            ramTitle.Location = new Point(22, 18);
            ulong total = Settings.TotalMemoryMb();
            var sizes = new[] { 2, 3, 4, 6, 8, 12, 16 }.Where(gb => total == 0 || (ulong)gb * 1024 <= Math.Max(2048UL, total - 1536)).ToList();
            if (!sizes.Contains(settings.MemoryMb / 1024)) settings.MemoryMb = sizes.LastOrDefault(gb => gb <= 4) * 1024;
            int x = 24;
            foreach (int gb in sizes)
            {
                int value = gb * 1024;
                var chip = new FlatButton { Text = gb + " GB", Size = new Size(64, 32), Location = new Point(x, 44), Font = Ui.Body, Tag = value };
                chip.Click += (s, e) =>
                {
                    settings.MemoryMb = value;
                    settings.Save();
                    UpdateMemoryChips();
                };
                memoryChips.Add(chip);
                x += 70;
            }
            UpdateMemoryChips();
            var ramHint = Ui.Label(total > 0 ? "Empfohlen: 3–4 GB · Dein PC hat " + (total / 1024.0).ToString("0") + " GB" : "Empfohlen: 3–4 GB", Ui.Small, Ui.Faint);
            ramHint.Location = new Point(150, 21);
            var argsTitle = Ui.Label("Zusätzliche Java-Argumente", Ui.Strong, Ui.Text);
            argsTitle.Location = new Point(22, 88);
            jvmArgs.Location = new Point(24, 114);
            jvmArgs.Width = width - 48;
            jvmArgs.Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right;
            jvmArgs.Text = settings.JvmArgs;
            jvmArgs.Box.Leave += (s, e) =>
            {
                settings.JvmArgs = jvmArgs.Text.Trim();
                settings.Save();
            };
            closeOnStart.Location = new Point(24, 162);
            closeOnStart.Checked = settings.CloseOnStart;
            closeOnStart.CheckedChanged += (s, e) =>
            {
                settings.CloseOnStart = closeOnStart.Checked;
                settings.Save();
            };
            foreach (Control control in new Control[] { ramTitle, ramHint, argsTitle, closeOnStart }) control.BackColor = Ui.Surface;
            jvmArgs.BackColor = Ui.Control;
            game.Controls.AddRange(memoryChips.ToArray());
            game.Controls.AddRange(new Control[] { ramTitle, ramHint, argsTitle, jvmArgs, closeOnStart });

            var data = new Card { Location = new Point(0, 306), Size = new Size(width, 132), Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right };
            var dirTitle = Ui.Label("Spielordner", Ui.Strong, Ui.Text);
            dirTitle.Location = new Point(22, 18);
            var dir = Ui.Label(root, Ui.Body, Ui.Muted);
            dir.Location = new Point(23, 42);
            var openDir = new FlatButton { Text = "Ordner öffnen", Location = new Point(24, 74), Size = new Size(150, 38) };
            openDir.Click += (s, e) =>
            {
                Directory.CreateDirectory(root);
                Shell.Open(root);
            };
            var import = new FlatButton { Text = "Aus ElectricLauncher übernehmen ...", Location = new Point(184, 74), Size = new Size(270, 38) };
            import.Click += async (s, e) => await ImportElectric(false);
            var logs = new FlatButton { Text = "Launcher-Log", Location = new Point(464, 74), Size = new Size(140, 38) };
            logs.Click += (s, e) =>
            {
                if (Log.FilePath != null && File.Exists(Log.FilePath)) Shell.Open(Log.FilePath);
            };
            foreach (Control control in new Control[] { dirTitle, dir }) control.BackColor = Ui.Surface;
            data.Controls.AddRange(new Control[] { dirTitle, dir, openDir, import, logs });
            pageSettings.Controls.AddRange(new Control[] { game, data });
        }

        void UpdateMemoryChips()
        {
            foreach (var chip in memoryChips)
            {
                chip.Kind = (int)chip.Tag == settings.MemoryMb ? ButtonKind.Primary : ButtonKind.Secondary;
                chip.Invalidate();
            }
        }

        void ShowPage(NavButton nav)
        {
            foreach (var item in new[] { navPlay, navAccounts, navSettings }) item.Selected = item == nav;
            pagePlay.Visible = nav == navPlay;
            pageAccounts.Visible = nav == navAccounts;
            pageSettings.Visible = nav == navSettings;
        }

        // ---------------------------------------------------------------- lifecycle

        protected override async void OnShown(EventArgs e)
        {
            base.OnShown(e);
            Log.Info(Brand.LauncherName + " " + Brand.LauncherVersion + " · Spielordner " + root);
            SelfUpdate.CleanupPrevious();
            ReloadAccounts();
            await OfferFirstImport();
            _ = Prepare();
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            closing.Cancel();
            Log.Line -= AppendLog;
            base.OnFormClosing(e);
        }

        Task<Prepared> Prepare()
        {
            if (preparing == null || preparing.IsFaulted || preparing.IsCanceled) preparing = PrepareAsync();
            return preparing;
        }

        async Task<Prepared> PrepareAsync()
        {
            var cancel = closing.Token;
            try
            {
                SetStatus("Suche Updates ...", -1);
                Release release = null;
                try
                {
                    release = await Release.Latest(cancel);
                }
                catch (Exception error) when (!cancel.IsCancellationRequested)
                {
                    Log.Error("GitHub nicht erreichbar, nutze die installierte Version", error);
                }
                if (release != null && await SelfUpdate.TryApply(release, cancel))
                {
                    Close();
                    throw new OperationCanceledException();
                }

                var prepared = new Prepared();
                prepared.Game = await GameFiles.EnsureClient(root, release, settings.ClientTag, SetStatus, cancel);
                if (settings.ClientTag != prepared.Game.Tag)
                {
                    settings.ClientTag = prepared.Game.Tag;
                    settings.Save();
                }
                OnUi(() => version.Text = "Version " + prepared.Game.Tag);
                prepared.Java8 = await JavaRuntime.Ensure(8, Path.Combine(root, "openaugi-jdk8"),
                    new[] { Environment.GetEnvironmentVariable("OPENAUGI_JDK8") }, SetStatus, cancel);
                prepared.Java25 = await JavaRuntime.Ensure(25, Path.Combine(root, "openaugi-jdk25"),
                    new[] { Environment.GetEnvironmentVariable("OPENAUGI_JAVA25", EnvironmentVariableTarget.User), Environment.GetEnvironmentVariable("OPENAUGI_JAVA25") },
                    SetStatus, cancel);
                await GameFiles.EnsureLibraries(prepared.Game, SetStatus, cancel);
                await GameFiles.EnsureAssets(prepared.Game, SetStatus, cancel);
                SetStatus("Bereit.", 0, true);
                return prepared;
            }
            catch (Exception error) when (!(error is OperationCanceledException))
            {
                Log.Error("Vorbereitung fehlgeschlagen", error);
                SetStatus("Fehler: " + Log.Describe(error) + " · Klicke auf Spielen, um es erneut zu versuchen.", 0, true, true);
                throw;
            }
        }

        async Task Play()
        {
            if (busy) return;
            if (GameRunning)
            {
                SetStatus("Das Spiel läuft bereits.", 0, true);
                return;
            }
            var account = CurrentAccount();
            if (account == null)
            {
                ShowPage(navAccounts);
                SetStatus("Füge zuerst ein Microsoft-Konto hinzu.", 0, true, true);
                return;
            }
            busy = true;
            play.Enabled = false;
            try
            {
                var prepared = await Prepare();
                SetStatus("Melde " + account.Name + " an ...", -1, true);
                Session session;
                try
                {
                    session = await accounts.Session(prepared.Java8, prepared.Game.Jar, account, closing.Token);
                }
                catch (BridgeException error)
                {
                    Log.Info("Anmeldung fehlgeschlagen (" + error.Code + "): " + error.Message);
                    SetStatus(Explain(error), 0, true, true);
                    ReloadAccounts();
                    return;
                }
                ReloadAccounts();
                SetStatus("Starte Minecraft als " + session.Name + " ...", -1, true);
                bool detached = settings.CloseOnStart;
                string output = Path.Combine(root, "launcher", "game-output.log");
                var started = DateTime.Now;
                var process = GameRunner.Start(prepared.Game, settings, session, prepared.Java8, prepared.Java25, detached, output);
                game = process;
                if (detached)
                {
                    await Task.Delay(1500);
                    Close();
                    return;
                }
                process.Exited += (s, e) => OnUi(() => GameExited(process, started, output));
                await Task.Delay(2500);
                if (!process.HasExited)
                {
                    SetStatus("Minecraft läuft.", 1, true);
                    WindowState = FormWindowState.Minimized;
                }
            }
            catch (OperationCanceledException)
            {
            }
            catch (Exception error)
            {
                Log.Error("Start fehlgeschlagen", error);
                SetStatus("Fehler: " + Log.Describe(error), 0, true, true);
            }
            finally
            {
                busy = false;
                if (!IsDisposed)
                {
                    play.Enabled = true;
                    UpdateAccountButtons();
                }
            }
        }

        void GameExited(Process process, DateTime started, string output)
        {
            int code;
            try
            {
                code = process.ExitCode;
            }
            catch (Exception)
            {
                code = 0;
            }
            if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal;
            Activate();
            ReloadAccounts();
            Log.Info("Minecraft beendet (Code " + code + ", " + (int)(DateTime.Now - started).TotalMinutes + " min).");
            if (code == 0)
            {
                SetStatus("Minecraft wurde beendet.", 0, true);
                return;
            }
            SetStatus("Minecraft ist abgestürzt (Code " + code + "). Details stehen in game-output.log.", 0, true, true);
            if (MessageBox.Show(this, "Minecraft wurde mit Fehlercode " + code + " beendet.\n\nAusgabe des Spiels öffnen?", Brand.LauncherName,
                MessageBoxButtons.YesNo, MessageBoxIcon.Warning) == DialogResult.Yes)
            {
                Shell.Open(output);
            }
        }

        static string Explain(BridgeException error)
        {
            switch (error.Code)
            {
                case "no_profile": return "Dieses Microsoft-Konto besitzt kein Minecraft: Java Edition.";
                case "not_found": return "Das Konto gibt es nicht mehr. Wähle unter Accounts ein anderes.";
                case "unsupported": return "Nur Microsoft-Konten können das Spiel starten.";
                case "bad_file": return "Accounts.json ist beschädigt: " + error.Message;
                case "network": return "Der Microsoft-Login ist gerade nicht erreichbar. Prüfe die Internetverbindung und versuche es erneut. (" + error.Message + ")";
                case "auth_failed": return "Anmeldung fehlgeschlagen. Füge das Konto unter Accounts neu hinzu. (" + error.Message + ")";
                default: return "Anmeldung fehlgeschlagen: " + error.Message;
            }
        }

        // ---------------------------------------------------------------- accounts

        Account CurrentAccount()
        {
            return accountList.Items.Cast<Account>().FirstOrDefault(a => a.Name == settings.AccountName && a.Type == settings.AccountType);
        }

        void ReloadAccounts()
        {
            List<Account> all;
            try
            {
                all = accounts.List();
            }
            catch (Exception error)
            {
                // Keep the list and the chosen account; the game may be replacing the file right now.
                Log.Error("Accounts.json konnte nicht gelesen werden", error);
                UpdateAccountButtons();
                return;
            }
            var usable = all.Where(a => a.Supported).ToList();
            hiddenAccounts = all.Count - usable.Count;
            var keep = accountList.SelectedItem as Account;
            accountList.BeginUpdate();
            accountList.Items.Clear();
            foreach (var account in usable) accountList.Items.Add(account);
            accountList.EndUpdate();

            if (CurrentAccount() == null)
            {
                var pick = usable.FirstOrDefault(a => a.LoggedIn) ?? usable.FirstOrDefault();
                settings.AccountName = pick != null ? pick.Name : null;
                settings.AccountType = pick != null ? pick.Type : null;
                settings.Save();
            }
            int index = keep == null ? -1 : usable.FindIndex(a => a.Name == keep.Name && a.Type == keep.Type);
            accountList.SelectedIndex = index >= 0 ? index : usable.Count > 0 ? Math.Max(0, usable.IndexOf(CurrentAccount())) : -1;
            accountsNote.Text = hiddenAccounts > 0
                ? hiddenAccounts + (hiddenAccounts == 1 ? " weiterer Eintrag" : " weitere Einträge") + " (z. B. Cracked oder TheAltening) gibt es nur im Alt-Manager im Spiel."
                : "";
            foreach (var account in usable) LoadAvatar(account.Name);
            UpdateAccountChip();
            UpdateAccountButtons();
        }

        void UpdateAccountChip()
        {
            var current = CurrentAccount();
            chipName.Text = current != null ? current.Name : "Kein Konto";
            chipType.Text = current != null ? "Microsoft" : "Accounts öffnen";
            accountLine.Text = current != null ? "Konto: " + current.Name : "Kein Konto gewählt · unter Accounts hinzufügen";
            chipAvatar.Invalidate();
            accountList.Invalidate();
        }

        void UpdateAccountButtons()
        {
            bool selected = accountList.SelectedItem != null;
            bool free = !busy && !GameRunning;
            useAccount.Enabled = selected && !busy;
            removeAccount.Enabled = selected && free;
            addAccount.Enabled = free;
        }

        /// <summary>Also covers a game the launcher did not start, e.g. after "close on start".</summary>
        bool GameRunning
        {
            get { return game != null && !game.HasExited || GameFiles.NativesInUse(root); }
        }

        /// <summary>
        /// The game keeps the account list and all configs in memory and writes them back when it closes, so changes
        /// made meanwhile would be lost.
        /// </summary>
        bool RefuseWhileGameRuns()
        {
            if (!GameRunning) return false;
            MessageBox.Show(this, "Bitte schließe zuerst Minecraft.\n\nDas Spiel speichert beim Beenden seine Accounts und Configs "
                + "und würde diese Änderung sonst überschreiben.", Brand.LauncherName, MessageBoxButtons.OK, MessageBoxIcon.Information);
            return true;
        }

        void UseSelectedAccount()
        {
            var account = accountList.SelectedItem as Account;
            if (account == null) return;
            settings.AccountName = account.Name;
            settings.AccountType = account.Type;
            settings.Save();
            UpdateAccountChip();
            Log.Info("Aktives Konto: " + account.Name);
        }

        async Task AddAccount()
        {
            if (busy || RefuseWhileGameRuns()) return;
            busy = true;
            UpdateAccountButtons();
            try
            {
                SetStatus("Bereite die Anmeldung vor ...", -1, true);
                var prepared = await Prepare();
                using (var dialog = new LoginDialog(accounts, prepared.Java8, prepared.Game.Jar))
                {
                    if (dialog.ShowDialog(this) == DialogResult.OK && dialog.Result != null)
                    {
                        settings.AccountName = dialog.Result.Name;
                        settings.AccountType = dialog.Result.Type;
                        settings.Save();
                        Log.Info("Konto hinzugefügt: " + dialog.Result.Name);
                    }
                }
                SetStatus("Bereit.", 0, true);
            }
            catch (OperationCanceledException)
            {
            }
            catch (Exception error)
            {
                Log.Error("Anmeldung nicht möglich", error);
                SetStatus("Fehler: " + Log.Describe(error), 0, true, true);
            }
            finally
            {
                busy = false;
                if (!IsDisposed)
                {
                    ReloadAccounts();
                }
            }
        }

        async Task RemoveAccount()
        {
            var account = accountList.SelectedItem as Account;
            if (account == null || busy || RefuseWhileGameRuns()) return;
            if (MessageBox.Show(this, account.Name + " entfernen?\n\nDas Konto verschwindet auch aus dem Alt-Manager im Spiel.", Brand.LauncherName,
                MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) != DialogResult.Yes)
            {
                return;
            }
            busy = true;
            UpdateAccountButtons();
            try
            {
                var prepared = await Prepare();
                await accounts.Remove(prepared.Java8, prepared.Game.Jar, account, closing.Token);
                Log.Info("Konto entfernt: " + account.Name);
            }
            catch (Exception error) when (!(error is OperationCanceledException))
            {
                Log.Error("Konto konnte nicht entfernt werden", error);
                MessageBox.Show(this, "Das Konto konnte nicht entfernt werden:\n" + Log.Describe(error), Brand.LauncherName, MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
            finally
            {
                busy = false;
                if (!IsDisposed) ReloadAccounts();
            }
        }

        void DrawAccount(object sender, DrawItemEventArgs e)
        {
            if (e.Index < 0) return;
            var account = (Account)accountList.Items[e.Index];
            var g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            bool selected = (e.State & DrawItemState.Selected) != 0;
            using (var background = new SolidBrush(Ui.Surface)) g.FillRectangle(background, e.Bounds);
            var row = new RectangleF(e.Bounds.X + 2, e.Bounds.Y + 3, e.Bounds.Width - 4, e.Bounds.Height - 6);
            if (selected) Ui.FillRounded(g, Ui.SurfaceHover, row, 8);
            Color behind = selected ? Ui.SurfaceHover : Ui.Surface;
            DrawAvatar(g, new Rectangle(e.Bounds.X + 14, e.Bounds.Y + 11, 36, 36), account.Name, behind);
            TextRenderer.DrawText(g, account.Name, Ui.Strong, new Point(e.Bounds.X + 62, e.Bounds.Y + 10), Ui.Text, behind, TextFormatFlags.NoPrefix);
            TextRenderer.DrawText(g, account.TypeLabel, Ui.Small, new Point(e.Bounds.X + 62, e.Bounds.Y + 31), Ui.Muted, behind, TextFormatFlags.NoPrefix);
            if (account.Name == settings.AccountName && account.Type == settings.AccountType)
            {
                const string label = "Aktiv";
                var size = TextRenderer.MeasureText(label, Ui.Small);
                var pill = new RectangleF(e.Bounds.Right - size.Width - 34, e.Bounds.Y + (e.Bounds.Height - 24) / 2f, size.Width + 20, 24);
                Ui.FillRounded(g, Ui.AccentSoft, pill, 12);
                TextRenderer.DrawText(g, label, Ui.Small, Rectangle.Round(pill), Ui.Accent, Ui.AccentSoft,
                    TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix);
            }
        }

        void DrawAvatar(Graphics g, Rectangle bounds, string name, Color behind)
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            Image image;
            using (var path = Ui.Rounded(bounds, 8))
            {
                if (name != null && avatars.TryGetValue(name, out image) && image != null)
                {
                    var state = g.Save();
                    g.SetClip(path);
                    g.InterpolationMode = InterpolationMode.NearestNeighbor;
                    g.PixelOffsetMode = PixelOffsetMode.Half;
                    g.DrawImage(image, bounds);
                    g.Restore(state);
                    return;
                }
                int hue = name == null ? 220 : Math.Abs(name.GetHashCode()) % 360;
                using (var brush = new SolidBrush(name == null ? Ui.Control : FromHsl(hue, 0.45, 0.42))) g.FillPath(brush, path);
            }
            string initial = string.IsNullOrEmpty(name) ? "?" : name.Substring(0, 1).ToUpperInvariant();
            TextRenderer.DrawText(g, initial, Ui.Font(12f, true), bounds, Color.White,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix);
        }

        static Color FromHsl(int hue, double s, double l)
        {
            double c = (1 - Math.Abs(2 * l - 1)) * s;
            double x = c * (1 - Math.Abs(hue / 60.0 % 2 - 1));
            double m = l - c / 2;
            double r = 0, g = 0, b = 0;
            if (hue < 60) { r = c; g = x; } else if (hue < 120) { r = x; g = c; } else if (hue < 180) { g = c; b = x; }
            else if (hue < 240) { g = x; b = c; } else if (hue < 300) { r = x; b = c; } else { r = c; b = x; }
            return Color.FromArgb((int)((r + m) * 255), (int)((g + m) * 255), (int)((b + m) * 255));
        }

        void LoadAvatar(string name)
        {
            if (string.IsNullOrEmpty(name) || !avatars.TryAdd(name, null)) return;
            Task.Run(async () =>
            {
                try
                {
                    var bytes = await Net.Client.GetByteArrayAsync("https://minotar.net/helm/" + Uri.EscapeDataString(name) + "/72.png");
                    using (var stream = new MemoryStream(bytes)) avatars[name] = new Bitmap(stream);
                    OnUi(() =>
                    {
                        accountList.Invalidate();
                        chipAvatar.Invalidate();
                    });
                }
                catch (Exception)
                {
                    // The initial stays when the avatar service is unreachable.
                }
            });
        }

        // ---------------------------------------------------------------- import

        async Task OfferFirstImport()
        {
            if (settings.ImportOffered || Directory.Exists(Path.Combine(root, "augustus"))) return;
            string source = ElectricImport.Detect();
            if (source == null) return;
            settings.ImportOffered = true;
            settings.Save();
            if (MessageBox.Show(this, "ElectricLauncher-Daten gefunden:\n" + source
                + "\n\nConfigs, Accounts, Modul-Einstellungen und Minecraft-Einstellungen jetzt übernehmen?",
                Brand.LauncherName, MessageBoxButtons.YesNo, MessageBoxIcon.Question) == DialogResult.Yes)
            {
                await RunImport(source);
            }
        }

        async Task ImportElectric(bool silent)
        {
            if (busy || RefuseWhileGameRuns()) return;
            string source = ElectricImport.Detect();
            if (source == null)
            {
                using (var picker = new FolderBrowserDialog { Description = "Den ElectricLauncher-Ordner \"augustus\" wählen (enthält settings und configs).", ShowNewFolderButton = false })
                {
                    if (picker.ShowDialog(this) != DialogResult.OK) return;
                    source = ElectricImport.Normalize(picker.SelectedPath);
                    if (source == null)
                    {
                        MessageBox.Show(this, "In diesem Ordner gibt es keine Augustus-Daten (settings oder configs).", Brand.LauncherName,
                            MessageBoxButtons.OK, MessageBoxIcon.Warning);
                        return;
                    }
                }
            }
            else if (!silent && MessageBox.Show(this, "Daten übernehmen aus:\n" + source + "\n\nVorhandene OpenAugi-Daten werden vorher in "
                + "openaugi-import-backup gesichert. Minecraft und ElectricLauncher sollten geschlossen sein.", Brand.LauncherName,
                MessageBoxButtons.OKCancel, MessageBoxIcon.Question) != DialogResult.OK)
            {
                return;
            }
            await RunImport(source);
        }

        async Task RunImport(string source)
        {
            if (busy || RefuseWhileGameRuns()) return;
            busy = true;
            play.Enabled = false;
            UpdateAccountButtons();
            ShowPage(navPlay);
            SetStatus("Übernehme Daten aus ElectricLauncher ...", -1, true);
            try
            {
                await Task.Run(() => ElectricImport.Run(source, root, true, true, Log.Info));
                SetStatus("Daten übernommen.", 0, true);
            }
            catch (Exception error)
            {
                Log.Error("Import fehlgeschlagen", error);
                SetStatus("Import fehlgeschlagen: " + Log.Describe(error), 0, true, true);
            }
            finally
            {
                busy = false;
                if (!IsDisposed) play.Enabled = true;
            }
            ReloadAccounts();
        }

        // ---------------------------------------------------------------- status

        void SetStatus(string text, double value)
        {
            SetStatus(text, value, false);
        }

        void SetStatus(string text, double value, bool force, bool error = false)
        {
            long now = statusClock.ElapsedMilliseconds;
            if (!force && value >= 0 && value < 1 && now - Interlocked.Read(ref lastStatus) < 80) return;
            Interlocked.Exchange(ref lastStatus, now);
            OnUi(() =>
            {
                status.Text = text;
                status.ForeColor = error ? Ui.Danger : Ui.Muted;
                progress.Value = value;
            });
        }

        void AppendLog(string line)
        {
            OnUi(() =>
            {
                if (logBox.TextLength > 80000) logBox.Text = logBox.Text.Substring(logBox.TextLength - 40000);
                logBox.AppendText((logBox.TextLength > 0 ? Environment.NewLine : "") + line);
            });
        }

        void OnUi(Action action)
        {
            if (IsDisposed || Disposing) return;
            if (!InvokeRequired)
            {
                action();
                return;
            }
            try
            {
                BeginInvoke(action);
            }
            catch (InvalidOperationException)
            {
                // The window is closing.
            }
        }
    }
}
