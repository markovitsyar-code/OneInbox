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
    [STAThread]
    static int Main(string[] args)
    {
        Console.OutputEncoding = new UTF8Encoding(false);
        var mode = args.Length > 0 ? args[0] : "listen";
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
                var s = listener.GetAccessStatus();
                if (s == UserNotificationListenerAccessStatus.Unspecified)
                    s = listener.RequestAccessAsync().AsTask().GetAwaiter().GetResult();
                Out(new Dictionary<string, object> { ["type"] = "status", ["access"] = s.ToString() });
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
            Out(new Dictionary<string, object> { ["type"] = "error", ["message"] = e.Message });
            return 1;
        }
    }

    static void Out(Dictionary<string, object> o)
    {
        Console.WriteLine(JsonSerializer.Serialize(o));
        Console.Out.Flush();
    }
}
