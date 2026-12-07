@echo off
REM Mini-SWG v1.0.0 - Windows Batch Installer
REM Instala Docker, descarga release, configura y deja el sistema funcionando

setlocal enabledelayedexpansion

SET VERSION=1.0.0
SET REPO=DevMaker-face/anti-phish
SET INSTALL_DIR=%ProgramFiles%\mini-swg
SET RELEASE_URL=https://github.com/%REPO%/releases/latest/download/mini-swg-v%VERSION%.tar.gz

REM Colors
FOR /F "tokens=1,2 delims=#" %%a IN ('"prompt #$H#$E# & echo on & for %%b in (1) do rem"') DO (
    SET "ESC=%%a"
)
SET "RED=%ESC%[0;31m"
SET "GREEN=%ESC%[0;32m"
SET "YELLOW=%ESC%[1;33m"
SET "BLUE=%ESC%[0;34m"
SET "CYAN=%ESC%[0;36m"
SET "NC=%ESC%[0m"

REM Helper functions
:LOG
echo %GREEN%[+]%NC% %*
GOTO :EOF

:WARN
echo %YELLOW%[!]%NC% %*
GOTO :EOF

:ERR
echo %RED%[-]%NC% %*
PAUSE
EXIT /B 1

:INFO
echo %BLUE%[i]%NC% %*
GOTO :EOF

:STEP
echo %CYAN%[->]%NC% %*
GOTO :EOF

:SHOW_BANNER
cls
echo %CYAN%
echo ╔═══════════════════════════════════════════════════════════════╗
echo ║           Mini-SWG v1.0.0 - Windows Installer                ║
echo ║      Personal Secure Web Gateway - Zero Cost, Zero Cloud     ║
echo ╚═══════════════════════════════════════════════════════════════╝
echo %NC%
GOTO :EOF

:CHECK_ADMIN
NET SESSION >nul 2>&1
IF %ERRORLEVEL% NEQ 0 (
    CALL :ERR "Ejecutar como Administrador (click derecho -> Run as Administrator)"
)
CALL :LOG "Ejecutando como Administrador"
GOTO :EOF

:CHECK_WINDOWS
FOR /F "tokens=2 delims=[]" %%A IN ('VER') DO SET WIN_VER=%%A
CALL :LOG "Windows detectado: %WIN_VER%"
GOTO :EOF

:CHECK_HARDWARE
FOR /F "tokens=2" %%A IN ('wmic computersystem get TotalPhysicalMemory /value ^| find "="') DO SET RAM_BYTES=%%A
SET /A RAM_GB=%RAM_BYTES%/1024/1024/1024
FOR /F "tokens=2" %%A IN ('wmic cpu get NumberOfLogicalProcessors /value ^| find "="') DO SET CPU_CORES=%%A
FOR /F "tokens=3" %%A IN ('dir %SystemDrive% ^| find "bytes free"') DO SET FREE_BYTES=%%A
SET FREE_BYTES=%FREE_BYTES:,=%
SET /A DISK_GB=%FREE_BYTES%/1024/1024/1024

CALL :LOG "Hardware: %RAM_GB%GB RAM | %CPU_CORES% cores | %DISK_GB%GB libre"
IF %RAM_GB% LSS 4 CALL :WARN "RAM < 4GB. Recomendado: 4GB+"
IF %DISK_GB% LSS 10 CALL :WARN "Disco < 10GB libre. Necesario: 10GB+"
GOTO :EOF

:INSTALL_DOCKER
CALL :STEP "Instalando Docker Desktop..."

WHERE docker >nul 2>&1
IF %ERRORLEVEL% EQU 0 (
    CALL :LOG "Docker ya instalado"
    docker --version
) ELSE (
    CALL :INFO "Descargando Docker Desktop Installer..."
    SET DOCKER_INSTALLER=%TEMP%\DockerDesktopInstaller.exe
    powershell -Command "Invoke-WebRequest -Uri 'https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe' -OutFile '%DOCKER_INSTALLER%'"
    
    CALL :INFO "Instalando Docker Desktop (silencioso)..."
    START /WAIT "" "%DOCKER_INSTALLER%" install --quiet --accept-license --backend=wsl-2
    
    DEL "%DOCKER_INSTALLER%" 2>nul
    
    CALL :LOG "Docker Desktop instalado. Reiniciando Docker..."
    powershell -Command "Restart-Service docker"
    TIMEOUT /T 10 /NOBREAK >nul
)

WHERE docker-compose >nul 2>&1
IF %ERRORLEVEL% NEQ 0 (
    CALL :WARN "docker-compose no en PATH. Docker Desktop lo incluye como 'docker compose'."
)

CALL :LOG "Docker listo"
GOTO :EOF

:DOWNLOAD_RELEASE
CALL :STEP "Descargando Mini-SWG v%VERSION%..."

IF NOT EXIST "%INSTALL_DIR%" MKDIR "%INSTALL_DIR%"
CD /D "%INSTALL_DIR%"

CALL :INFO "Descargando release..."
powershell -Command "Invoke-WebRequest -Uri '%RELEASE_URL%' -OutFile 'mini-swg.tar.gz' -UseBasicParsing"

CALL :INFO "Extrayendo..."
tar -xzf mini-swg.tar.gz
CD mini-swg-v%VERSION%\mini-swg

CALL :LOG "Release extraído en %CD%"
GOTO :EOF

:CONFIGURE_ENV
CALL :STEP "Configurando entorno..."

IF NOT EXIST ".env" (
    COPY .env.example .env
    CALL :LOG ".env creado desde template"
) ELSE (
    CALL :LOG ".env ya existe"
)

REM Generar CA para mitmproxy
IF NOT EXIST "mitmproxy\ca" MKDIR "mitmproxy\ca"
SET CA_CERT=mitmproxy\ca\mitmproxy-ca.pem
SET CA_KEY=mitmproxy\ca\mitmproxy-ca-key.pem

IF NOT EXIST "%CA_CERT%" (
    CALL :INFO "Generando certificados CA..."
    openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes ^
        -keyout "%CA_KEY%" -out "%CA_CERT%" ^
        -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" ^
        -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>nul
    
    openssl pkcs12 -export -in "%CA_CERT%" -inkey "%CA_KEY%" ^
        -out "mitmproxy\ca\mitmproxy-ca.p12" -passout pass: -name "Mini-SWG Root CA" 2>nul
    
    CALL :LOG "CA generada en %CA_CERT%"
)

REM Detectar IP local
FOR /F "tokens=2 delims=[]" %%A IN ('ping -n 1 -4 %COMPUTERNAME% ^| find "Reply"') DO SET LOCAL_IP=%%A
SET LOCAL_IP=%LOCAL_IP: =%
IF DEFINED LOCAL_IP (
    powershell -Command "(Get-Content .env) -replace 'GF_SERVER_ROOT_URL=.*', 'GF_SERVER_ROOT_URL=http://%LOCAL_IP%:3000' | Set-Content .env"
    CALL :LOG "IP local detectada: %LOCAL_IP%"
)

GOTO :EOF

:CONFIGURE_LAN
CALL :STEP "Configurando para red local..."

REM Corefile para LAN
(
echo .:53 {
echo     log
echo     errors
echo     health :8080
echo     prometheus :9153
echo     ready
echo     
echo     cache 300 {
echo         success 9984 300
echo         denial 9984 60
echo         prefetch 10 10%% 300
echo     }
echo     
echo     forward . 1.1.1.1 8.8.8.8 9.9.9.9 {
echo         prefer_udp
echo         max_fails 2
echo         health_check 5s
echo         policy sequential
echo     }
echo     
echo     loop
echo     reload
echo }
echo.
echo # DoH en puerto 8053
echo .:8053 {
echo     log
echo     errors
echo     health :8081
echo     prometheus :9154
echo     
echo     doh ./certs/server.pem ./certs/server.key {
echo         endpoint /dns-query
echo     }
echo     
echo     cache 300
echo     forward . 1.1.1.1 8.8.8.8 9.9.9.9
echo     loop
echo     reload
echo }
) > coredns\Corefile

REM Certificados DoH
IF NOT EXIST "coredns\certs" MKDIR "coredns\certs"
IF NOT EXIST "coredns\certs\server.pem" (
    openssl req -x509 -newkey rsa:2048 -nodes -days 365 ^
        -keyout coredns\certs\server.key -out coredns\certs\server.pem ^
        -subj "/CN=mini-swg.local" ^
        -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:%LOCAL_IP%" 2>nul
)

REM Docker Compose override para LAN
(
echo version: '3.8'
echo.
echo services:
echo   coredns:
echo     ports:
echo       - "53:53/udp"
echo       - "53:53/tcp"
echo       - "8053:8053"
echo     cap_add:
echo       - NET_BIND_SERVICE
echo     sysctls:
echo       - net.ipv4.ip_unprivileged_port_start=0
echo.
echo   mitmproxy:
echo     ports:
echo       - "8080:8080"
echo       - "8081:8081"
echo     environment:
echo       - MITMPROXY_CA_DIR=/home/mitmproxy/.mitmproxy
echo.
echo   dns-proxy:
echo     ports:
echo       - "5353:5353/udp"
echo       - "5353:5353/tcp"
echo     cap_add:
echo       - NET_BIND_SERVICE
echo.
echo   grafana:
echo     environment:
echo       - GF_SERVER_ROOT_URL=http://%LOCAL_IP%:3000
echo       - GF_SERVER_DOMAIN=%LOCAL_IP%
echo.
echo   prometheus:
echo     command:
echo       - '--config.file=/etc/prometheus/prometheus.yml'
echo       - '--storage.tsdb.path=/prometheus'
echo       - '--storage.tsdb.retention.time=30d'
echo       - '--web.enable-lifecycle'
echo       - '--web.listen-address=0.0.0.0:9090'
echo.
echo   grafana:
echo     environment:
echo       - GF_SERVER_ROOT_URL=http://%LOCAL_IP%:3000
echo       - GF_SERVER_DOMAIN=%LOCAL_IP%
echo       - GF_SERVER_HTTP_ADDR=0.0.0.0
echo       - GF_SERVER_HTTP_PORT=3000
echo.
echo   alertmanager:
echo     command:
echo       - '--config.file=/etc/alertmanager/config.yml'
echo       - '--storage.path=/alertmanager'
echo       - '--web.listen-address=0.0.0.0:9093'
echo       - '--web.external-url=http://%LOCAL_IP%:9093'
echo.
echo   loki:
echo     command: -config.file=/etc/loki/local-config.yaml -target=all
echo.
echo   promtail:
echo     volumes:
echo       - /var/log:/var/log:ro
echo       - ./mitmproxy:/var/log/mitmproxy:ro
) > docker-compose.override.yml

CALL :LOG "Configuración LAN aplicada"
GOTO :EOF

:CREATE_SHORTCUTS
CALL :STEP "Creando accesos directos..."

REM miniswg.bat en PATH
(
echo @echo off
echo REM Mini-SWG Management
echo.
echo CD /D "%CD%"
echo.
echo IF "%1"=="" GOTO STATUS
echo.
echo IF /I "%%1"=="start" docker-compose up -d ^& GOTO END
echo IF /I "%%1"=="stop" docker-compose down ^& GOTO END
echo IF /I "%%1"=="restart" docker-compose restart ^& GOTO END
echo IF /I "%%1"=="logs" docker-compose logs -f %%2 ^& GOTO END
echo IF /I "%%1"=="status" docker-compose ps ^& GOTO END
echo IF /I "%%1"=="update" git pull ^&^& docker-compose pull ^&^& docker-compose up -d --build ^& GOTO END
echo IF /I "%%1"=="clean" docker-compose down -v --remove-orphans ^& GOTO END
echo IF /I "%%1"=="test" (^
echo     echo Testing DNS...^
echo     nslookup google.com 127.0.0.1^
echo     echo Testing Proxy...^
echo     curl -s -x http://127.0.0.1:8080 http://httpbin.org/get^
echo     echo Testing API...^
echo     curl -s http://127.0.0.1:8000/health^
echo     echo Testing Alerting...^
echo     .\scripts\test-alerting.sh telegram^
echo     ^& GOTO END
echo )
echo.
echo :STATUS
echo docker-compose ps
echo.
echo :END
) > "%USERPROFILE%\miniswg.bat"

REM Añadir al PATH del usuario
SETX PATH "%PATH%;%USERPROFILE%" >nul

CALL :LOG "Comando 'miniswg.bat' creado en %USERPROFILE%"
GOTO :EOF

:CONFIGURE_FIREWALL
CALL :STEP "Configurando Firewall de Windows..."

REM Permitir puertos necesarios
netsh advfirewall firewall add rule name="Mini-SWG DNS" dir=in action=allow protocol=UDP localport=53 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG DNS TCP" dir=in action=allow protocol=TCP localport=53 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG DoH" dir=in action=allow protocol=TCP localport=8053 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG Proxy" dir=in action=allow protocol=TCP localport=8080 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG Proxy UI" dir=in action=allow protocol=TCP localport=8081 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG Grafana" dir=in action=allow protocol=TCP localport=3000 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG Prometheus" dir=in action=allow protocol=TCP localport=9090 profile=any >nul 2>&1
netsh advfirewall firewall add rule name="Mini-SWG Alertmanager" dir=in action=allow protocol=TCP localport=9093 profile=any >nul 2>&1

CALL :LOG "Reglas de firewall añadidas"
GOTO :EOF

:START_STACK
CALL :STEP "Iniciando stack Mini-SWG..."

docker-compose up -d

CALL :INFO "Esperando servicios..."
TIMEOUT /T 15 /NOBREAK >nul

SET SERVICES=redis opa coredns dns-proxy mitmproxy content-api threat-sync prometheus grafana loki promtail alertmanager
SET FAILED=0

FOR %%S IN (%SERVICES%) DO (
    docker-compose ps %%S | FIND "Up" >nul
    IF !ERRORLEVEL! EQU 0 (
        CALL :LOG "  [OK] %%S"
    ) ELSE (
        CALL :WARN "  [FAIL] %%S - revisa: docker-compose logs %%S"
        SET /A FAILED+=1
    )
)

IF %FAILED% EQU 0 (
    CALL :LOG "Todos los servicios iniciados correctamente"
) ELSE (
    CALL :WARN "%FAILED% servicios con problemas"
)
GOTO :EOF

:VERIFY
CALL :STEP "Verificando instalación..."

REM Test DNS
nslookup google.com 127.0.0.1 >nul 2>&1
IF %ERRORLEVEL% EQU 0 (CALL :LOG "  [OK] DNS Proxy: Resolviendo") ELSE (CALL :WARN "  [FAIL] DNS Proxy: No resuelve")

REM Test Proxy
curl -s -x http://127.0.0.1:8080 http://httpbin.org/get --max-time 10 | FIND "origin" >nul
IF %ERRORLEVEL% EQU 0 (CALL :LOG "  [OK] TLS Proxy: Funcionando") ELSE (CALL :WARN "  [FAIL] TLS Proxy: No responde")

REM Test API
curl -s http://127.0.0.1:8000/health --max-time 5 | FIND "healthy" >nul
IF %ERRORLEVEL% EQU 0 (CALL :LOG "  [OK] Content API: Healthy") ELSE (CALL :WARN "  [FAIL] Content API: No responde")

REM Test Grafana
curl -s http://127.0.0.1:3000/api/health --max-time 5 | FIND "ok" >nul
IF %ERRORLEVEL% EQU 0 (CALL :LOG "  [OK] Grafana: OK") ELSE (CALL :WARN "  [FAIL] Grafana: No responde")

GOTO :EOF

:PRINT_FINAL
SET LOCAL_IP=%LOCAL_IP%
IF NOT DEFINED LOCAL_IP FOR /F "tokens=2 delims=[]" %%A IN ('ping -n 1 -4 %COMPUTERNAME% ^| find "Reply"') DO SET LOCAL_IP=%%A
SET LOCAL_IP=%LOCAL_IP: =%

ECHO.
ECHO %GREEN%==========================================%NC%
ECHO %GREEN%  Mini-SWG v%VERSION% INSTALADO Y FUNCIONANDO%NC%
ECHO %GREEN%==========================================%NC%
ECHO.
ECHO %BLUE%Accesos Web:%NC%
ECHO   Grafana:        http://%LOCAL_IP%:3000 (admin/miniswg123)
ECHO   Prometheus:     http://%LOCAL_IP%:9090
ECHO   Alertmanager:   http://%LOCAL_IP%:9093
ECHO   mitmproxy UI:   http://%LOCAL_IP%:8081
ECHO   Content API:    http://%LOCAL_IP%:8000/docs
ECHO   OPA:            http://%LOCAL_IP%:8181
ECHO.
ECHO %BLUE%Proxy Configuration:%NC%
ECHO   HTTP/HTTPS:     %LOCAL_IP%:8080
ECHO   DNS:            %LOCAL_IP%:5353
ECHO   DoH:            https://%LOCAL_IP%:8053/dns-query
ECHO.
ECHO %BLUE%CA Certificate:%NC%
ECHO   %CD%\mitmproxy\ca\mitmproxy-ca.pem
ECHO   %CD%\mitmproxy\ca\mitmproxy-ca.p12
ECHO.
ECHO %BLUE%Gestion:%NC%
ECHO   miniswg.bat start^|stop^|restart^|logs^|status^|update^|test
ECHO.
ECHO %YELLOW%PASOS PENDIENTES (OBLIGATORIOS):%NC%
ECHO   1. Edita credenciales alertas:
ECHO      notepad %CD%\.env
ECHO.
ECHO   2. Anade TUS bancos a pinning exceptions:
ECHO      notepad %CD%\mitmproxy\config.yaml
ECHO.
ECHO   3. Importa CA en tus dispositivos:
ECHO      Windows: Import-Certificate -FilePath mitmproxy-ca.pem -CertStoreLocation Cert:\LocalMachine\Root
ECHO      Linux:   sudo cp mitmproxy\ca\mitmproxy-ca.pem /usr/local/share/ca-certificates/ ^& update-ca-certificates
ECHO      macOS:   sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain mitmproxy-ca.pem
ECHO.
ECHO   4. Configura proxy en dispositivos:
ECHO      HTTP/HTTPS Proxy: %LOCAL_IP%:8080
ECHO      DNS: %LOCAL_IP%:5353
ECHO.
ECHO   5. Verifica funcionamiento:
ECHO      miniswg.bat test
ECHO.
ECHO %GREEN%==========================================%NC%

GOTO :EOF

:MAIN
CALL :SHOW_BANNER
CALL :CHECK_ADMIN
CALL :CHECK_WINDOWS
CALL :CHECK_HARDWARE

SET /P CONFIRM="Continuar instalacion? (y/N) "
IF /I "!CONFIRM!" NEQ "y" IF /I "!CONFIRM!" NEQ "Y" EXIT /B 0

CALL :INSTALL_DOCKER
CALL :DOWNLOAD_RELEASE
CALL :CONFIGURE_ENV
CALL :CONFIGURE_LAN
CALL :CREATE_SHORTCUTS
CALL :CONFIGURE_FIREWALL
CALL :START_STACK
CALL :VERIFY
CALL :PRINT_FINAL

GOTO :EOF

CALL :MAIN
