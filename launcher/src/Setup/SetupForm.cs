using System;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

namespace OpenAugi
{
    /// <summary>Selectable card for one install target.</summary>
    sealed class OptionCard : Control
    {
        bool selected;
        bool hovered;

        public string Title;
        public string Description;
        public string Badge;
        public Target Target;

        public bool Selected
        {
            get { return selected; }
            set { selected = value; Invalidate(); }
        }

        public OptionCard()
        {
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer
                | ControlStyles.ResizeRedraw | ControlStyles.Selectable, true);
            TabStop = true;
            Cursor = Cursors.Hand;
            Size = new Size(224, 128);
        }

        protected override void OnMouseEnter(EventArgs e) { hovered = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { hovered = false; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnGotFocus(EventArgs e) { Invalidate(); base.OnGotFocus(e); }
        protected override void OnLostFocus(EventArgs e) { Invalidate(); base.OnLostFocus(e); }

        protected override void OnMouseDown(MouseEventArgs e)
        {
            Focus();
            base.OnMouseDown(e);
        }

        protected override void OnKeyDown(KeyEventArgs e)
        {
            if (e.KeyCode == Keys.Space || e.KeyCode == Keys.Enter) OnClick(EventArgs.Empty);
            base.OnKeyDown(e);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Window);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            var rect = new RectangleF(1, 1, Width - 2, Height - 2);
            Color fill = selected ? Color.FromArgb(0x19, 0x1F, 0x2E) : hovered ? Ui.SurfaceHover : Ui.Surface;
            Ui.FillRounded(g, fill, rect, 12);
            using (var path = Ui.Rounded(rect, 12))
            using (var pen = new Pen(selected ? Ui.Accent : Focused ? Ui.Muted : Ui.Border, selected ? 2f : 1f))
            {
                g.DrawPath(pen, path);
            }

            // Radio dot.
            var dot = new RectangleF(Width - 34, 16, 18, 18);
            using (var pen = new Pen(selected ? Ui.Accent : Ui.Faint, 2f)) g.DrawEllipse(pen, dot);
            if (selected)
            {
                using (var brush = new SolidBrush(Ui.Accent)) g.FillEllipse(brush, dot.X + 4.5f, dot.Y + 4.5f, 9, 9);
            }

            TextRenderer.DrawText(g, Title, Ui.Font(11f, true), new Point(16, 14), Ui.Text, fill, TextFormatFlags.NoPrefix);
            int y = 42;
            if (Badge != null)
            {
                var size = TextRenderer.MeasureText(Badge, Ui.Small);
                var pill = new RectangleF(16, 42, size.Width + 14, 20);
                Ui.FillRounded(g, Ui.AccentSoft, pill, 10);
                TextRenderer.DrawText(g, Badge, Ui.Small, Rectangle.Round(pill), Ui.Accent, Ui.AccentSoft,
                    TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPrefix);
                y = 70;
            }
            TextRenderer.DrawText(g, Description, Ui.Small, new Rectangle(16, y, Width - 30, Height - y - 8), Ui.Muted, fill,
                TextFormatFlags.WordBreak | TextFormatFlags.NoPrefix | TextFormatFlags.EndEllipsis);
        }
    }

    sealed class SetupForm : Form
    {
        readonly CancellationTokenSource closing = new CancellationTokenSource();
        readonly OptionCard[] options;
        readonly Label folderLabel = Ui.Label("", Ui.Body, Ui.Muted);
        readonly FlatButton changeFolder = new FlatButton { Text = "Ändern ...", Size = new Size(110, 34) };
        readonly Toggle importClient = new Toggle { Text = "Configs, Accounts und Module-Einstellungen", Width = 600 };
        readonly Toggle importSettings = new Toggle { Text = "Minecraft-Einstellungen: Optionen, Tastenbelegung, Serverliste, Ressourcenpakete", Width = 600 };
        readonly Label sourceLabel = Ui.Label("", Ui.Small, Ui.Faint);
        readonly FlatButton chooseSource = new FlatButton { Text = "Ordner wählen ...", Size = new Size(150, 34) };
        readonly Label status = Ui.Label("Wähle aus, wo OpenAugi laufen soll.", Ui.Body, Ui.Muted);
        readonly ProgressLine progress = new ProgressLine();
        readonly TextBox logBox = new TextBox
        {
            Multiline = true, ReadOnly = true, BorderStyle = BorderStyle.None, ScrollBars = ScrollBars.Vertical,
            BackColor = Ui.Surface, ForeColor = Ui.Muted, Font = Ui.Mono, Dock = DockStyle.Fill,
        };
        readonly FlatButton install = new FlatButton { Kind = ButtonKind.Primary, Text = "Installieren", Size = new Size(170, 42) };
        readonly FlatButton close = new FlatButton { Text = "Schließen", Size = new Size(120, 42) };
        readonly Stopwatch clock = Stopwatch.StartNew();
        long lastStatus = -1000;
        Target target = Target.Launcher;
        string prismDir = Brand.PrismDir;
        string minecraftDir = Brand.MinecraftDir;
        string source = ElectricImport.Detect();
        bool running;
        bool finished;

        public SetupForm()
        {
            Text = "OpenAugi Setup";
            Ui.Style(this, new Size(780, 690));
            FormBorderStyle = FormBorderStyle.FixedSingle;
            MaximizeBox = false;

            var logo = new PictureBox { Image = Ui.LoadImage("OpenAugi.logo.png"), SizeMode = PictureBoxSizeMode.Zoom, Size = new Size(48, 48), Location = new Point(32, 26) };
            var title = Ui.Label("OpenAugi installieren", Ui.Heading, Ui.Text);
            title.Location = new Point(92, 24);
            var subtitle = Ui.Label("Minecraft 1.8.9 · VoiceChat · Modern UI", Ui.Body, Ui.Muted);
            subtitle.Location = new Point(94, 60);
            var where = Ui.Label("Wo soll OpenAugi laufen?", Ui.Strong, Ui.Text);
            where.Location = new Point(32, 104);

            options = new[]
            {
                new OptionCard { Target = Target.Launcher, Title = "OpenAugi Launcher", Badge = "Empfohlen",
                    Description = "Eigener Launcher mit Microsoft-Login. Lädt Java, Spiel und Updates selbst." },
                new OptionCard { Target = Target.Prism, Title = "Prism Launcher",
                    Description = "Legt die Instanz \"" + Brand.ProfileName + "\" in deinem Prism Launcher an. Updates kommen automatisch." },
                new OptionCard { Target = Target.Minecraft, Title = "Minecraft Launcher",
                    Description = "Fügt dem offiziellen Minecraft Launcher ein Profil \"" + Brand.ProfileName + "\" hinzu." },
            };
            for (int i = 0; i < options.Length; i++)
            {
                var option = options[i];
                option.Location = new Point(32 + i * 242, 130);
                option.Click += (s, e) => Choose(option.Target);
                Controls.Add(option);
            }

            folderLabel.AutoSize = false;
            folderLabel.AutoEllipsis = true;
            folderLabel.Location = new Point(32, 276);
            folderLabel.Size = new Size(580, 24);
            changeFolder.Location = new Point(780 - 32 - changeFolder.Width, 270);
            changeFolder.Click += (s, e) => ChooseFolder();

            var importTitle = Ui.Label("Daten aus ElectricLauncher übernehmen", Ui.Strong, Ui.Text);
            importTitle.Location = new Point(32, 322);
            var importCard = new Card { Location = new Point(32, 348), Size = new Size(716, 128), Padding = new Padding(18, 14, 18, 14) };
            importClient.Location = new Point(18, 14);
            importSettings.Location = new Point(18, 46);
            sourceLabel.AutoSize = false;
            sourceLabel.AutoEllipsis = true;
            sourceLabel.Location = new Point(18, 86);
            sourceLabel.Size = new Size(520, 22);
            chooseSource.Location = new Point(716 - 18 - chooseSource.Width, 80);
            chooseSource.Click += (s, e) => ChooseSource();
            foreach (Control control in new Control[] { importClient, importSettings, sourceLabel }) control.BackColor = Ui.Surface;
            importCard.Controls.AddRange(new Control[] { importClient, importSettings, sourceLabel, chooseSource });

            status.AutoSize = false;
            status.AutoEllipsis = true;
            status.Location = new Point(32, 492);
            status.Size = new Size(716, 22);
            progress.Location = new Point(32, 520);
            progress.Width = 716;
            var logCard = new Card { Location = new Point(32, 538), Size = new Size(716, 82), Padding = new Padding(12, 8, 4, 8) };
            logCard.Controls.Add(logBox);
            install.Location = new Point(780 - 32 - install.Width, 632);
            close.Location = new Point(install.Left - 10 - close.Width, 632);
            install.Click += async (s, e) => await Install();
            close.Click += (s, e) => Close();
            AcceptButton = install;

            Controls.AddRange(new Control[] { logo, title, subtitle, where, folderLabel, changeFolder, importTitle, importCard, status, progress, logCard, install, close });
            Ui.DarkScrollbars(logBox);
            Log.Line += AppendLog;
            importClient.Checked = importSettings.Checked = source != null;
            UpdateSource();
            Choose(Target.Launcher);
        }

        void Choose(Target value)
        {
            if (running) return;
            target = value;
            foreach (var option in options) option.Selected = option.Target == value;
            switch (value)
            {
                case Target.Launcher:
                    folderLabel.Text = @"Programm: %LOCALAPPDATA%\Programs\" + Brand.LauncherName + @"   ·   Spieldaten: %APPDATA%\.openaugi";
                    changeFolder.Visible = false;
                    break;
                case Target.Prism:
                    folderLabel.Text = (Installers.IsPrismFolder(prismDir) ? "Prism-Ordner: " : "Prism nicht gefunden in: ") + prismDir;
                    changeFolder.Visible = true;
                    break;
                default:
                    folderLabel.Text = "Minecraft-Ordner: " + minecraftDir;
                    changeFolder.Visible = true;
                    break;
            }
            folderLabel.ForeColor = value == Target.Prism && !Installers.IsPrismFolder(prismDir) ? Ui.Danger : Ui.Muted;
        }

        void ChooseFolder()
        {
            using (var picker = new FolderBrowserDialog
            {
                Description = target == Target.Prism ? "Den Datenordner des Prism Launchers wählen (enthält instances)." : "Den Minecraft-Ordner wählen (.minecraft).",
                SelectedPath = target == Target.Prism ? prismDir : minecraftDir,
            })
            {
                if (picker.ShowDialog(this) != DialogResult.OK) return;
                if (target == Target.Prism) prismDir = picker.SelectedPath;
                else minecraftDir = picker.SelectedPath;
            }
            Choose(target);
        }

        void ChooseSource()
        {
            using (var picker = new FolderBrowserDialog { Description = "Den ElectricLauncher-Ordner \"augustus\" wählen (enthält settings und configs).", ShowNewFolderButton = false })
            {
                if (source != null) picker.SelectedPath = source;
                if (picker.ShowDialog(this) != DialogResult.OK) return;
                string picked = ElectricImport.Normalize(picker.SelectedPath);
                if (picked == null)
                {
                    MessageBox.Show(this, "In diesem Ordner gibt es keine Augustus-Daten (settings oder configs).", Text, MessageBoxButtons.OK, MessageBoxIcon.Warning);
                    return;
                }
                source = picked;
                importClient.Checked = importSettings.Checked = true;
            }
            UpdateSource();
        }

        void UpdateSource()
        {
            sourceLabel.Text = source != null ? "Quelle: " + source : "ElectricLauncher wurde nicht gefunden (" + Brand.ElectricAugustusDir + ").";
            importClient.Enabled = importSettings.Enabled = source != null;
            if (source == null) importClient.Checked = importSettings.Checked = false;
        }

        async Task Install()
        {
            if (running) return;
            if (finished)
            {
                if (target == Target.Launcher) Shell.Open(Path.Combine(Brand.LauncherInstallDir, Brand.LauncherExeName));
                Close();
                return;
            }
            running = true;
            install.Enabled = false;
            changeFolder.Enabled = chooseSource.Enabled = importClient.Enabled = importSettings.Enabled = false;
            foreach (var option in options) option.Enabled = false;
            try
            {
                string folder = target == Target.Prism ? prismDir : minecraftDir;
                Log.Info("Installiere für " + target + (target == Target.Launcher ? "" : " in " + folder));
                string gameDir = await Installers.Run(target, folder, SetStatus, closing.Token);
                if (source != null && (importClient.Checked || importSettings.Checked))
                {
                    SetStatus("Übernehme Daten aus ElectricLauncher ...", -1, true, Ui.Muted);
                    bool client = importClient.Checked;
                    bool settings = importSettings.Checked;
                    await Task.Run(() => ElectricImport.Run(source, gameDir, client, settings, Log.Info));
                }
                finished = true;
                switch (target)
                {
                    case Target.Launcher:
                        SetStatus("Fertig! Der OpenAugi Launcher ist installiert, Verknüpfungen liegen auf dem Desktop und im Startmenü.", 1, true, Ui.Success);
                        install.Text = "Launcher starten";
                        break;
                    case Target.Prism:
                        SetStatus("Fertig! Prism Launcher öffnen und \"" + Brand.ProfileName + "\" starten.", 1, true, Ui.Success);
                        install.Text = "Fertig";
                        break;
                    default:
                        SetStatus("Fertig! Minecraft Launcher öffnen und das Profil \"" + Brand.ProfileName + "\" wählen.", 1, true, Ui.Success);
                        install.Text = "Fertig";
                        break;
                }
            }
            catch (OperationCanceledException)
            {
            }
            catch (Exception error)
            {
                Log.Error("Installation fehlgeschlagen", error);
                SetStatus("Fehler: " + Log.Describe(error), 0, true, Ui.Danger);
                changeFolder.Enabled = chooseSource.Enabled = true;
                importClient.Enabled = importSettings.Enabled = source != null;
                foreach (var option in options) option.Enabled = true;
            }
            finally
            {
                running = false;
                if (!IsDisposed) install.Enabled = true;
            }
        }

        void SetStatus(string text, double value)
        {
            SetStatus(text, value, false, Ui.Muted);
        }

        void SetStatus(string text, double value, bool force, Color color)
        {
            long now = clock.ElapsedMilliseconds;
            if (!force && value >= 0 && value < 1 && now - System.Threading.Interlocked.Read(ref lastStatus) < 80) return;
            System.Threading.Interlocked.Exchange(ref lastStatus, now);
            OnUi(() =>
            {
                status.Text = text;
                status.ForeColor = color;
                progress.Value = value;
            });
        }

        void AppendLog(string line)
        {
            OnUi(() => logBox.AppendText((logBox.TextLength > 0 ? Environment.NewLine : "") + line));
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
            }
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (running && MessageBox.Show(this, "Die Installation läuft noch. Abbrechen?", Text, MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
            {
                e.Cancel = true;
                return;
            }
            closing.Cancel();
            Log.Line -= AppendLog;
            base.OnFormClosing(e);
        }
    }
}
