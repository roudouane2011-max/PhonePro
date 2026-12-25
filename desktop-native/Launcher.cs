using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Threading;
using System.Windows.Forms;

namespace PhoneProLauncher
{
    static class Program
    {
        private const string HealthUrl = "http://127.0.0.1:8095/actuator/health";
        private const string TargetUrl = "http://127.0.0.1:8095/index.html";

        [STAThread]
        static void Main()
        {
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);

            StartBackend();

            // Wait for backend to be ready
            int waited = 0;
            while (!IsServerUp() && waited < 25)
            {
                Thread.Sleep(1000);
                waited++;
            }

            // Launch in Dedicated Clean Window (Edge App Mode / Chrome App Mode)
            LaunchDedicatedDesktopWindow();
        }

        static bool IsServerUp()
        {
            try
            {
                HttpWebRequest req = (HttpWebRequest)WebRequest.Create(HealthUrl);
                req.Timeout = 1200;
                using (HttpWebResponse resp = (HttpWebResponse)req.GetResponse())
                {
                    return resp.StatusCode == HttpStatusCode.OK || resp.StatusCode == HttpStatusCode.InternalServerError;
                }
            }
            catch
            {
                return false;
            }
        }

        static void StartBackend()
        {
            if (IsServerUp()) return;

            string baseDir = AppDomain.CurrentDomain.BaseDirectory;
            string jarPath = Path.Combine(baseDir, @"backend\phonepro-backend.jar");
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

        static void LaunchDedicatedDesktopWindow()
        {
            string edge = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFilesX86), @"Microsoft\Edge\Application\msedge.exe");
            if (!File.Exists(edge))
            {
                edge = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), @"Microsoft\Edge\Application\msedge.exe");
            }

            string userDataDir = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, @"data\app_profile");

            if (File.Exists(edge))
            {
                ProcessStartInfo psi = new ProcessStartInfo
                {
                    FileName = edge,
                    Arguments = "--app=\"" + TargetUrl + "\" --user-data-dir=\"" + userDataDir + "\" --window-size=1366,820",
                    UseShellExecute = true
                };
                Process.Start(psi);
            }
            else
            {
                Process.Start(TargetUrl);
            }
        }
    }
}
