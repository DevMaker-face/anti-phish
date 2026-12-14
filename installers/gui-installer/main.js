const { app, BrowserWindow, ipcMain, dialog, shell } = require('electron');
const path = require('path');
const fs = require('fs');
const os = require('os');
const { execSync, exec } = require('child_process');

let mainWindow;
let installProgress = 0;
let installStatus = 'idle';

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 900,
    height: 700,
    minWidth: 800,
    minHeight: 600,
    resizable: true,
    autoHideMenuBar: true,
    title: 'Mini-SWG Installer',
    icon: path.join(__dirname, 'assets', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
    },
  });

  mainWindow.loadFile(path.join(__dirname, 'index.html'));

  if (process.argv.includes('--dev')) {
    mainWindow.webContents.openDevTools();
  }

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

app.whenReady().then(() => {
  createWindow();

  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) {
      createWindow();
    }
  });
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

// IPC: Detect operating system
ipcMain.handle('get-os', () => {
  return {
    platform: process.platform,
    arch: process.arch,
    release: os.release(),
    homedir: os.homedir(),
    totalmem: os.totalmem(),
    freemem: os.freemem(),
    cpus: os.cpus().length,
  };
});

// IPC: Check if Docker is installed
ipcMain.handle('check-docker', async () => {
  try {
    const result = execSync('docker --version', { encoding: 'utf8', timeout: 5000 });
    return { installed: true, version: result.trim() };
  } catch (e) {
    return { installed: false, version: null };
  }
});

// IPC: Check if Git is installed
ipcMain.handle('check-git', async () => {
  try {
    const result = execSync('git --version', { encoding: 'utf8', timeout: 5000 });
    return { installed: true, version: result.trim() };
  } catch (e) {
    return { installed: false, version: null };
  }
});

// IPC: Install Docker (platform-specific)
ipcMain.handle('install-docker', async (event) => {
  const { platform } = await event.sender.getOS ? {} : { platform: process.platform };
  try {
    if (platform === 'win32') {
      // Download and run Docker Desktop installer
      const url = 'https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe';
      const dest = path.join(os.tmpdir(), 'DockerDesktopInstaller.exe');
      await downloadFile(url, dest);
      execSync(`"${dest}" install --quiet --accept-license --backend=wsl-2`, { timeout: 300000 });
      return { success: true };
    } else if (platform === 'darwin') {
      // macOS - use brew or download DMG
      try {
        execSync('brew install --cask docker', { timeout: 300000 });
      } catch (e) {
        // Fallback: download Docker Desktop DMG
        const url = 'https://desktop.docker.com/mac/main/amd64/Docker.dmg';
        const dest = path.join(os.tmpdir(), 'Docker.dmg');
        await downloadFile(url, dest);
        execSync(`hdiutil attach "${dest}"`, { timeout: 60000 });
        execSync('cp -R "/Volumes/Docker/Docker.app" /Applications/', { timeout: 60000 });
        execSync('hdiutil detach "/Volumes/Docker"', { timeout: 30000 });
      }
      return { success: true };
    } else {
      // Linux - use convenience script
      execSync('curl -fsSL https://get.docker.com | sh', { timeout: 300000 });
      return { success: true };
    }
  } catch (e) {
    return { success: false, error: e.message };
  }
});

// IPC: Download Mini-SWG release
ipcMain.handle('download-release', async (event, { version, installDir }) => {
  try {
    const url = `https://github.com/DevMaker-face/anti-phish/releases/download/v${version}/mini-swg-v${version}.tar.gz`;
    const dest = path.join(installDir, 'mini-swg.tar.gz');

    // Create install directory
    if (!fs.existsSync(installDir)) {
      fs.mkdirSync(installDir, { recursive: true });
    }

    // Send progress updates
    const progressInterval = setInterval(() => {
      if (mainWindow) {
        mainWindow.webContents.send('install-progress', { progress: Math.min(installProgress + 10, 90), status: 'downloading' });
      }
    }, 1000);

    await downloadFile(url, dest);
    clearInterval(progressInterval);

    // Extract tarball
    await extractTarball(dest, installDir);

    return { success: true, extractPath: path.join(installDir, `mini-swg-v${version}`, 'mini-swg') };
  } catch (e) {
    return { success: false, error: e.message };
  }
});

// IPC: Generate CA certificate for mitmproxy
ipcMain.handle('generate-ca', async (event, { caDir }) => {
  try {
    if (!fs.existsSync(caDir)) {
      fs.mkdirSync(caDir, { recursive: true });
    }

    const caKey = path.join(caDir, 'mitmproxy-ca-key.pem');
    const caCert = path.join(caDir, 'mitmproxy-ca.pem');
    const caP12 = path.join(caDir, 'mitmproxy-ca.p12');

    if (!fs.existsSync(caCert)) {
      execSync(
        `openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes -keyout "${caKey}" -out "${caCert}" -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign"`,
        { timeout: 30000 }
      );
      execSync(
        `openssl pkcs12 -export -in "${caCert}" -inkey "${caKey}" -out "${caP12}" -passout pass: -name "Mini-SWG Root CA"`,
        { timeout: 30000 }
      );
    }

    return { success: true, caCert, caP12 };
  } catch (e) {
    return { success: false, error: e.message };
  }
});

// IPC: Write .env configuration
ipcMain.handle('write-env', async (event, { envPath, config }) => {
  try {
    let envContent = '';
    if (fs.existsSync(envPath)) {
      envContent = fs.readFileSync(envPath, 'utf8');
    }

    // Update or add each config key
    Object.entries(config).forEach(([key, value]) => {
      const regex = new RegExp(`^${key}=.*`, 'm');
      const line = `${key}=${value}`;
      if (regex.test(envContent)) {
        envContent = envContent.replace(regex, line);
      } else {
        envContent += `\n${line}`;
      }
    });

    fs.writeFileSync(envPath, envContent, 'utf8');
    return { success: true };
  } catch (e) {
    return { success: false, error: e.message };
  }
});

// IPC: Start Docker Compose stack
ipcMain.handle('start-stack', async (event, { swgDir }) => {
  try {
    const composeCmd = fs.existsSync(path.join(swgDir, 'docker-compose.yml')) ? 'docker-compose' : 'docker compose';
    execSync(`${composeCmd} up -d`, { cwd: swgDir, timeout: 300000 });
    return { success: true };
  } catch (e) {
    return { success: false, error: e.message };
  }
});

// IPC: Open external URL
ipcMain.handle('open-url', async (event, url) => {
  await shell.openExternal(url);
  return { success: true };
});

// IPC: Show save dialog for install directory
ipcMain.handle('show-save-dialog', async () => {
  const result = await dialog.showSaveDialog(mainWindow, {
    title: 'Select Installation Directory',
    defaultPath: path.join(os.homedir(), 'mini-swg'),
    buttonLabel: 'Install Here',
  });
  return result;
});

// Helper: Download file with progress
function downloadFile(url, dest) {
  return new Promise((resolve, reject) => {
    const https = require('https');
    const http = require('http');
    const lib = url.startsWith('https:') ? https : http;

    const request = lib.get(url, (response) => {
      const fileStream = fs.createWriteStream(dest);
      let total = parseInt(response.headers['content-length'] || '0', 10);
      let downloaded = 0;

      response.pipe(fileStream);

      fileStream.on('finish', () => {
        fileStream.close();
        resolve(dest);
      });

      response.on('data', (chunk) => {
        downloaded += chunk.length;
        if (total > 0) {
          installProgress = Math.floor((downloaded / total) * 50); // 0-50% for download
          if (mainWindow) {
            mainWindow.webContents.send('install-progress', {
              progress: installProgress,
              status: 'downloading',
            });
          }
        }
      });
    });

    request.on('error', (err) => {
      reject(err);
    });
  });
}

// Helper: Extract tarball
function extractTarball(tarballPath, destDir) {
  return new Promise((resolve, reject) => {
    const { exec } = require('child_process');
    exec(`tar -xzf "${tarballPath}" -C "${destDir}"`, (error, stdout, stderr) => {
      if (error) {
        reject(error);
        return;
      }
      resolve(stdout);
    });
  });
}
