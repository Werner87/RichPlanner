const { app, BrowserWindow, ipcMain, dialog, session } = require('electron');
const { spawn } = require('node:child_process');
const fs = require('node:fs');
const crypto = require('node:crypto');
const path = require('node:path');
const readline = require('node:readline');

const isDev = process.argv.includes('--dev');
const DEV_URL = 'http://localhost:5173';

let backendProcess = null;
let backendInfo = null; // Promise<{ baseUrl, token }>

/**
 * Starts the Java backend as a child process. The backend listens on a random loopback port and
 * announces it with a single "RICHPLANNER_READY <port>" line. It exits on its own when our pipe closes.
 */
function startBackend() {
  return new Promise((resolve, reject) => {
    const token = crypto.randomBytes(24).toString('hex');
    const jar = app.isPackaged
      ? path.join(process.resourcesPath, 'backend', 'richplanner-backend.jar')
      : path.join(__dirname, '..', '..', 'backend', 'target', 'richplanner-backend.jar');
    const java = resolveJava();

    const child = spawn(java, ['-jar', jar], {
      env: {
        ...process.env,
        RICHPLANNER_TOKEN: token,
        RICHPLANNER_DATA_DIR: app.getPath('userData'),
      },
      stdio: ['pipe', 'pipe', 'inherit'],
      // On Windows a child process otherwise opens its own console window. The backend talks to us
      // through pipes, so the window is not needed.
      windowsHide: true,
    });

    backendProcess = child;
    child.on('error', (err) => reject(new Error(`Cannot start Java (${java}): ${err.message}`)));
    child.on('exit', (code) => reject(new Error(`Backend exited with code ${code}`)));

    const lines = readline.createInterface({ input: child.stdout });
    lines.on('line', (line) => {
      const match = /^RICHPLANNER_READY (\d+)$/.exec(line);
      if (match) {
        resolve({ baseUrl: `http://127.0.0.1:${match[1]}`, token });
      } else {
        console.log('[backend]', line);
      }
    });
  });
}

/**
 * The Java runtime: an explicit RICHPLANNER_JAVA wins, then the runtime shipped inside the installed app
 * (so nothing has to be installed), then whatever "java" the system offers (development).
 */
function resolveJava() {
  if (process.env.RICHPLANNER_JAVA) {
    return process.env.RICHPLANNER_JAVA;
  }
  if (app.isPackaged) {
    const bundled = path.join(process.resourcesPath, 'jre', 'bin', 'java.exe');
    if (fs.existsSync(bundled)) {
      return bundled;
    }
  }
  return 'java';
}

/**
 * Restarts the backend and reloads the window. Used after a restore has been staged: the new backend
 * swaps in the restored data before it opens the database.
 */
async function restartBackend() {
  const old = backendProcess;
  if (old && old.exitCode === null) {
    await new Promise((resolve) => {
      old.once('exit', resolve);
      old.kill();
      setTimeout(resolve, 8000);
    });
  }
  backendInfo = startBackend();
  await backendInfo;
  for (const win of BrowserWindow.getAllWindows()) {
    win.webContents.reload();
  }
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1360,
    height: 860,
    minWidth: 1000,
    minHeight: 640,
    backgroundColor: '#0f1115',
    title: 'RichPlanner',
    // The same mascot as in the sidebar. The installer (stage 11) takes build/icon.ico for the .exe.
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });
  win.setMenuBarVisibility(false);
  if (isDev) {
    win.loadURL(DEV_URL);
  } else {
    win.loadFile(path.join(__dirname, '..', 'dist', 'index.html'));
  }
}

const FILE_FILTERS = {
  report: { title: 'Raport XTB', filters: [{ name: 'Raporty XTB (.xlsx, .zip)', extensions: ['xlsx', 'zip'] }] },
  backup: { title: 'Kopia zapasowa RichPlanner', filters: [{ name: 'Kopie zapasowe (.zip)', extensions: ['zip'] }] },
  expenses: { title: 'Paragon lub lista zakupów (CSV)', filters: [{ name: 'Pliki CSV', extensions: ['csv', 'txt'] }] },
  csv: { title: 'Notowania (CSV)', filters: [{ name: 'Pliki CSV', extensions: ['csv', 'txt'] }] },
  image: { title: 'Obraz instrumentu', filters: [{ name: 'Obrazy', extensions: ['png', 'jpg', 'jpeg', 'webp', 'gif'] }] },
};

/**
 * The window itself never goes online: only requests to this computer (the backend and the dev server) and
 * local files are allowed. Downloading prices is done by the backend, and only on an explicit request.
 */
function blockOutsideRequests() {
  session.defaultSession.webRequest.onBeforeRequest((details, callback) => {
    let allowed = false;
    try {
      const url = new URL(details.url);
      allowed =
        ['file:', 'devtools:', 'data:', 'blob:'].includes(url.protocol) ||
        ['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname) ||
        (updateGate && url.protocol === 'https:' && isUpdateHost(url.hostname));
    } catch {
      allowed = false;
    }
    callback({ cancel: !allowed });
  });
}

// ---- updates ----

// The only way the app itself goes online. The gate is closed except while the user's own click on
// "Sprawdź aktualizacje" or "Pobierz" is running, and then only GitHub (where the releases live) is reachable.
let updateGate = false;
let updateDownloaded = false;
let updaterInstance = null;

function isUpdateHost(host) {
  return host === 'github.com' || host.endsWith('.github.com') || host.endsWith('.githubusercontent.com');
}

async function withUpdateGate(work) {
  updateGate = true;
  try {
    return await work();
  } finally {
    updateGate = false;
  }
}

function updater(webContents) {
  if (!updaterInstance) {
    const { autoUpdater } = require('electron-updater');
    autoUpdater.autoDownload = false;
    autoUpdater.autoInstallOnAppQuit = false;
    autoUpdater.allowPrerelease = false;
    autoUpdater.allowDowngrade = false;
    autoUpdater.logger = console;
    updaterInstance = autoUpdater;
  }
  updaterInstance.removeAllListeners('download-progress');
  updaterInstance.on('download-progress', (progress) => {
    if (!webContents.isDestroyed()) {
      webContents.send('update:progress', Math.round(progress.percent));
    }
  });
  return updaterInstance;
}

function releaseNotesText(notes) {
  if (typeof notes === 'string') {
    return notes.replace(/<[^>]+>/g, '').trim();
  }
  if (Array.isArray(notes)) {
    return notes.map((n) => (typeof n.note === 'string' ? n.note : '')).join('\n').replace(/<[^>]+>/g, '').trim();
  }
  return '';
}

function updateErrorText(err) {
  const text = String((err && err.message) || err || '');
  if (/404|latest\.yml|Cannot find/i.test(text)) {
    return 'Nie znaleziono wydania z aktualizacją. Repozytorium może być prywatne albo nie ma jeszcze opublikowanej wersji.';
  }
  if (/ENOTFOUND|ECONNREFUSED|ETIMEDOUT|ERR_INTERNET_DISCONNECTED|ERR_NAME_NOT_RESOLVED|ERR_CONNECTION|net::/i.test(text)) {
    return 'Brak połączenia z internetem. Włącz internet i spróbuj ponownie.';
  }
  return text.split('\n')[0].slice(0, 300) || 'Nie udało się sprawdzić aktualizacji.';
}

/** Asks the backend for a safety copy of the data before an update replaces the program files. */
async function backupBeforeUpdate() {
  const info = await backendInfo;
  const response = await fetch(`${info.baseUrl}/api/backup/safety`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'X-RichPlanner-Token': info.token },
    body: JSON.stringify({ reason: 'update' }),
  });
  if (!response.ok) {
    let detail = '';
    try {
      detail = (await response.json()).error || '';
    } catch {
      // keep the generic text
    }
    throw new Error(detail || `kod ${response.status}`);
  }
}

function registerUpdateHandlers() {
  ipcMain.handle('app:version', () => app.getVersion());

  ipcMain.handle('update:check', async (event) => {
    if (!app.isPackaged) {
      return { status: 'unavailable', message: 'Aktualizacje działają tylko w zainstalowanej aplikacji, nie w trybie deweloperskim.' };
    }
    try {
      const result = await withUpdateGate(() => updater(event.sender).checkForUpdates());
      const info = result && result.updateInfo;
      if (!result || !info || !result.isUpdateAvailable) {
        return { status: 'current', currentVersion: app.getVersion() };
      }
      const file = Array.isArray(info.files) ? info.files[0] : null;
      return {
        status: 'available',
        currentVersion: app.getVersion(),
        version: info.version,
        releaseDate: info.releaseDate || null,
        notes: releaseNotesText(info.releaseNotes),
        sizeBytes: file && file.size ? file.size : null,
      };
    } catch (err) {
      return { status: 'error', message: updateErrorText(err) };
    }
  });

  ipcMain.handle('update:download', async (event) => {
    if (!app.isPackaged) {
      return { status: 'unavailable', message: 'Aktualizacje działają tylko w zainstalowanej aplikacji.' };
    }
    try {
      await withUpdateGate(() => updater(event.sender).downloadUpdate());
      updateDownloaded = true;
      return { status: 'downloaded' };
    } catch (err) {
      return { status: 'error', message: updateErrorText(err) };
    }
  });

  ipcMain.handle('update:install', async () => {
    if (!updateDownloaded || !updaterInstance) {
      return { status: 'error', message: 'Najpierw pobierz aktualizację.' };
    }
    try {
      await backupBeforeUpdate();
    } catch (err) {
      // Without the safety copy nothing is installed: the data matters more than the update.
      return { status: 'error', message: `Nie udało się zapisać kopii awaryjnej danych, więc niczego nie instaluję: ${err.message}` };
    }
    // Quit and install once the reply has gone back to the window.
    setImmediate(() => updaterInstance.quitAndInstall(true, true));
    return { status: 'installing' };
  });
}

app.whenReady().then(async () => {
  blockOutsideRequests();
  registerUpdateHandlers();
  backendInfo = startBackend();
  ipcMain.handle('backend:info', () => backendInfo);
  // The renderer may only ask for one of the known kinds; it never passes filters or paths of its own.
  ipcMain.handle('dialog:pickFile', async (event, kind) => {
    const options = FILE_FILTERS[kind];
    if (!options) {
      return null;
    }
    const owner = BrowserWindow.fromWebContents(event.sender);
    const result = await dialog.showOpenDialog(owner, { ...options, properties: ['openFile'] });
    return result.canceled || result.filePaths.length === 0 ? null : result.filePaths[0];
  });
  ipcMain.handle('dialog:saveBackup', async (event) => {
    const owner = BrowserWindow.fromWebContents(event.sender);
    const day = new Date().toISOString().slice(0, 10);
    const result = await dialog.showSaveDialog(owner, {
      title: 'Zapisz kopię zapasową',
      defaultPath: path.join(app.getPath('documents'), `RichPlanner-kopia-${day}.zip`),
      filters: [{ name: 'Kopie zapasowe (.zip)', extensions: ['zip'] }],
    });
    return result.canceled || !result.filePath ? null : result.filePath;
  });
  ipcMain.handle('backend:restart', async () => {
    await restartBackend();
    return true;
  });
  try {
    await backendInfo;
  } catch (err) {
    dialog.showErrorBox('RichPlanner', String(err.message || err));
    app.quit();
    return;
  }
  createWindow();
});

app.on('window-all-closed', () => app.quit());
app.on('before-quit', () => {
  if (backendProcess) {
    backendProcess.kill();
  }
});
