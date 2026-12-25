using System;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Threading;
using System.Windows.Forms;

namespace PhoneProDesktop
{
    public class Program
    {
        private const string AppTitle = "PhonePro ERP & Repair Workshop - EL GOLEA DEV";
        private const string AppUrl = "http://127.0.0.1:8095/index.html";
        private const string PingUrl = "http://127.0.0.1:8095/index.html";
        private const string HealthUrl = "http://127.0.0.1:8095/actuator/health";

        [STAThread]
        public static void Main(string[] args)
        {
            // 1. Ensure backend is running or update is applied
            StartBackendIfNeeded();

            // 2. Wait until server responds
            int attempts = 0;
            while (!IsServerUp() && attempts < 40)
            {
                Thread.Sleep(500);
                attempts++;
            }

            // 3. Launch Modern Chromium Sovereign Window (Edge Chromium App Mode)
            LaunchModernAppWindow();
        }

        private static void StartBackendIfNeeded()
        {
            string baseDir = AppDomain.CurrentDomain.BaseDirectory;
            string jarPath = Path.Combine(baseDir, @"backend\phonepro-backend.jar");
            string pendingUpdate = Path.Combine(baseDir, @"data\updates\pending\phonepro-backend.jar");

            if (File.Exists(pendingUpdate))
            {
                try
                {
                    string backupDir = Path.Combine(baseDir, @"data\updates\backup");
                    if (!Directory.Exists(backupDir)) Directory.CreateDirectory(backupDir);
                    if (File.Exists(jarPath))
                    {
                        File.Copy(jarPath, Path.Combine(backupDir, "phonepro-backend-old.jar"), true);
                    }
                    File.Copy(pendingUpdate, jarPath, true);
                    File.Delete(pendingUpdate);
                }
                catch { }
            }

            if (IsServerUp()) return;

            if (!File.Exists(jarPath))
            {
                jarPath = @"D:\App\DevAdminPanel\PhonePro\backend\target\phonepro-backend-1.0.0-SNAPSHOT-exec.jar";
            }

            if (File.Exists(jarPath))
            {
                ProcessStartInfo psi = new ProcessStartInfo
                {
                    FileName = "java",
                    Arguments = "-Dfile.encoding=UTF-8 -jar \"" + jarPath + "\"",
                    WorkingDirectory = Path.GetDirectoryName(jarPath),
                    WindowStyle = ProcessWindowStyle.Hidden,
                    CreateNoWindow = true,
                    UseShellExecute = false
                };
                try
                {
                    Process.Start(psi);
                }
                catch { }
            }
        }

        public static bool IsServerUp()
        {
            try
            {
                HttpWebRequest request = (HttpWebRequest)WebRequest.Create(PingUrl);
                request.Timeout = 1000;
                using (HttpWebResponse response = (HttpWebResponse)request.GetResponse())
                {
                    if (response.StatusCode == HttpStatusCode.OK) return true;
                }
            }
            catch (WebException wex)
            {
                HttpWebResponse wr = wex.Response as HttpWebResponse;
                if (wr != null && wr.StatusCode != HttpStatusCode.BadGateway)
                {
                    return true;
                }
            }
            catch { }

            try
            {
                HttpWebRequest request = (HttpWebRequest)WebRequest.Create(HealthUrl);
                request.Timeout = 1000;
                using (HttpWebResponse response = (HttpWebResponse)request.GetResponse())
                {
                    return true;
                }
            }
            catch (WebException wex)
            {
                HttpWebResponse wr = wex.Response as HttpWebResponse;
                if (wr != null)
                {
                    return (int)wr.StatusCode == 503 || (int)wr.StatusCode == 200;
                }
            }
            catch { }

            return false;
        }

        private static void LaunchModernAppWindow()
        {
            string edgePath = @"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe";
            if (!File.Exists(edgePath))
            {
                edgePath = @"C:\Program Files\Microsoft\Edge\Application\msedge.exe";
            }

            string chromePath = @"C:\Program Files\Google\Chrome\Application\chrome.exe";
            if (!File.Exists(chromePath))
            {
                chromePath = @"C:\Program Files (x86)\Google\Chrome\Application\chrome.exe";
            }

            string browserExe = File.Exists(edgePath) ? edgePath : (File.Exists(chromePath) ? chromePath : null);

            if (browserExe != null)
            {
                string baseDir = AppDomain.CurrentDomain.BaseDirectory;
                string userDataDir = Path.Combine(baseDir, @"data\app_profile");

                ProcessStartInfo psi = new ProcessStartInfo
                {
                    FileName = browserExe,
                    Arguments = string.Format("--app=\"{0}\" --user-data-dir=\"{1}\" --window-size=1400,850", AppUrl, userDataDir),
                    UseShellExecute = false
                };
                Process.Start(psi);
            }
            else
            {
                Process.Start(AppUrl);
            }
        }
    }
}
