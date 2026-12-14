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
    if ($script:logBox) {
        $script:logBox.AppendText("[$timestamp] $Message`n")
        $script:logBox.SelectionStart = $script:logBox.Text.Length
        $script:logBox.ScrollToCaret()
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

$script:form = New-Object System.Windows.Forms.Form
$script:form.Text = "Mini-SWG v$VERSION - Instalador"
$script:form.Size = New-Object System.Drawing.Size(850, 850)
$script:form.StartPosition = "CenterScreen"
$script:form.FormBorderStyle = "FixedSingle"
$script:form.MaximizeBox = $false

# Variables de estado
$script:currentStep = 1
$script:installPath = "$env:USERPROFILE\mini-swg"
$script:localIp = "127.0.0.1"
$script:isInstalling = $false

# Banner
$script:banner = New-Object System.Windows.Forms.Label
$script:banner.Location = New-Object System.Drawing.Point(25, 25)
$script:banner.Size = New-Object System.Drawing.Size(780, 90)
$script:banner.Text = "Mini-SWG v$VERSION - Secure Web Gateway`nProteccion anti-phishing personal - Zero Cost, Zero Cloud"
$script:banner.Font = New-Object System.Drawing.Font("Consolas", 11)
$script:banner.ForeColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
$script:form.Controls.Add($script:banner)

# Paso actual
$script:stepLabel = New-Object System.Windows.Forms.Label
$script:stepLabel.Location = New-Object System.Drawing.Point(25, 125)
$script:stepLabel.Size = New-Object System.Drawing.Size(780, 30)
$script:stepLabel.Text = "Paso 1 de 7: Bienvenida"
$script:stepLabel.Font = New-Object System.Drawing.Font("Segoe UI", 11, [System.Drawing.FontStyle]::Bold)
$script:form.Controls.Add($script:stepLabel)

# Contenido
$script:contentPanel = New-Object System.Windows.Forms.Panel
$script:contentPanel.Location = New-Object System.Drawing.Point(25, 165)
$script:contentPanel.Size = New-Object System.Drawing.Size(780, 420)
$script:contentPanel.BorderStyle = "FixedSingle"
$script:form.Controls.Add($script:contentPanel)

# Log area
$script:logBox = New-Object System.Windows.Forms.RichTextBox
$script:logBox.Location = New-Object System.Drawing.Point(25, 600)
$script:logBox.Size = New-Object System.Drawing.Size(780, 110)
$script:logBox.ReadOnly = $true
$script:logBox.BackColor = [System.Drawing.Color]::FromArgb(15, 23, 42)
$script:logBox.ForeColor = [System.Drawing.Color]::FromArgb(226, 232, 240)
$script:form.Controls.Add($script:logBox)

# Botones inferiores
$script:btnBack = New-Object System.Windows.Forms.Button
$script:btnBack.Location = New-Object System.Drawing.Point(550, 725)
$script:btnBack.Size = New-Object System.Drawing.Size(130, 45)
$script:btnBack.Text = "< Atras"
$script:btnBack.Enabled = $false
$script:btnBack.Font = New-Object System.Drawing.Font("Segoe UI", 10)
$script:form.Controls.Add($script:btnBack)

$script:btnNext = New-Object System.Windows.Forms.Button
$script:btnNext.Location = New-Object System.Drawing.Point(690, 725)
$script:btnNext.Size = New-Object System.Drawing.Size(135, 45)
$script:btnNext.Text = "Siguiente >"
$script:btnNext.Enabled = $true
$script:btnNext.Font = New-Object System.Drawing.Font("Segoe UI", 10, [System.Drawing.FontStyle]::Bold)
$script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
$script:btnNext.ForeColor = [System.Drawing.Color]::White
$script:form.Controls.Add($script:btnNext)

$script:btnCancel = New-Object System.Windows.Forms.Button
$script:btnCancel.Location = New-Object System.Drawing.Point(25, 725)
$script:btnCancel.Size = New-Object System.Drawing.Size(130, 45)
$script:btnCancel.Text = "Cancelar"
$script:btnCancel.Font = New-Object System.Drawing.Font("Segoe UI", 10)
$script:form.Controls.Add($script:btnCancel)

# =============================================================================
# FUNCIONES DE PASO
# =============================================================================

function Show-Welcome {
    $script:currentStep = 1
    $script:stepLabel.Text = "Paso 1 de 7: Bienvenida"
    $script:btnBack.Enabled = $false
    $script:btnNext.Enabled = $true
    $script:btnNext.Text = "Siguiente >"
    $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $script:contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 120)
    $lbl.Text = "Mini-SWG es un Secure Web Gateway personal que protege contra phishing, malware y robo de credenciales. Funciona en tu propio equipo sin costo mensual y sin depender de proveedores externos.`n`nRequisitos minimos: Windows 10/11, 4GB RAM, 10GB espacio libre."
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 11)
    $script:contentPanel.Controls.Add($lbl)
    
    $chk = New-Object System.Windows.Forms.CheckBox
    $chk.Location = New-Object System.Drawing.Point(20, 160)
    $chk.Size = New-Object System.Drawing.Size(500, 25)
    $chk.Text = "Acepto los terminos y condiciones (MIT License)"
    $chk.Checked = $false
    $chk.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $chk.Name = "chkTerms"
    $script:contentPanel.Controls.Add($chk)
    
    Write-Log "Pagina de bienvenida cargada" "info"
}

function Show-SystemCheck {
    $script:currentStep = 2
    $script:stepLabel.Text = "Paso 2 de 7: Verificacion del Sistema"
    $script:btnBack.Enabled = $true
    $script:btnNext.Enabled = $true
    $script:btnNext.Text = "Siguiente >"
    $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $script:contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 30)
    $lbl.Text = "Verificando componentes del sistema..."
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($lbl)
    
    $list = New-Object System.Windows.Forms.ListBox
    $list.Location = New-Object System.Drawing.Point(20, 60)
    $list.Size = New-Object System.Drawing.Size(700, 240)
    $list.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($list)
    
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
    $script:stepLabel.Text = "Paso 3 de 7: Carpeta de Instalacion"
    $script:btnBack.Enabled = $true
    $script:btnNext.Enabled = $true
    $script:btnNext.Text = "Siguiente >"
    $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $script:contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 20)
    $lbl.Text = "Selecciona donde instalar Mini-SWG:"
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($lbl)
    
    $txtPath = New-Object System.Windows.Forms.TextBox
    $txtPath.Location = New-Object System.Drawing.Point(20, 50)
    $txtPath.Size = New-Object System.Drawing.Size(600, 25)
    $txtPath.Text = $script:installPath
    $txtPath.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($txtPath)
    
    $btnBrowse = New-Object System.Windows.Forms.Button
    $btnBrowse.Location = New-Object System.Drawing.Point(630, 48)
    $btnBrowse.Size = New-Object System.Drawing.Size(110, 28)
    $btnBrowse.Text = "Examinar..."
    $btnBrowse.Font = New-Object System.Drawing.Font("Segoe UI", 9)
    $script:contentPanel.Controls.Add($btnBrowse)
    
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
    $script:stepLabel.Text = "Paso 4 de 7: Configuracion Inicial"
    $script:btnBack.Enabled = $true
    $script:btnNext.Enabled = $true
    $script:btnNext.Text = "Siguiente >"
    $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    
    $script:contentPanel.Controls.Clear()
    
    # IP
    $lblIp = New-Object System.Windows.Forms.Label
    $lblIp.Location = New-Object System.Drawing.Point(20, 20)
    $lblIp.Size = New-Object System.Drawing.Size(200, 20)
    $lblIp.Text = "IP del servidor:"
    $lblIp.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($lblIp)
    
    $txtIp = New-Object System.Windows.Forms.TextBox
    $txtIp.Location = New-Object System.Drawing.Point(20, 45)
    $txtIp.Size = New-Object System.Drawing.Size(200, 25)
    $txtIp.Text = $script:localIp
    $txtIp.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($txtIp)
    
    # Grafana password
    $lblPass = New-Object System.Windows.Forms.Label
    $lblPass.Location = New-Object System.Drawing.Point(20, 85)
    $lblPass.Size = New-Object System.Drawing.Size(200, 20)
    $lblPass.Text = "Contrasena de Grafana:"
    $lblPass.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($lblPass)
    
    $txtPass = New-Object System.Windows.Forms.TextBox
    $txtPass.Location = New-Object System.Drawing.Point(20, 110)
    $txtPass.Size = New-Object System.Drawing.Size(200, 25)
    $txtPass.Text = "miniswg123"
    $txtPass.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($txtPass)
    
    # Telegram
    $chkTg = New-Object System.Windows.Forms.CheckBox
    $chkTg.Location = New-Object System.Drawing.Point(20, 150)
    $chkTg.Size = New-Object System.Drawing.Size(250, 25)
    $chkTg.Text = "Habilitar alertas Telegram"
    $chkTg.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($chkTg)
    
    $txtTgToken = New-Object System.Windows.Forms.TextBox
    $txtTgToken.Location = New-Object System.Drawing.Point(20, 180)
    $txtTgToken.Size = New-Object System.Drawing.Size(350, 25)
    $txtTgToken.Text = "Bot Token"
    $txtTgToken.ForeColor = [System.Drawing.Color]::Gray
    $txtTgToken.Enabled = $false
    $txtTgToken.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($txtTgToken)
    
    $chkTg.Add_CheckStateChanged({ $txtTgToken.Enabled = $chkTg.Checked })
    
    $script:configIp = $txtIp
    $script:configPass = $txtPass
    $script:configTg = $chkTg
    $script:configTgToken = $txtTgToken
    
    Write-Log "Pagina de configuracion cargada" "info"
}

function Show-Installing {
    $script:currentStep = 5
    $script:stepLabel.Text = "Paso 5 de 7: Instalando..."
    $script:btnBack.Enabled = $false
    $script:btnNext.Enabled = $false
    $script:btnNext.Text = "Instalando..."
    $script:btnNext.BackColor = [System.Drawing.Color]::Gray
    
    $script:contentPanel.Controls.Clear()
    
    $progress = New-Object System.Windows.Forms.ProgressBar
    $progress.Location = New-Object System.Drawing.Point(20, 100)
    $progress.Size = New-Object System.Drawing.Size(700, 30)
    $progress.Minimum = 0
    $progress.Maximum = 100
    $script:contentPanel.Controls.Add($progress)
    
    $lblStatus = New-Object System.Windows.Forms.Label
    $lblStatus.Location = New-Object System.Drawing.Point(20, 145)
    $lblStatus.Size = New-Object System.Drawing.Size(700, 25)
    $lblStatus.Text = "Iniciando instalacion..."
    $lblStatus.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($lblStatus)
    
    $script:installProgress = $progress
    $script:installStatus = $lblStatus
    
    Write-Log "Instalacion iniciada" "info"
    
    try {
        # Validar installPath
        if ([string]::IsNullOrWhiteSpace($script:installPath)) {
            $script:installPath = "$env:USERPROFILE\mini-swg"
            Write-Log "installPath era nulo, usando valor por defecto: $script:installPath" "warning"
        }
        
        # Validar configIp
        if ($script:configIp -eq $null -or [string]::IsNullOrWhiteSpace($script:configIp.Text)) {
            $script:localIp = "127.0.0.1"
        } else {
            $script:localIp = $script:configIp.Text
        }
        
        # Validar configPass
        if ($script:configPass -eq $null -or [string]::IsNullOrWhiteSpace($script:configPass.Text)) {
            $script:configPass.Text = "miniswg123"
        }
        
        # Paso 1: Crear directorios
        $script:installStatus.Text = "Creando directorios..."
        $script:installProgress.Value = 10
        New-Item -ItemType Directory -Force -Path $script:installPath | Out-Null
        
        # Paso 2: Descargar código
        $script:installStatus.Text = "Descargando código fuente..."
        $script:installProgress.Value = 30
        if (-not (Test-Path "$script:installPath\.git")) {
            git clone --depth 1 "https://github.com/$REPO.git" "$script:installPath\temp" 2>$null
            Move-Item "$script:installPath\temp\*" "$script:installPath\" -Force 2>$null
            Remove-Item "$script:installPath\temp" -Recurse -Force 2>$null
        }
        
        # Paso 3: Dependencias Python
        $script:installStatus.Text = "Instalando dependencias Python..."
        $script:installProgress.Value = 50
        python -m pip install -q -r "$script:installPath\mini-swg\content-api\requirements.txt" 2>$null
        python -m pip install -q -r "$script:installPath\mini-swg\management-ui\requirements.txt" 2>$null
        python -m pip install -q mitmproxy 2>$null
        
        # Paso 4: Configurar .env
        $script:installStatus.Text = "Configurando entorno..."
        $script:installProgress.Value = 70
        $envFile = "$script:installPath\mini-swg\.env"
        if (Test-Path "$script:installPath\mini-swg\.env.example") {
            Copy-Item "$script:installPath\mini-swg\.env.example" $envFile
            $content = Get-Content $envFile -Raw
            $content = $content -replace '^GF_SERVER_ROOT_URL=.*', "GF_SERVER_ROOT_URL=http://$script:localIp:3000"
            $content = $content -replace '^GF_SECURITY_ADMIN_PASSWORD=.*', "GF_SECURITY_ADMIN_PASSWORD=$script:configPass.Text"
            $content | Set-Content $envFile
        }
        
        # Paso 5: Iniciar servicios
        $script:installStatus.Text = "Iniciando servicios..."
        $script:installProgress.Value = 90
        
        # Crear directorio de logs
        New-Item -ItemType Directory -Force -Path "$script:installPath\logs" | Out-Null
        
        Push-Location "$script:installPath\mini-swg\content-api"
        Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$script:installPath\logs\content-api.out.log" -RedirectStandardError "$script:installPath\logs\content-api.err.log" -WindowStyle Hidden
        Pop-Location
        
        Push-Location "$script:installPath\mini-swg\management-ui"
        Start-Process python -ArgumentList "app/main.py" -RedirectStandardOutput "$script:installPath\logs\management-ui.out.log" -RedirectStandardError "$script:installPath\logs\management-ui.err.log" -WindowStyle Hidden
        Pop-Location
        
        $script:installProgress.Value = 100
        $script:installStatus.Text = "¡Instalación completada!"
        $script:btnNext.Text = "Finalizar"
        $script:btnNext.Enabled = $true
        $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(34, 197, 94)
        Write-Log "Instalación completada" "success"
    } catch {
        $script:installStatus.Text = "Error: $($_.Exception.Message)"
        Write-LogFile "ERROR en instalación: $($_.Exception.Message)" "ERROR"
        $script:btnNext.Text = "Reintentar"
        $script:btnNext.Enabled = $true
        $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(239, 68, 68)
    }
}

function Show-Finish {
    $script:currentStep = 7
    $script:stepLabel.Text = "Paso 7 de 7: Finalizado"
    $script:btnBack.Enabled = $false
    $script:btnNext.Text = "Cerrar"
    $script:btnNext.Enabled = $true
    $script:btnNext.BackColor = [System.Drawing.Color]::FromArgb(34, 197, 94)
    
    $script:contentPanel.Controls.Clear()
    
    $lbl = New-Object System.Windows.Forms.Label
    $lbl.Location = New-Object System.Drawing.Point(20, 20)
    $lbl.Size = New-Object System.Drawing.Size(700, 40)
    $lbl.Text = "¡Mini-SWG esta instalado y funcionando!"
    $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 13, [System.Drawing.FontStyle]::Bold)
    $script:contentPanel.Controls.Add($lbl)
    
    $info = New-Object System.Windows.Forms.Label
    $info.Location = New-Object System.Drawing.Point(20, 70)
    $info.Size = New-Object System.Drawing.Size(700, 220)
    $info.Text = "Servicios disponibles:`n• Management UI: http://127.0.0.1:8082`n• Content API:   http://127.0.0.1:8000/health`n• DNS Proxy:     127.0.0.1:5353`n`nCarpeta de instalacion: $script:installPath`nLogs: $script:installPath\logs\`n`nProximos pasos:`n1. Configura el DNS de tus dispositivos a tu IP en puerto 5353`n2. Instala la CA raiz en cada dispositivo`n3. Abre http://127.0.0.1:8082 para gestion"
    $info.Font = New-Object System.Drawing.Font("Segoe UI", 10)
    $script:contentPanel.Controls.Add($info)
    
    Write-Log "Pagina de finalizacion cargada" "info"
}

# =============================================================================
# EVENTOS DE BOTONES
# =============================================================================

$script:btnNext.Add_Click({
    if ($script:isInstalling) { return }
    
    # En paso 1, verificar que se aceptaron los terminos
    if ($script:currentStep -eq 1) {
        # Buscar el checkbox de terminos en el panel
        $chkTerms = $null
        foreach ($ctrl in $script:contentPanel.Controls) {
            if ($ctrl.Name -eq "chkTerms") {
                $chkTerms = $ctrl
                break
            }
        }
        
        if ($chkTerms -ne $null -and -not $chkTerms.Checked) {
            Write-Log "DEBES ACEPTAR LOS TERMINOS Y CONDICIONES para continuar" "error"
            [System.Windows.Forms.MessageBox]::Show("Debes aceptar los terminos y condiciones (MIT License) para continuar.", "Terminos requeridos", [System.Windows.Forms.MessageBoxButtons]::OK, [System.Windows.Forms.MessageBoxIcon]::Warning)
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
            $script:form.Close()
        }
    }
    Write-Log "Paso $script:currentStep completado" "success"
})

$script:btnBack.Add_Click({
    if ($script:isInstalling) { return }
    $script:currentStep--
    switch ($script:currentStep) {
        1 { Show-Welcome }
        2 { Show-SystemCheck }
        3 { Show-InstallPath }
        4 { Show-Config }
    }
})

$script:btnCancel.Add_Click({
    if ($script:isInstalling) {
        $result = [System.Windows.Forms.MessageBox]::Show("¿Cancelar la instalacion?", "Confirmar", "YesNo", "Question")
        if ($result -eq "Yes") { $script:form.Close() }
    } else {
        $script:form.Close()
    }
})

# =============================================================================
# INICIAR
# =============================================================================
Show-Welcome
Write-Log "Instalador iniciado" "info"
[void]$script:form.ShowDialog()