<# 
Mini-SWG v1.0.0 - Instalador Gráfico para Windows (Sin Docker)
Interfaz de usuario con Windows Forms para usuarios no técnicos.
#>

# =============================================================================
# MANEJO DE ERRORES Y LOGGING
# =============================================================================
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
Write-LogFile "PowerShell version: $($PSVersionTable.PSVersion)" "INFO"
Write-LogFile "Execution policy: $(Get-ExecutionPolicy)" "INFO"

try {
    Add-Type -AssemblyName System.Windows.Forms -ErrorAction Stop
    Write-LogFile "System.Windows.Forms cargado correctamente" "INFO"
} catch {
    Write-LogFile "ERROR cargando System.Windows.Forms: $($_.Exception.Message)" "ERROR"
}

try {
    Add-Type -AssemblyName System.Drawing -ErrorAction Stop
    Write-LogFile "System.Drawing cargado correctamente" "INFO"
} catch {
    Write-LogFile "ERROR cargando System.Drawing: $($_.Exception.Message)" "ERROR"
}

# =============================================================================
# FUNCIONES
# =============================================================================

function Write-Log {
    param([string]$Message, [string]$Type = "info")
    $timestamp = Get-Date -Format "HH:mm:ss"
    $color = switch ($Type) {
        "success" { [System.Drawing.Color]::FromArgb(52, 211, 153) }
        "error"   { [System.Drawing.Color]::FromArgb(248, 113, 113) }
        "warning" { [System.Drawing.Color]::FromArgb(251, 191, 36) }
        default   { [System.Drawing.Color]::FromArgb(96, 165, 250) }
    }
    if ($logBox) {
        $logBox.SelectionColor = $color
        $logBox.AppendText("[$timestamp] $Message`n")
        $logBox.SelectionStart = $logBox.Text.Length
        $logBox.ScrollToCaret()
    }
    Write-LogFile $Message $Type
}

# =============================================================================
# FORMULARIO PRINCIPAL
# =============================================================================

try {
    $form = New-Object System.Windows.Forms.Form
    $form.Text = "Mini-SWG v$VERSION - Instalador"
    $form.Size = New-Object System.Drawing.Size(700, 600)
    $form.StartPosition = "CenterScreen"
    $form.FormBorderStyle = "FixedSingle"
    $form.MaximizeBox = $false

    # Banner
    $banner = New-Object System.Windows.Forms.Label
    $banner.Location = New-Object System.Drawing.Point(20, 20)
    $banner.Size = New-Object System.Drawing.Size(640, 80)
    $banner.Text = @"
╔═══════════════════════════════════════════════════════════════╗
║  Mini-SWG v$VERSION - Secure Web Gateway                   ║
║  Protección anti-phishing personal - Zero Cost, Zero Cloud   ║
╚═══════════════════════════════════════════════════════════════╝
"@
    $banner.Font = New-Object System.Drawing.Font("Consolas", 9)
    $banner.ForeColor = [System.Drawing.Color]::FromArgb(37, 99, 235)
    $form.Controls.Add($banner)

    # Paso actual
    $stepLabel = New-Object System.Windows.Forms.Label
    $stepLabel.Location = New-Object System.Drawing.Point(20, 110)
    $stepLabel.Size = New-Object System.Drawing.Size(640, 25)
    $stepLabel.Text = "Paso 1 de 7: Bienvenida"
    $stepLabel.Font = New-Object System.Drawing.Font("Segoe UI", 10, [System.Drawing.FontStyle]::Bold)
    $form.Controls.Add($stepLabel)

    # Contenido
    $contentPanel = New-Object System.Windows.Forms.Panel
    $contentPanel.Location = New-Object System.Drawing.Point(20, 140)
    $contentPanel.Size = New-Object System.Drawing.Size(640, 320)
    $contentPanel.BorderStyle = "FixedSingle"
    $form.Controls.Add($contentPanel)

    # Log area
    $logBox = New-Object System.Windows.Forms.RichTextBox
    $logBox.Location = New-Object System.Drawing.Point(20, 470)
    $logBox.Size = New-Object System.Drawing.Size(640, 80)
    $logBox.ReadOnly = $true
    $logBox.BackColor = [System.Drawing.Color]::FromArgb(15, 23, 42)
    $logBox.ForeColor = [System.Drawing.Color]::FromArgb(226, 232, 240)
    $form.Controls.Add($logBox)

    # Botones
    $btnBack = New-Object System.Windows.Forms.Button
    $btnBack.Location = New-Object System.Drawing.Point(460, 560)
    $btnBack.Size = New-Object System.Drawing.Size(90, 30)
    $btnBack.Text = "< Atras"
    $btnBack.Enabled = $false
    $form.Controls.Add($btnBack)

    $btnNext = New-Object System.Windows.Forms.Button
    $btnNext.Location = New-Object System.Drawing.Point(560, 560)
    $btnNext.Size = New-Object System.Drawing.Size(100, 30)
    $btnNext.Text = "Siguiente >"
    $btnNext.UseVisualStyleBackColor = $true
    $form.Controls.Add($btnNext)

    $btnCancel = New-Object System.Windows.Forms.Button
    $btnCancel.Location = New-Object System.Drawing.Point(20, 560)
    $btnCancel.Size = New-Object System.Drawing.Size(90, 30)
    $btnCancel.Text = "Cancelar"
    $form.Controls.Add($btnCancel)

    # Variables de estado
    $currentStep = 1
    $installPath = "$env:USERPROFILE\mini-swg"
    $localIp = "127.0.0.1"
    $isInstalling = $false

    # =============================================================================
    # FUNCIONES DE PASO
    # =============================================================================

    function Show-Welcome {
        $stepLabel.Text = "Paso 1 de 7: Bienvenida"
        $btnNext.Enabled = $true
        $btnBack.Enabled = $false
        
        $contentPanel.Controls.Clear()
        
        $lbl = New-Object System.Windows.Forms.Label
        $lbl.Location = New-Object System.Drawing.Point(20, 20)
        $lbl.Size = New-Object System.Drawing.Size(600, 100)
        $lbl.Text = "Mini-SWG es un Secure Web Gateway personal que protege contra phishing, malware y robo de credenciales. Funciona en tu propio equipo sin costo mensual y sin depender de proveedores externos.`n`nRequisitos minimos: Windows 10/11, 4GB RAM, 10GB espacio libre."
        $contentPanel.Controls.Add($lbl)
        
        $chk = New-Object System.Windows.Forms.CheckBox
        $chk.Location = New-Object System.Drawing.Point(20, 130)
        $chk.Size = New-Object System.Drawing.Size(300, 20)
        $chk.Text = "Acepto los terminos y condiciones (MIT License)"
        $chk.Checked = $false
        $contentPanel.Controls.Add($chk)
        
        $global:acceptTerms = $chk
        
        $btnNext.Enabled = $false
        $chk.add_CheckStateChanged({
            $btnNext.Enabled = $global:acceptTerms.Checked
        })
    }

    function Show-SystemCheck {
        $stepLabel.Text = "Paso 2 de 7: Verificacion del Sistema"
        $btnBack.Enabled = $true
        $btnNext.Enabled = $true
        
        $contentPanel.Controls.Clear()
        
        $lbl = New-Object System.Windows.Forms.Label
        $lbl.Location = New-Object System.Drawing.Point(20, 20)
        $lbl.Size = New-Object System.Drawing.Size(600, 30)
        $lbl.Text = "Verificando componentes del sistema..."
        $contentPanel.Controls.Add($lbl)
        
        $list = New-Object System.Windows.Forms.ListBox
        $list.Location = New-Object System.Drawing.Point(20, 50)
        $list.Size = New-Object System.Drawing.Size(600, 200)
        $contentPanel.Controls.Add($list)
        
        # Verificar Python
        $py = Get-Command python -ErrorAction SilentlyContinue
        if (-not $py) { $py = Get-Command python3 -ErrorAction SilentlyContinue }
        if ($py) {
            $pyVersion = $py.Version
            $list.Items.Add("[OK] Python 3: $pyVersion")
            Write-Log "Python 3 detectado" "success"
        } else {
            $list.Items.Add("[X] Python 3 no encontrado - Requerido")
            Write-Log "Python 3 no encontrado" "error"
        }
        
        # Verificar Git
        if (Get-Command git -ErrorAction SilentlyContinue) {
            $gitVersion = git --version
            $list.Items.Add("[OK] Git: $gitVersion")
            Write-Log "Git detectado" "success"
        } else {
            $list.Items.Add("[!] Git no encontrado - Se usara descarga directa")
            Write-Log "Git no encontrado" "warning"
        }
        
        # Verificar Go
        if (Get-Command go -ErrorAction SilentlyContinue) {
            $goVersion = go version
            $list.Items.Add("[OK] Go: $goVersion")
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
    }

    function Show-InstallPath {
        $stepLabel.Text = "Paso 3 de 7: Carpeta de Instalacion"
        
        $contentPanel.Controls.Clear()
        
        $lbl = New-Object System.Windows.Forms.Label
        $lbl.Location = New-Object System.Drawing.Point(20, 20)
        $lbl.Size = New-Object System.Drawing.Size(600, 20)
        $lbl.Text = "Selecciona donde instalar Mini-SWG:"
        $contentPanel.Controls.Add($lbl)
        
        $txtPath = New-Object System.Windows.Forms.TextBox
        $txtPath.Location = New-Object System.Drawing.Point(20, 50)
        $txtPath.Size = New-Object System.Drawing.Size(500, 25)
        $txtPath.Text = $installPath
        $contentPanel.Controls.Add($txtPath)
        
        $btnBrowse = New-Object System.Windows.Forms.Button
        $btnBrowse.Location = New-Object System.Drawing.Point(530, 48)
        $btnBrowse.Size = New-Object System.Drawing.Size(90, 25)
        $btnBrowse.Text = "Examinar..."
        $contentPanel.Controls.Add($btnBrowse)
        
        $btnBrowse.Add_Click({
            $dlg = New-Object System.Windows.Forms.FolderBrowserDialog
            $dlg.Description = "Seleccionar carpeta de instalacion"
            $dlg.SelectedPath = $txtPath.Text
            if ($dlg.ShowDialog() -eq "OK") {
                $txtPath.Text = $dlg.SelectedPath
                $global:installPath = $dlg.SelectedPath
            }
        })
        
        $txtPath.Add_TextChanged({
            $global:installPath = $txtPath.Text
        })
    }

    function Show-Config {
        $stepLabel.Text = "Paso 4 de 7: Configuracion Inicial"
        
        $contentPanel.Controls.Clear()
        
        # IP
        $lblIp = New-Object System.Windows.Forms.Label
        $lblIp.Location = New-Object System.Drawing.Point(20, 20)
        $lblIp.Size = New-Object System.Drawing.Size(200, 20)
        $lblIp.Text = "IP del servidor:"
        $contentPanel.Controls.Add($lblIp)
        
        $txtIp = New-Object System.Windows.Forms.TextBox
        $txtIp.Location = New-Object System.Drawing.Point(20, 40)
        $txtIp.Size = New-Object System.Drawing.Size(200, 25)
        $txtIp.Text = $localIp
        $contentPanel.Controls.Add($txtIp)
        
        # Grafana password
        $lblPass = New-Object System.Windows.Forms.Label
        $lblPass.Location = New-Object System.Drawing.Point(20, 75)
        $lblPass.Size = New-Object System.Drawing.Size(200, 20)
        $lblPass.Text = "Contrasena de Grafana:"
        $contentPanel.Controls.Add($lblPass)
        
        $txtPass = New-Object System.Windows.Forms.TextBox
        $txtPass.Location = New-Object System.Drawing.Point(20, 95)
        $txtPass.Size = New-Object System.Drawing.Size(200, 25)
        $txtPass.Text = "miniswg123"
        $contentPanel.Controls.Add($txtPass)
        
        # Telegram
        $chkTg = New-Object System.Windows.Forms.CheckBox
        $chkTg.Location = New-Object System.Drawing.Point(20, 130)
        $chkTg.Size = New-Object System.Drawing.Size(200, 20)
        $chkTg.Text = "Habilitar alertas Telegram"
        $contentPanel.Controls.Add($chkTg)
        
        $txtTgToken = New-Object System.Windows.Forms.TextBox
        $txtTgToken.Location = New-Object System.Drawing.Point(20, 155)
        $txtTgToken.Size = New-Object System.Drawing.Size(300, 25)
        $txtTgToken.PlaceholderText = "Bot Token"
        $txtTgToken.Enabled = $false
        $contentPanel.Controls.Add($txtTgToken)
        
        $chkTg.Add_CheckStateChanged({ $txtTgToken.Enabled = $chkTg.Checked })
        
        # Guardar configuracion
        $global:configIp = $txtIp
        $global:configPass = $txtPass
        $global:configTg = $chkTg
        $global:configTgToken = $txtTgToken
    }

    function Show-Installing {
        $stepLabel.Text = "Paso 5 de 7: Instalando..."
        $btnBack.Enabled = $false
        $btnNext.Enabled = $false
        
        $contentPanel.Controls.Clear()
        
        $progress = New-Object System.Windows.Forms.ProgressBar
        $progress.Location = New-Object System.Drawing.Point(20, 100)
        $progress.Size = New-Object System.Drawing.Size(600, 30)
        $progress.Minimum = 0
        $progress.Maximum = 100
        $contentPanel.Controls.Add($progress)
        
        $lblStatus = New-Object System.Windows.Forms.Label
        $lblStatus.Location = New-Object System.Drawing.Point(20, 140)
        $lblStatus.Size = New-Object System.Drawing.Size(600, 25)
        $lblStatus.Text = "Iniciando instalacion..."
        $contentPanel.Controls.Add($lblStatus)
        
        $global:installProgress = $progress
        $global:installStatus = $lblStatus
        
        # Ejecutar instalacion en background
        $job = {
            param($path, $ip, $pass, $tg, $tgToken)
            
            try {
                # Paso 1: Crear directorio
                $script:installStatus.Text = "Creando directorios..."
                $script:installProgress.Value = 10
                New-Item -ItemType Directory -Force -Path $path | Out-Null
                
                # Paso 2: Descargar codigo
                $script:installStatus.Text = "Descargando codigo fuente..."
                $script:installProgress.Value = 30
                if (-not (Test-Path "$path\.git")) {
                    git clone --depth 1 "https://github.com/$using:REPO.git" "$path\temp" 2>$null
                    Move-Item "$path\temp\*" "$path\" -Force 2>$null
                    Remove-Item "$path\temp" -Recurse -Force 2>$null
                }
                
                # Paso 3: Dependencias Python
                $script:installStatus.Text = "Instalando dependencias Python..."
                $script:installProgress.Value = 50
                python -m pip install -q -r "$path\mini-swg\content-api\requirements.txt" 2>$null
                python -m pip install -q -r "$path\mini-swg\management-ui\requirements.txt" 2>$null
                python -m pip install -q mitmproxy 2>$null
                
                # Paso 4: Configurar .env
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
                
                # Paso 5: Iniciar servicios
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
        $runspace.SessionStateProxy.SetVariable("path", $installPath)
        $runspace.SessionStateProxy.SetVariable("ip", $localIp)
        $runspace.SessionStateProxy.SetVariable("pass", $global:configPass.Text)
        $runspace.SessionStateProxy.SetVariable("tg", $global:configTg.Checked)
        $runspace.SessionStateProxy.SetVariable("tgToken", $global:configTgToken.Text)
        $runspace.SessionStateProxy.SetVariable("REPO", $REPO)
        $runspace.SessionStateProxy.SetVariable("installProgress", $progress)
        $runspace.SessionStateProxy.SetVariable("installStatus", $lblStatus)
        $powershell = [powershell]::Create()
        $powershell.Runspace = $runspace
        $powershell.AddScript($job)
        $asyncResult = $powershell.BeginInvoke()
        
        # Timer para verificar progreso
        $timer = New-Object System.Windows.Forms.Timer
        $timer.Interval = 1000
        $timer.Add_Tick({
            if (-not $asyncResult.IsCompleted) {
                # Verificar si hay logs nuevos
            } else {
                $timer.Stop()
                try { $powershell.EndInvoke($asyncResult) } catch {}
                $powershell.Dispose()
                $runspace.Dispose()
                $btnNext.Text = "Finalizar"
                $btnNext.Enabled = $true
                Write-Log "Instalacion completada" "success"
            }
        })
        $timer.Start()
    }

    function Show-Finish {
        $stepLabel.Text = "Paso 7 de 7: Finalizado"
        $btnBack.Enabled = $false
        $btnNext.Text = "Cerrar"
        $btnNext.Enabled = $true
        
        $contentPanel.Controls.Clear()
        
        $lbl = New-Object System.Windows.Forms.Label
        $lbl.Location = New-Object System.Drawing.Point(20, 20)
        $lbl.Size = New-Object System.Drawing.Size(600, 40)
        $lbl.Text = "¡Mini-SWG esta instalado y funcionando!"
        $lbl.Font = New-Object System.Drawing.Font("Segoe UI", 12, [System.Drawing.FontStyle]::Bold)
        $contentPanel.Controls.Add($lbl)
        
        $info = New-Object System.Windows.Forms.Label
        $info.Location = New-Object System.Drawing.Point(20, 70)
        $info.Size = New-Object System.Drawing.Size(600, 150)
        $info.Text = "Servicios disponibles:`n• Management UI: http://127.0.0.1:8082`n• Content API:   http://127.0.0.1:8000/health`n• DNS Proxy:     127.0.0.1:5353`n`nCarpeta de instalacion: $installPath`nLogs: $installPath\logs\`n`nProximos pasos:`n1. Configura el DNS de tus dispositivos a tu IP en puerto 5353`n2. Instala la CA raiz en cada dispositivo`n3. Abre http://127.0.0.1:8082 para gestion"
        $contentPanel.Controls.Add($info)
    }

    # =============================================================================
    # EVENTOS DE BOTONES
    # =============================================================================

    $btnNext.Add_Click({
        if ($isInstalling) { return }
        
        switch ($currentStep) {
            1 { 
                if (-not $global:acceptTerms.Checked) {
                    Write-Log "Debes aceptar los terminos" "error"
                    return
                }
                $currentStep = 2
                Show-SystemCheck
            }
            2 { 
                $currentStep = 3
                Show-InstallPath
            }
            3 { 
                $currentStep = 4
                Show-Config
            }
            4 { 
                $localIp = $global:configIp.Text
                $currentStep = 5
                $isInstalling = $true
                Show-Installing
            }
            5 { 
                $currentStep = 6
                Show-Finish
            }
            6 { 
                $form.Close()
            }
        }
        Write-Log "Paso $currentStep completado" "success"
    })

    $btnBack.Add_Click({
        if ($isInstalling) { return }
        $currentStep--
        switch ($currentStep) {
            1 { Show-Welcome }
            2 { Show-SystemCheck }
            3 { Show-InstallPath }
            4 { Show-Config }
        }
    })

    $btnCancel.Add_Click({
        if ($isInstalling) {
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

} catch {
    Write-LogFile "ERROR CRITICO: $($_.Exception.Message)" "ERROR"
    Write-LogFile "StackTrace: $($_.ScriptStackTrace)" "ERROR"
    
    try {
        [System.Windows.Forms.MessageBox]::Show(
            "Error critico en el instalador: $($_.Exception.Message)`n`nRevisa el log en: $LOG_FILE",
            "Mini-SWG Installer - Error",
            [System.Windows.Forms.MessageBoxButtons]::OK,
            [System.Windows.Forms.MessageBoxIcon]::Error
        )
    } catch {}
}