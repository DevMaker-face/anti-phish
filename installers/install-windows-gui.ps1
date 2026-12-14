<# 
Mini-SWG v1.0.0 - Instalador Gráfico para Windows (Sin Docker)
#>

$ErrorActionPreference = "Continue"
$ProgressPreference = "SilentlyContinue"
$VERSION = "1.0.0"
$REPO = "DevMaker-face/anti-phish"
$INSTALL_DIR = "$env:USERPROFILE\mini-swg"
$LOG_FILE = "$env:TEMP\mini-swg-installer.log"

function Write-LogFile {
    param([string]$Message, [string]$Level = "INFO")
    $timestamp = Get-Date -Format "yyyy-MM-dd HH:mm:ss"
    "$timestamp [$Level] $Message" | Out-File -FilePath $LOG_FILE -Append -Encoding utf8
}

Write-LogFile "=== Iniciando Mini-SWG Installer v$VERSION ===" "INFO"

function Write-Log {
    param([string]$Message, [string]$Type = "info")
    $timestamp = Get-Date -Format "HH:mm:ss"
    if ($logBox) {
        $logBox.AppendText("[$timestamp] $Message`n")
        $logBox.SelectionStart = $logBox.Text.Length
        $logBox.ScrollToCaret()
    }
    Write-LogFile $Message $Type
}

try {
    Add-Type -AssemblyName System.Windows.Forms -ErrorAction Stop
} catch {
    [System.Windows.Forms.MessageBox]::Show("Error cargando Windows Forms: $($_.Exception.Message)", "Error", [System.Windows.Forms.MessageBoxButtons]::OK, [System.Windows.Forms.MessageBoxIcon]::Error)
    exit 1
}

try {
    Add-Type -AssemblyName System.Drawing -ErrorAction Stop
} catch {
    [System.Windows.Forms.MessageBox]::Show("Error cargando System.Drawing: $($_.Exception.Message)", "Error", [System.Windows.Forms.MessageBoxButtons]::OK, [System.Windows.Forms.MessageBoxIcon]::Error)
    exit 1
}

# =============================================================================
# FORMULARIO PRINCIPAL
# =============================================================================

$form = New-Object System.Windows.Forms.Form
$form.Text = "Mini-SWG v$VERSION - Instalador"
$form.Size = New-Object System.Drawing.Size(850, 850)
$form.StartPosition = "CenterScreen"
$form.FormBorderStyle = "FixedSingle"
$form.MaximizeBox = $false

# Variables globales para el estado
$script:currentStep = 1
$script:installPath = "$env:USERPROFILE\mini-swg"
$script:localIp = "127.0.0.1"
$script:isInstalling = $false
$script:termsAccepted = $false

# Banner
$banner = New-Object System.Windows.Forms.Label
$banner.Location = New-Object System.Drawing.Point(25, 25)
$banner.Size = New-Object System.Drawing.Size(780, 90)
$banner.Text = "Mini-SWG v$VERSION - Secure Web Gateway`nProteccion anti-phishing personal - Zero Cost, Zero Cloud"
$banner.Font = New-Object System.Drawing.Font("Consolas", 11)
$banner.ForeColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
$form.Controls.Add($banner)

# Paso actual
$stepLabel = New-Object System.Windows.Forms.Label
$stepLabel.Location = New-Object System.Drawing.Point(25, 125)
$stepLabel.Size = New-Object System.Drawing.Size(780, 30)
$stepLabel.Text = "Paso 1 de 7: Bienvenida"
$stepLabel.Font = New-Object System.Drawing.Font("Segoe UI", 11, [System.Drawing.FontStyle]::Bold)
$form.Controls.Add($stepLabel)

# Contenido
$contentPanel = New-Object System.Windows.Forms.Panel
$contentPanel.Location = New-Object System.Drawing.Point(25, 165)
$contentPanel.Size = New-Object System.Drawing.Size(780, 420)
$contentPanel.BorderStyle = "FixedSingle"
$form.Controls.Add($contentPanel)

# Log area
$logBox = New-Object System.Windows.Forms.RichTextBox
$logBox.Location = New-Object System.Drawing.Point(25, 600)
$logBox.Size = New-Object System.Drawing.Size(780, 110)
$logBox.ReadOnly = $true
$logBox.BackColor = [System.Drawing.Color]::FromArgb(15, 23, 42)
$logBox.ForeColor = [System.Drawing.Color]::FromArgb(226, 232, 240)
$form.Controls.Add($logBox)

# Botones inferiores
$btnBack = New-Object System.Windows.Forms.Button
$btnBack.Location = New-Object System.Drawing.Point(550, 725)
$btnBack.Size = New-Object System.Drawing.Size(130, 45)
$btnBack.Text = "< Atras"
$btnBack.Enabled = $false
$btnBack.Font = New-Object System.Drawing.Font("Segoe UI", 10)
$form.Controls.Add($btnBack)

$btnNext = New-Object System.Windows.Forms.Button
$btnNext.Location = New-Object System.Drawing.Point(690, 725)
$btnNext.Size = New-Object System.Drawing.Size(135, 45)
$btnNext.Text = "Siguiente >"
$btnNext.Enabled = $false
$btnNext.Font = New-Object System.Drawing.Font("Segoe UI", 10, [System.Drawing.FontStyle]::Bold)
$btnNext.BackColor = [System.Drawing.Color]::FromArgb(100, 100, 100)
$btnNext.ForeColor = [System.Drawing.Color]::White
$form.Controls.Add($btnNext)

$btnCancel = New-Object System.Windows.Forms.Button
$btnCancel.Location = New-Object System.Drawing.Point(25, 725)
$btnCancel.Size = New-Object System.Drawing.Size(130, 45)
$btnCancel.Text = "Cancelar"
$btnCancel.Font = New-Object System.Drawing.Font("Segoe UI", 10)
$form.Controls.Add($btnCancel)

# =============================================================================
# FUNCIONES DE PASO
# =============================================================================

function Show-Welcome {
    $script:currentStep = 1
    $stepLabel.Text = "Paso 1 de 7: Bienvenida"
    $btnBack.Enabled = $false
    $btnNext.Enabled = $false
    $btnNext.Text = "Siguiente >"
    $btnNext.BackColor = [System.Drawing.Color]::FromArgb(100, 100, 100)
    
    $contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 120)
    $lbl.Text = "Mini-SWG es un Secure Web Gateway personal que protege contra phishing, malware y robo de credenciales. Funciona en tu propio equipo sin costo mensual y sin depender de proveedores externos.`n`nRequisitos minimos: Windows 10/11, 4GB RAM, 10GB espacio libre."
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 11)
    $contentPanel.Controls.Add($lbl)
    
    $chk = New-Object System.Windows.Forms.CheckBox
    $chk.Location = New-Object System.Drawing.Point(20, 160)
    $chk.Size = New-Object System.Drawing.Size(500, 25)
    $chk.Text = "Acepto los terminos y condiciones (MIT License)"
    $chk.Checked = $false
    $chk.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    
    # Evento del checkbox - habilitar/deshabilitar boton siguiente directamente
    $chk.add_CheckStateChanged({
        if ($chk.Checked) {
            $btnNext.Enabled = $true
            $btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
            $script:termsAccepted = $true
            Write-Log "Terminos aceptados" "success"
        } else {
            $btnNext.Enabled = $false
            $btnNext.BackColor = [System.Drawing.Color]::FromArgb(100, 100, 100)
            $script:termsAccepted = $false
            Write-Log "Terminos rechazados" "warning"
        }
    })
    
    $contentPanel.Controls.Add($chk)
    
    Write-Log "Pagina de bienvenida cargada" "info"
}

function Show-SystemCheck {
    $script:currentStep = 2
    $stepLabel.Text = "Paso 2 de 7: Verificacion del Sistema"
    $btnBack.Enabled = $true
    $btnNext.Enabled = $true
    $btnNext.Text = "Siguiente >"
    $btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 30)
    $lbl.Text = "Verificando componentes del sistema..."
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($lbl)
    
    $list = New-Object System.Windows.Forms.ListBox
    $list.Location = New-Object System.Drawing.Point(20, 60)
    $list.Size = New-Object System.Drawing.Size(700, 240)
    $list.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($list)
    
    # Verificar Python
    $py = Get-Command python -ErrorAction SilentlyContinue
    if (-not $py) { $py = Get-Command python3 -ErrorAction SilentlyContinue }
    if ($py) {
        $list.Items.Add("[OK] Python 3 detectado")
        Write-Log "Python 3 detectado" "success"
    } else {
        $list.Items.Add("[X] Python 3 no encontrado - Requerido")
        Write-Log "Python 3 no encontrado" "error"
    }
    
    # Verificar Git
    if (Get-Command git -ErrorAction SilentlyContinue) {
        $list.Items.Add("[OK] Git detectado")
        Write-Log "Git detectado" "success"
    } else {
        $list.Items.Add("[!] Git no encontrado - Se usara descarga directa")
        Write-Log "Git no encontrado" "warning"
    }
    
    # Verificar Go
    if (Get-Command go -ErrorAction SilentlyContinue) {
        $list.Items.Add("[OK] Go detectado")
        Write-Log "Go detectado" "success"
    } else {
        $list.Items.Add("[!] Go no encontrado - Componentes Go omitidos")
        Write-Log "Go no encontrado" "warning"
    }
    
    # Verificar Redis
    if (Get-Command redis-server -ErrorAction SilentlyContinue) {
        $list.Items.Add("[OK] Redis: Disponible")
    } else {
        $list.Items.Add("[!] Redis no opcional - Modo en memoria")
    }
    
    Write-Log "Verificacion del sistema completada" "info"
}

function Show-InstallPath {
    $script:currentStep = 3
    $stepLabel.Text = "Paso 3 de 7: Carpeta de Instalacion"
    $btnBack.Enabled = $true
    $btnNext.Enabled = $true
    $btnNext.Text = "Siguiente >"
    $btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 20)
    $lbl.Text = "Selecciona donde instalar Mini-SWG:"
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($lbl)
    
    $txtPath = New-Object System.Windows.Forms.TextBox
    $txtPath.Location = New-Object System.Drawing.Point(20, 50)
    $txtPath.Size = New-Object System.Drawing.Size(600, 25)
    $txtPath.Text = $script:installPath
    $txtPath.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($txtPath)
    
    $btnBrowse = New-Object System.Windows.Forms.Button
    $btnBrowse.Location = New-Object System.Drawing.Point(630, 48)
    $btnBrowse.Size = New-Object System.Drawing.Size(110, 28)
    $btnBrowse.Text = "Examinar..."
    $btnBrowse.Font = New-Object System.Drawing.Font("Segoe UI", 9)
    $contentPanel.Controls.Add($btnBrowse)
    
    $btnBrowse.Add_Click({
        $dlg = New-Object System.Windows.Forms.FolderBrowserDialog
        $dlg.Description = "Seleccionar carpeta de instalacion"
        $dlg.SelectedPath = $txtPath.Text
        if ($dlg.ShowDialog() -eq "OK") {
            $txtPath.Text = $dlg.SelectedPath
            $script:installPath = $dlg.SelectedPath
        }
    })
    
    $txtPath.Add_TextChanged({
        $script:installPath = $txtPath.Text
    })
    
    Write-Log "Pagina de carpeta cargada" "info"
}

function Show-Config {
    $script:currentStep = 4
    $stepLabel.Text = "Paso 4 de 7: Configuracion Inicial"
    $btnBack.Enabled = $true
    $btnNext.Enabled = $true
    $btnNext.Text = "Siguiente >"
    $btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $contentPanel.Controls.Clear()
    
    # IP
    $lblIp = New-Object System.Windows.Forms.Label
    $lblIp.Location = New-Object System.Drawing.Point(20, 20)
    $lblIp.Size = New-Object System.Drawing.Size(200, 20)
    $lblIp.Text = "IP del servidor:"
    $lblIp.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($lblIp)
    
    $txtIp = New-Object System.Windows.Forms.TextBox
    $txtIp.Location = New-Object System.Drawing.Point(20, 45)
    $txtIp.Size = New-Object System.Drawing.Size(200, 25)
    $txtIp.Text = $script:localIp
    $txtIp.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($txtIp)
    
    # Grafana password
    $lblPass = New-Object System.Windows.Forms.Label
    $lblPass.Location = New-Object System.Drawing.Point(20, 85)
    $lblPass.Size = New-Object System.Drawing.Size(200, 20)
    $lblPass.Text = "Contrasena de Grafana:"
    $lblPass.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($lblPass)
    
    $txtPass = New-Object System.Windows.Forms.TextBox
    $txtPass.Location = New-Object System.Drawing.Point(20, 110)
    $txtPass.Size = New-Object System.Drawing.Size(200, 25)
    $txtPass.Text = "miniswg123"
    $txtPass.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($txtPass)
    
    # Telegram
    $chkTg = New-Object System.Windows.Forms.CheckBox
    $chkTg.Location = New-Object System.Drawing.Point(20, 150)
    $chkTg.Size = New-Object System.Drawing.Size(250, 25)
    $chkTg.Text = "Habilitar alertas Telegram"
    $chkTg.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($chkTg)
    
    $txtTgToken = New-Object System.Windows.Forms.TextBox
    $txtTgToken.Location = New-Object System.Drawing.Point(20, 180)
    $txtTgToken.Size = New-Object System.Drawing.Size(350, 25)
    $txtTgToken.PlaceholderText = "Bot Token"
    $txtTgToken.Enabled = $false
    $txtTgToken.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($txtTgToken)
    
    $chkTg.Add_CheckStateChanged({ $txtTgToken.Enabled = $chkTg.Checked })
    
    $script:configIp = $txtIp
    $script:configPass = $txtPass
    $script:configTg = $chkTg
    $script:configTgToken = $txtTgToken
    
    Write-Log "Pagina de configuracion cargada" "info"
}

function Show-Installing {
    $script:currentStep = 5
    $stepLabel.Text = "Paso 5 de 7: Instalando..."
    $btnBack.Enabled = $false
    $btnNext.Enabled = $false
    $btnNext.Text = "Instalando..."
    $btnNext.BackColor = [System.Drawing.Color]::Gray
    
    $contentPanel.Controls.Clear()
    
    $progress = New-Object System.Windows.Forms.ProgressBar
    $progress.Location = New-Object System.Drawing.Point(20, 100)
    $progress.Size = New-Object System.Drawing.Size(700, 30)
    $progress.Minimum = 0
    $progress.Maximum = 100
    $contentPanel.Controls.Add($progress)
    
    $lblStatus = New-Object System.Windows.Forms.Label
    $lblStatus.Location = New-Object System.Drawing.Point(20, 145)
    $lblStatus.Size = New-Object System.Drawing.Size(700, 25)
    $lblStatus.Text = "Iniciando instalacion..."
    $lblStatus.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($lblStatus)
    
    $script:installProgress = $progress
    $script:installStatus = $lblStatus
    
    # Ejecutar instalacion en background
    $job = {
        param($path, $ip, $pass, $tg, $tgToken)
        
        try {
            $script:installStatus.Text = "Creando directorios..."
            $script:installProgress.Value = 10
            New-Item -ItemType Directory -Force -Path $path | Out-Null
            
            $script:installStatus.Text = "Descargando codigo fuente..."
            $script:installProgress.Value = 30
            if (-not (Test-Path "$path\.git")) {
                git clone --depth 1 "https://github.com/$using:REPO.git" "$path\temp" 2>$null
                Move-Item "$path\temp\*" "$path\" -Force 2>$null
                Remove-Item "$path\temp" -Recurse -Force 2>$null
            }
            
            $script:installStatus.Text = "Instalando dependencias Python..."
            $script:installProgress.Value = 50
            python -m pip install -q -r "$path\mini-swg\content-api\requirements.txt" 2>$null
            python -m pip install -q -r "$path\mini-swg\management-ui\requirements.txt" 2>$null
            python -m pip install -q mitmproxy 2>$null
            
            $script:installStatus.Text = "Configurando entorno..."
            $script:installProgress.Value = 70
            $envFile = "$path\mini-swg\.env"
            if (Test-Path "$path\mini-swg\.env.example") {
                Copy-Item "$path\mini-swg\.env.example" $envFile
                $content = Get-Content $envFile -Raw
                $content = $content -replace '^GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://$ip:3000"
                $content = $content -replace '^GF_SECURITY_ADMIN_PASSWORD=.*', "GF_SECURITY_ADMIN_PASSWORD=$pass"
                $content | Set-Content $envFile
            }
            
            $script:installStatus.Text = "Iniciando servicios..."
            $script:installProgress.Value = 90
            Push-Location "$path\mini-swg\content-api"
            Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$path\logs\content-api.log" -RedirectStandardError "$path\logs\content-api.log" -WindowStyle Hidden
            Pop-Location
            
            Push-Location "$path\mini-swg\management-ui"
            Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$path\logs\management-ui.log" -RedirectStandardError "$path\logs\management-ui.log" -WindowStyle Hidden
            Pop-Location
            
            $script:installProgress.Value = 100
            $script:installStatus.Text = "¡Instalacion completada!"
        } catch {
            $script:installStatus.Text = "Error: $($_.Exception.Message)"
            Write-LogFile "ERROR en instalacion: $($_.Exception.Message)" "ERROR"
        }
    }
    
    $runspace = [runspacefactory]::CreateRunspace()
    $runspace.ApartmentState = "STA"
    $runspace.ThreadOptions = "ReuseThread"
    $runspace.Open()
    $runspace.SessionStateProxy.SetVariable("path", $script:installPath)
    $runspace.SessionStateProxy.SetVariable("ip", $script:localIp)
    $runspace.SessionStateProxy.SetVariable("pass", $script:configPass.Text)
    $runspace.SessionStateProxy.SetVariable("tg", $script:configTg.Checked)
    $runspace.SessionStateProxy.SetVariable("tgToken", $script:configTgToken.Text)
    $runspace.SessionStateProxy.SetVariable("REPO", $REPO)
    $runspace.SessionStateProxy.SetVariable("installProgress", $progress)
    $runspace.SessionStateProxy.SetVariable("installStatus", $lblStatus)
    $powershell = [powershell]::Create()
    $powershell.Runspace = $runspace
    $powershell.AddScript($job)
    $asyncResult = $powershell.BeginInvoke()
    
    $timer = New-Object System.Windows.Forms.Timer
    $timer.Interval = 1000
    $timer.Add_Tick({
        if (-not $asyncResult.IsCompleted) {
        } else {
            $timer.Stop()
            try { $powershell.EndInvoke($asyncResult) } catch {}
            $powershell.Dispose()
            $runspace.Dispose()
            $btnNext.Text = "Finalizar"
            $btnNext.Enabled = $true
            $btnNext.BackColor = [System.Drawing.Color]::FromArgb(34, 197, 94)
            Write-Log "Instalacion completada" "success"
        }
    })
    $timer.Start()
    
    Write-Log "Instalacion iniciada en segundo plano" "info"
}

function Show-Finish {
    $script:currentStep = 7
    $stepLabel.Text = "Paso 7 de 7: Finalizado"
    $btnBack.Enabled = $false
    $btnNext.Text = "Cerrar"
    $btnNext.Enabled = $true
    $btnNext.BackColor = [System.Drawing.Color]::FromArgb(34, 197, 94)
    
    $contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 40)
    $lbl.Text = "¡Mini-SWG esta instalado y funcionando!"
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 13, [System.Drawing.FontStyle]::Bold)
    $contentPanel.Controls.Add($lbl)
    
    $info = New-Object System.Windows.Forms.Label
    $info.Location = New-Object System.Drawing.Point(20, 70)
    $info.Size = New-Object System.Drawing.Size(700, 220)
    $info.Text = "Servicios disponibles:`n• Management UI: http://127.0.0.1:8082`n• Content API:   http://127.0.0.1:8000/health`n• DNS Proxy:     127.0.0.1:5353`n`nCarpeta de instalacion: $script:installPath`nLogs: $script:installPath\logs\`n`nProximos pasos:`n1. Configura el DNS de tus dispositivos a tu IP en puerto 5353`n2. Instala la CA raiz en cada dispositivo`n3. Abre http://127.0.0.1:8082 para gestion"
    $info.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $contentPanel.Controls.Add($info)
    
    Write-Log "Pagina de finalizacion cargada" "info"
}

# =============================================================================
# EVENTOS DE BOTONES
# =============================================================================

$btnNext.Add_Click({
    if ($script:isInstalling) { return }
    
    # En paso 1, verificar que se aceptaron los terminos
    if ($script:currentStep -eq 1) {
        if (-not $script:termsAccepted) {
            Write-Log "Debes aceptar los terminos para continuar" "error"
            return
        }
    }
    
    switch ($script:currentStep) {
        1 { 
            Show-SystemCheck
        }
        2 { 
            Show-InstallPath
        }
        3 { 
            Show-Config
        }
        4 { 
            $script:localIp = $script:configIp.Text
            $script:isInstalling = $true
            Show-Installing
        }
        5 { 
            Show-Finish
        }
        6 { 
            $form.Close()
        }
    }
    Write-Log "Paso $script:currentStep completado" "success"
})

$btnBack.Add_Click({
    if ($script:isInstalling) { return }
    $script:currentStep--
    switch ($script:currentStep) {
        1 { Show-Welcome }
        2 { Show-SystemCheck }
        3 { Show-InstallPath }
        4 { Show-Config }
    }
})

$btnCancel.Add_Click({
    if ($script:isInstalling) {
        $result = [System.Windows.Forms.MessageBox]::Show("¿Cancelar la instalacion?", "Confirmar", "YesNo", "Question")
        if ($result -eq "Yes") { $form.Close() }
    } else {
        $form.Close()
    }
})

# =============================================================================
# INICIAR
# =============================================================================
Show-Welcome
Write-Log "Instalador iniciado" "info"
[void]$form.ShowDialog()