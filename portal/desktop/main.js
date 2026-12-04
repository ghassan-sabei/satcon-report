const { app, BrowserWindow, Menu, shell } = require('electron');

// The management portal for Windows. The page comes from the site, so every change to it
// reaches this program by itself; a new installer is only needed if this file changes.
// Each app opened from the portal gets its own window inside this program.
const APP_URL = 'https://ghassan-sabei.github.io/satcon-report/portal/';
const OWN = 'https://ghassan-sabei.github.io/';

if (!app.requestSingleInstanceLock()) { app.quit(); }

const WIN = {
  width: 1100, height: 820, minWidth: 420, minHeight: 600, autoHideMenuBar: true,
  icon: __dirname + '/build/icon.png',
  webPreferences: { contextIsolation: true, nodeIntegration: false }
};

// our apps open in a new window here; anything else goes to the normal browser
function openHandler({ url }) {
  if (url.startsWith('blob:')) return { action: 'allow' };
  if (url.startsWith(OWN)) return { action: 'allow', overrideBrowserWindowOptions: WIN };
  shell.openExternal(url);
  return { action: 'deny' };
}

let win = null;
function createWindow() {
  Menu.setApplicationMenu(null);
  win = new BrowserWindow(Object.assign({}, WIN, { width: 900, height: 720, title: 'الإدارة' }));
  win.loadURL(APP_URL);
}

app.on('web-contents-created', (e, wc) => wc.setWindowOpenHandler(openHandler));
app.on('second-instance', () => {
  if (win) { if (win.isMinimized()) win.restore(); win.focus(); }
});
app.whenReady().then(createWindow);
app.on('window-all-closed', () => app.quit());
