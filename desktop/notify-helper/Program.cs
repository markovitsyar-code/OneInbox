// One Inbox notification helper.
//   OneInboxNotify.exe status   -> {"type":"status","access":"Allowed|Denied|Unspecified"}
//   OneInboxNotify.exe request  -> asks Windows for access (shows its prompt once), then prints the status
//   OneInboxNotify.exe listen   -> prints one {"type":"note",...} line per new notification, until stopped
// Windows allows this only for packaged apps that declare the userNotificationListener capability (see AppxManifest.xml).
using System.Text;
using System.Text.Json;
using Windows.UI.Notifications;
using Windows.UI.Notifications.Management;

static class Program
{
    // This is a windowless program: Console.OutputEncoding can't be set without a console (it throws),
    // so write UTF-8 straight to the standard output that One Inbox reads.
    static readonly StreamWriter stdout = new StreamWriter(Console.OpenStandardOutput(), new UTF8Encoding(false)) { AutoFlush = true };
    static readonly string logFile = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "OneInbox", "notify-helper.log");

    static void Log(string text)
    {
        try { Directory.CreateDirectory(Path.GetDirectoryName(logFile)); File.AppendAllText(logFile, DateTime.Now.ToString("s") + " " + text + Environment.NewLine); } catch { }
    }

    [STAThread]
    static int Main(string[] args)
    {
        AppDomain.CurrentDomain.UnhandledException += (_, e) => { Log("crash: " + e.ExceptionObject); try { Out(new Dictionary<string, object> { ["type"] = "error", ["message"] = e.ExceptionObject.ToString() }); } catch { } };
        var mode = args.Length > 0 ? args[0] : "listen";
        Log("start " + mode);
        try
        {
            var listener = UserNotificationListener.Current;
            if (mode == "status")
            {
                Out(new Dictionary<string, object> { ["type"] = "status", ["access"] = listener.GetAccessStatus().ToString() });
                return 0;
            }
            if (mode == "request")
            {
                // Windows shows its permission prompt only from a UI thread with a message loop:
                // run the request from a hidden window.
                var s = listener.GetAccessStatus();
                string error = null;
                if (s == UserNotificationListenerAccessStatus.Unspecified)
                {
                    System.Windows.Forms.Application.EnableVisualStyles();
                    var form = new System.Windows.Forms.Form
                    {
                        ShowInTaskbar = false, Opacity = 0, Width = 1, Height = 1,
                        StartPosition = System.Windows.Forms.FormStartPosition.Manual, Left = -2000, Top = -2000,
                    };
                    form.Shown += async (_, _) =>
                    {
                        try { s = await listener.RequestAccessAsync(); }
                        catch (Exception e) { error = e.Message; }
                        form.Close();
                    };
                    System.Windows.Forms.Application.Run(form);
                }
                var o = new Dictionary<string, object> { ["type"] = "status", ["access"] = s.ToString() };
                if (error != null) o["message"] = error;
                Out(o);
                return 0;
            }

            var seen = new HashSet<uint>();
            var lastStatus = "";
            var first = true;
            while (true)
            {
                var access = listener.GetAccessStatus();
                if (access.ToString() != lastStatus)
                {
                    lastStatus = access.ToString();
                    Out(new Dictionary<string, object> { ["type"] = "status", ["access"] = lastStatus });
                }
                if (access != UserNotificationListenerAccessStatus.Allowed) { Thread.Sleep(5000); continue; }

                IReadOnlyList<UserNotification> list;
                try { list = listener.GetNotificationsAsync(NotificationKinds.Toast).AsTask().GetAwaiter().GetResult(); }
                catch { Thread.Sleep(5000); continue; }

                var current = new HashSet<uint>();
                foreach (var n in list)
                {
                    current.Add(n.Id);
                    if (!seen.Add(n.Id)) continue;
                    try
                    {
                        string app = "", aumid = "";
                        try { app = n.AppInfo.DisplayInfo.DisplayName; } catch { }
                        try { aumid = n.AppInfo.AppUserModelId; } catch { }
                        var binding = n.Notification?.Visual?.GetBinding(KnownNotificationBindings.ToastGeneric);
                        if (binding == null) continue;
                        var texts = binding.GetTextElements().Select(t => t.Text ?? "").Where(t => t.Length > 0).ToList();
                        Out(new Dictionary<string, object>
                        {
                            ["type"] = "note",
                            ["id"] = n.Id,
                            ["app"] = app,
                            ["aumid"] = aumid,
                            ["title"] = texts.FirstOrDefault() ?? "",
                            ["body"] = string.Join("\n", texts.Skip(1)),
                            ["ts"] = n.CreationTime.ToUnixTimeMilliseconds(),
                            ["initial"] = first,
                        });
                    }
                    catch { }
                }
                seen.IntersectWith(current);
                first = false;
                Thread.Sleep(2000);
            }
        }
        catch (Exception e)
        {
            Log("error: " + e);
            Out(new Dictionary<string, object> { ["type"] = "error", ["message"] = e.GetType().Name + ": " + e.Message });
            return 1;
        }
    }

    static void Out(Dictionary<string, object> o)
    {
        var line = JsonSerializer.Serialize(o);
        stdout.WriteLine(line);
        if (!line.Contains("\"note\"")) Log("out " + line);
    }
}
