const { app, BrowserWindow, Menu, ipcMain } = require('electron');
const path = require('path');
const http = require('http');

let mainWindow = null;
const SERVER_URL = 'http://127.0.0.1:8095';

function checkServerReady(cb) {
  const req = http.get(`${SERVER_URL}/actuator/health`, (res) => {
    if (res.statusCode === 200 || res.statusCode === 500) {
      cb(true);
    } else {
      cb(false);
    }
  });
  req.on('error', () => cb(false));
  req.setTimeout(1000, () => {
    req.destroy();
    cb(false);
  });
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1366,
    height: 820,
    minWidth: 1024,
    minHeight: 700,
    title: 'PhonePro ERP & Repair Workshop - EL GOLEA DEV',
    backgroundColor: '#070B14',
    icon: path.join(__dirname, 'icon.ico'),
    webPreferences: {
      nodeIntegration: false,
      contextIsolation: true,
      preload: path.join(__dirname, 'preload.js')
    },
    autoHideMenuBar: true,
    show: false
  });

  Menu.setApplicationMenu(null);

  // Load splash / waiting screen
  mainWindow.loadFile(path.join(__dirname, 'splash.html'));
  mainWindow.once('ready-to-show', () => {
    mainWindow.show();
  });

  // Poll until backend is fully up, then navigate to main app
  const pollInterval = setInterval(() => {
    checkServerReady((isReady) => {
      if (isReady && mainWindow) {
        clearInterval(pollInterval);
        mainWindow.loadURL(`${SERVER_URL}/index.html`);
      }
    });
  }, 1000);

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

app.whenReady().then(() => {
  createWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow();
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});
