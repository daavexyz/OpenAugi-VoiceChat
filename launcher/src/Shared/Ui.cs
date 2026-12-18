using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace OpenAugi
{
    /// <summary>Palette and helpers matching the client's Modern UI.</summary>
    static class Ui
    {
        public static readonly Color Window = Color.FromArgb(0x0F, 0x10, 0x13);
        public static readonly Color Sidebar = Color.FromArgb(0x0A, 0x0B, 0x0E);
        public static readonly Color Surface = Color.FromArgb(0x17, 0x18, 0x1D);
        public static readonly Color SurfaceHover = Color.FromArgb(0x1F, 0x20, 0x26);
        public static readonly Color Control = Color.FromArgb(0x25, 0x27, 0x2D);
        public static readonly Color ControlHover = Color.FromArgb(0x2E, 0x30, 0x37);
        public static readonly Color Border = Color.FromArgb(0x26, 0x28, 0x2E);
        public static readonly Color Text = Color.FromArgb(0xF4, 0xF5, 0xF7);
        public static readonly Color Muted = Color.FromArgb(0x9E, 0xA1, 0xAA);
        public static readonly Color Faint = Color.FromArgb(0x67, 0x6A, 0x74);
        public static readonly Color Accent = Color.FromArgb(0x5B, 0x8C, 0xFF);
        public static readonly Color AccentHover = Color.FromArgb(0x70, 0x9B, 0xFF);
        public static readonly Color AccentPressed = Color.FromArgb(0x4A, 0x78, 0xE6);
        public static readonly Color AccentSoft = Color.FromArgb(0x1E, 0x2A, 0x45);
        public static readonly Color Success = Color.FromArgb(0x2D, 0xB4, 0x6A);
        public static readonly Color Danger = Color.FromArgb(0xE5, 0x48, 0x4D);

        public static Font Font(float size, bool strong = false)
        {
            return new Font(strong ? "Segoe UI Semibold" : "Segoe UI", size, FontStyle.Regular, GraphicsUnit.Point);
        }

        public static readonly Font Body = Font(9.75f);
        public static readonly Font Small = Font(8.75f);
        public static readonly Font Strong = Font(9.75f, true);
        public static readonly Font Heading = Font(17f, true);
        public static readonly Font Mono = new Font("Consolas", 8.5f);

        public static GraphicsPath Rounded(RectangleF rect, float radius)
        {
            var path = new GraphicsPath();
            float d = Math.Min(radius * 2, Math.Min(rect.Width, rect.Height));
            if (d <= 0.5f)
            {
                path.AddRectangle(rect);
                return path;
            }
            path.AddArc(rect.X, rect.Y, d, d, 180, 90);
            path.AddArc(rect.Right - d, rect.Y, d, d, 270, 90);
            path.AddArc(rect.Right - d, rect.Bottom - d, d, d, 0, 90);
            path.AddArc(rect.X, rect.Bottom - d, d, d, 90, 90);
            path.CloseFigure();
            return path;
        }

        public static void FillRounded(Graphics g, Color color, RectangleF rect, float radius)
        {
            using (var path = Rounded(rect, radius))
            using (var brush = new SolidBrush(color))
            {
                g.FillPath(brush, path);
            }
        }

        public static void DrawRounded(Graphics g, Color color, RectangleF rect, float radius)
        {
            using (var path = Rounded(rect, radius))
            using (var pen = new Pen(color))
            {
                g.DrawPath(pen, path);
            }
        }

        public static Label Label(string text, Font font, Color color)
        {
            return new Label { Text = text, Font = font, ForeColor = color, AutoSize = true, BackColor = System.Drawing.Color.Transparent };
        }

        [DllImport("uxtheme.dll", CharSet = CharSet.Unicode)]
        static extern int SetWindowTheme(IntPtr hwnd, string appName, string idList);

        /// <summary>Dark scroll bars for text boxes and lists (Windows 10 1809+); a no-op elsewhere.</summary>
        public static void DarkScrollbars(System.Windows.Forms.Control control)
        {
            control.HandleCreated += (sender, args) =>
            {
                try
                {
                    SetWindowTheme(control.Handle, "DarkMode_Explorer", null);
                }
                catch (Exception)
                {
                }
            };
        }

        [DllImport("dwmapi.dll")]
        static extern int DwmSetWindowAttribute(IntPtr hwnd, int attribute, ref int value, int size);

        /// <summary>Dark window frame on Windows 10 20H1+ and 11; a no-op elsewhere.</summary>
        public static void DarkTitleBar(Form form)
        {
            form.HandleCreated += (sender, args) =>
            {
                try
                {
                    int on = 1;
                    if (DwmSetWindowAttribute(form.Handle, 20, ref on, 4) != 0) DwmSetWindowAttribute(form.Handle, 19, ref on, 4);
                }
                catch (Exception)
                {
                }
            };
        }

        public static void Style(Form form, Size clientSize)
        {
            form.AutoScaleMode = AutoScaleMode.Dpi;
            form.AutoScaleDimensions = new SizeF(96f, 96f);
            form.BackColor = Window;
            form.ForeColor = Text;
            form.Font = Body;
            form.ClientSize = clientSize;
            form.StartPosition = FormStartPosition.CenterScreen;
            try
            {
                form.Icon = System.Drawing.Icon.ExtractAssociatedIcon(Application.ExecutablePath);
            }
            catch (Exception)
            {
            }
            DarkTitleBar(form);
        }

        public static Image LoadImage(string resource)
        {
            using (var stream = typeof(Ui).Assembly.GetManifestResourceStream(resource))
            {
                return stream == null ? null : new Bitmap(stream);
            }
        }
    }

    enum ButtonKind
    {
        Secondary,
        Primary,
        Danger,
    }

    /// <summary>Rounded flat button; keeps Button's keyboard, focus and DialogResult behaviour.</summary>
    class FlatButton : Button
    {
        bool hovered;
        bool pressed;

        public ButtonKind Kind { get; set; }
        public float Radius { get; set; }

        public FlatButton()
        {
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer
                | ControlStyles.ResizeRedraw | ControlStyles.SupportsTransparentBackColor, true);
            Radius = 8;
            Font = Ui.Strong;
            Cursor = Cursors.Hand;
            Size = new Size(160, 38);
        }

        protected override void OnMouseEnter(EventArgs e) { hovered = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { hovered = false; pressed = false; Invalidate(); base.OnMouseLeave(e); }
        protected override void OnMouseDown(MouseEventArgs e) { pressed = true; Invalidate(); base.OnMouseDown(e); }
        protected override void OnMouseUp(MouseEventArgs e) { pressed = false; Invalidate(); base.OnMouseUp(e); }
        protected override void OnEnabledChanged(EventArgs e) { Invalidate(); base.OnEnabledChanged(e); }

        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Window);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            Color fill;
            Color text = Ui.Text;
            switch (Kind)
            {
                case ButtonKind.Primary:
                    fill = pressed ? Ui.AccentPressed : hovered ? Ui.AccentHover : Ui.Accent;
                    text = Color.White;
                    break;
                case ButtonKind.Danger:
                    fill = pressed ? Color.FromArgb(0x5A, 0x22, 0x26) : hovered ? Color.FromArgb(0x4A, 0x1E, 0x22) : Ui.Control;
                    text = hovered ? Color.FromArgb(0xFF, 0x8E, 0x92) : Ui.Text;
                    break;
                default:
                    fill = pressed ? Ui.Border : hovered ? Ui.ControlHover : Ui.Control;
                    break;
            }
            if (!Enabled)
            {
                fill = Kind == ButtonKind.Primary ? Ui.AccentSoft : Ui.Surface;
                text = Ui.Faint;
            }
            var rect = new RectangleF(0.5f, 0.5f, Width - 1f, Height - 1f);
            Ui.FillRounded(g, fill, rect, Radius);
            if (Focused && ShowFocusCues) Ui.DrawRounded(g, Color.FromArgb(160, Color.White), rect, Radius);
            TextRenderer.DrawText(g, Text, Font, ClientRectangle, text,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
        }
    }

    /// <summary>Sidebar entry with an accent bar when selected.</summary>
    class NavButton : Button
    {
        bool hovered;
        bool selected;

        public bool Selected
        {
            get { return selected; }
            set { selected = value; Invalidate(); }
        }

        public NavButton()
        {
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
            Font = Ui.Font(10f, true);
            Cursor = Cursors.Hand;
            Size = new Size(176, 40);
        }

        protected override void OnMouseEnter(EventArgs e) { hovered = true; Invalidate(); base.OnMouseEnter(e); }
        protected override void OnMouseLeave(EventArgs e) { hovered = false; Invalidate(); base.OnMouseLeave(e); }

        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Sidebar);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            var rect = new RectangleF(0.5f, 0.5f, Width - 1f, Height - 1f);
            if (selected) Ui.FillRounded(g, Ui.AccentSoft, rect, 8);
            else if (hovered) Ui.FillRounded(g, Ui.Surface, rect, 8);
            if (selected) Ui.FillRounded(g, Ui.Accent, new RectangleF(0, 10, 3, Height - 20), 1.5f);
            if (Focused && ShowFocusCues) Ui.DrawRounded(g, Color.FromArgb(120, Color.White), rect, 8);
            var textRect = new Rectangle(16, 0, Width - 20, Height);
            TextRenderer.DrawText(g, Text, Font, textRect, selected ? Ui.Text : hovered ? Ui.Text : Ui.Muted,
                TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.NoPrefix);
        }
    }

    /// <summary>Rounded surface. Children should use <see cref="Ui.Surface"/> as their background.</summary>
    class Card : Panel
    {
        public Card()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.UserPaint, true);
            BackColor = Ui.Surface;
            Padding = new Padding(20);
        }

        protected override void OnPaintBackground(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Window);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            var rect = new RectangleF(0.5f, 0.5f, Width - 1f, Height - 1f);
            Ui.FillRounded(g, BackColor, rect, 12);
            Ui.DrawRounded(g, Ui.Border, rect, 12);
        }
    }

    /// <summary>Thin progress bar; a negative value shows an indeterminate sweep.</summary>
    class ProgressLine : Control
    {
        readonly Timer timer = new Timer { Interval = 30 };
        double value;
        float phase;

        public ProgressLine()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.UserPaint, true);
            Height = 6;
            timer.Tick += (sender, args) =>
            {
                phase = (phase + 0.012f) % 1.4f;
                Invalidate();
            };
        }

        /// <summary>0..1, or negative for "busy".</summary>
        public double Value
        {
            get { return value; }
            set
            {
                this.value = value;
                timer.Enabled = value < 0 && Visible;
                Invalidate();
            }
        }

        protected override void OnVisibleChanged(EventArgs e)
        {
            timer.Enabled = value < 0 && Visible;
            base.OnVisibleChanged(e);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Window);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            float r = Height / 2f;
            Ui.FillRounded(g, Ui.Control, new RectangleF(0, 0, Width, Height), r);
            if (value < 0)
            {
                float w = Width * 0.3f;
                float x = (phase - 0.3f) * Width;
                var clip = new RectangleF(Math.Max(0, x), 0, Math.Min(Width, x + w) - Math.Max(0, x), Height);
                if (clip.Width > 0) Ui.FillRounded(g, Ui.Accent, clip, r);
            }
            else if (value > 0)
            {
                Ui.FillRounded(g, Ui.Accent, new RectangleF(0, 0, (float)(Width * Math.Min(1, value)), Height), r);
            }
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing) timer.Dispose();
            base.Dispose(disposing);
        }
    }

    /// <summary>Switch-style check box like the client's toggles.</summary>
    class Toggle : CheckBox
    {
        public Toggle()
        {
            SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
            Cursor = Cursors.Hand;
            AutoSize = false;
            Height = 26;
        }

        protected override void OnCheckedChanged(EventArgs e)
        {
            Invalidate();
            base.OnCheckedChanged(e);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Window);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            var track = new RectangleF(0.5f, (Height - 20) / 2f, 36, 20);
            Ui.FillRounded(g, Checked ? (Enabled ? Ui.Success : Ui.Border) : Ui.ControlHover, track, 10);
            float knob = 14;
            float x = Checked ? track.Right - knob - 3 : track.X + 3;
            using (var brush = new SolidBrush(Enabled ? Color.White : Ui.Muted))
            {
                g.FillEllipse(brush, x, track.Y + 3, knob, knob);
            }
            if (Focused && ShowFocusCues) Ui.DrawRounded(g, Color.FromArgb(140, Color.White), track, 10);
            var textRect = new Rectangle(48, 0, Width - 48, Height);
            TextRenderer.DrawText(g, Text, Font, textRect, Enabled ? Ui.Text : Ui.Faint,
                TextFormatFlags.VerticalCenter | TextFormatFlags.Left | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
        }
    }

    /// <summary>Single-line text input on a rounded control background.</summary>
    class Field : Panel
    {
        public readonly TextBox Box;

        public Field()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.UserPaint, true);
            BackColor = Ui.Control;
            Padding = new Padding(10, 8, 10, 6);
            Height = 34;
            Box = new TextBox
            {
                BorderStyle = BorderStyle.None,
                BackColor = Ui.Control,
                ForeColor = Ui.Text,
                Font = Ui.Body,
                Dock = DockStyle.Fill,
            };
            Controls.Add(Box);
            Box.GotFocus += (s, a) => Invalidate();
            Box.LostFocus += (s, a) => Invalidate();
        }

        public override string Text
        {
            get { return Box.Text; }
            set { Box.Text = value; }
        }

        protected override void OnPaintBackground(PaintEventArgs e)
        {
            var g = e.Graphics;
            g.Clear(Parent != null ? Parent.BackColor : Ui.Window);
            g.SmoothingMode = SmoothingMode.AntiAlias;
            var rect = new RectangleF(0.5f, 0.5f, Width - 1f, Height - 1f);
            Ui.FillRounded(g, BackColor, rect, 8);
            Ui.DrawRounded(g, Box.Focused ? Ui.Accent : Ui.Border, rect, 8);
        }
    }
}
