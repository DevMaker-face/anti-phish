@echo off
REM Mini-SWG v1.0.0 - Windows Batch Installer (100% Automático)
setlocal enabledelayedexpansion
SET VERSION=1.0.0
SET REPO=DevMaker-face/anti-phish
SET INSTALL_DIR=%ProgramFiles%\mini-swg

FOR /F "tokens=1,2 delims=#" %%a IN ('"prompt #$H#$E# & echo on & for %%b in (1) do rem"') DO SET "ESC=%%a"
SET "RED=%ESC%[0;31m" & SET "GREEN=%ESC%[0;32m" & SET "YELLOW=%ESC%[1;33m" & SET "BLUE=%ESC%[0;34m" & SET "CYAN=%ESC%[0;36m" & SET "NC=%ESC%[0m"
:LOG & echo %GREEN%[+]%NC% %* & GOTO :EOF
:WARN & echo %YELLOW%[!]%NC% %* & GOTO :EOF
:ERR & echo %RED%[-]%NC% %* & PAUSE & EXIT /B 1
:STEP & echo %CYAN%[→]%NC% %* & GOTO :EOF

:SHOW_BANNER
cls & echo %CYAN%╔═══════════════════════════════════════════════════════════════╗%NC% & echo %CYAN%║  Mini-SWG v%VERSION% - Windows Installer (100% Auto) ║%NC% & echo %CYAN%╚════════════════════════════════════════════════════════════════╝%NC% & GOTO :EOF

:CHECK_ADMIN
NET SESSION >nul 2>&1 || CALL :ERR "Ejecutar como Administrador"
CALL :LOG "Admin OK"
GOTO :EOF

:CHECK_HW
FOR /F "tokens=2" %%A IN ('wmic computersystem get TotalPhysicalMemory /value ^| find "="') DO SET /A RAM_GB=%%A/1024/1024/1024
FOR /F "tokens=2" %%A IN ('wmic cpu get NumberOfLogicalProcessors /value ^| find "="') DO SET CPU_CORES=%%A
FOR /F "tokens=3" %%A IN ('dir %SystemDrive% ^| find "bytes free"') DO SET FREE=%%A & SET FREE=%FREE:,=% & SET /A DISK_GB=%FREE%/1024/1024/1024
CALL :LOG "Hardware: %RAM_GB%GB RAM | %CPU_CORES% cores | %DISK_GB%GB libre"
IF %RAM_GB% LSS 4 CALL :WARN "RAM < 4GB"
IF %DISK_GB% LSS 10 CALL :WARN "Disco < 10GB"
GOTO :EOF

:INSTALL_DOCKER
CALL :STEP "Instalando Docker Desktop..."
WHERE docker >nul 2>&1 && CALL :LOG "Docker OK" && GOTO :EOF
SET URL=https://desktop.docker.com/win/main/amd64/Docker%20Desktop%20Installer.exe
SET INST=%TEMP%\DockerDesktopInstaller.exe
CALL :LOG "Descargando..." & powershell -c "iwr -Uri '%URL%' -OutFile '%INST%' -UseBasicParsing"
CALL :LOG "Instalando..." & START /WAIT "" "%INST%" install --quiet --accept-license --backend=wsl-2
DEL "%INST%" 2>nul & TIMEOUT /T 15 /NOBREAK >nul
WHERE docker >nul 2>&1 && CALL :LOG "Docker OK" || CALL :WARN "Reinicia terminal"
GOTO :EOF

:DOWNLOAD
CALL :STEP "Descargando release..."
IF NOT EXIST "%INSTALL_DIR%" MKDIR "%INSTALL_DIR%"
CD /D "%INSTALL_DIR%"
CALL :LOG "Descargando..." & powershell -c "iwr 'https://github.com/DevMaker-face/anti-phish/releases/latest/download/mini-swg-v%VERSION%.tar.gz' -OutFile 'mini-swg.tar.gz' -UseBasicParsing"
CALL :LOG "Extrayendo..." & tar -xzf mini-swg.tar.gz & CD mini-swg-v%VERSION%\mini-swg
CALL :LOG "Release en %CD%"
GOTO :EOF

:CONFIG_ENV
CALL :STEP "Configurando..."
IF NOT EXIST .env COPY .env.example .env & CALL :LOG ".env creado"
IF NOT EXIST "mitmproxy\ca" MKDIR "mitmproxy\ca"
SET CA_CERT=mitmproxy\ca\mitmproxy-ca.pem & SET CA_KEY=mitmproxy\ca\mitmproxy-ca-key.pem
IF NOT EXIST "%CA_CERT%" (
    CALL :LOG "Generando CA..."
    openssl req -x509 -newkey rsa:4096 -sha256 -days 3650 -nodes -keyout "%CA_KEY%" -out "%CA_CERT%" -subj "/CN=Mini-SWG Root CA/O=Mini-SWG/C=US" -addext "basicConstraints=critical,CA:true" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>nul
    openssl pkcs12 -export -in "%CA_CERT%" -inkey "%CA_KEY%" -out "mitmproxy\ca\mitmproxy-ca.p12" -passout pass: -name "Mini-SWG Root CA" 2>nul
    CALL :LOG "CA generada"
)
FOR /F "tokens=2 delims=[]" %%A IN ('ping -n 1 -4 %COMPUTERNAME% ^| find "Reply"') DO SET LOCAL_IP=%%A
SET LOCAL_IP=%LOCAL_IP: =%
IF DEFINED LOCAL_IP (powershell -c "(gc .env) -replace 'GF_SERVER_ROOT_URL=.*', 'GF_SERVER_ROOT_URL=http://%LOCAL_IP%:3000' | sc .env" & CALL :LOG "IP: %LOCAL_IP%")
GOTO :EOF

:CONFIG_LAN
CALL :STEP "Configurando LAN..."
(
echo .:53 {
echo     log; errors; health :8080; prometheus :9153; ready
echo     cache 300 { success 9984 300; denial 9984 60; prefetch 10 10%% 300 }
echo     forward . 1.1.1.1 8.8.8.8 9.9.9.9 { prefer_udp; max_fails 2; health_check 5s; policy sequential }
echo     loop; reload
echo }
echo.
echo .:8053 {
echo     log; errors; health :8081; prometheus :9154
echo     doh ./certs/server.pem ./certs/server.key { endpoint /dns-query }
echo     cache 300
echo     forward . 1.1.1.1 8.8.8.8 9.9.9.9; loop; reload
echo }
) > coredns\Corefile
IF NOT EXIST "coredns\certs" MKDIR "coredns\certs"
IF NOT EXIST "coredns\certs\server.pem" openssl req -x509 -newkey rsa:2048 -nodes -days 365 -keyout coredns\certs\server.key -out coredns\certs\server.pem -subj "/CN=mini-swg.local" -addext "subjectAltName=DNS:mini-swg.local,IP:127.0.0.1,IP:%LOCAL_IP%" 2>nul
(
echo version: '3.8'
echo services:
echo   coredns:
echo     ports: ["53:53/udp","53:53/tcp","8053:8053"]
echo     cap_add: [NET_BIND_SERVICE]
echo     sysctls: [net.ipv4.ip_unprivileged_port_start=0]
echo   mitmproxy:
echo     ports: ["8080:8080","8081:8081"]
echo     environment: [MITMPROXY_CA_DIR=/home/mitmproxy/.mitmproxy]
echo   dns-proxy:
echo     ports: ["5353:5353/udp","5353:5353/tcp"]
echo     cap_add: [NET_BIND_SERVICE]
echo   grafana:
echo     environment: [GF_SERVER_ROOT_URL=http://%LOCAL_IP%:3000, GF_SERVER_DOMAIN=%LOCAL_IP%]
echo   prometheus:
echo     command: ['--config.file=/etc/prometheus/prometheus.yml','--storage.tsdb.path=/prometheus','--storage.tsdb.retention.time=30d','--web.enable-lifecycle','--web.listen-address=0.0.0.0:9090']
echo   grafana:
echo     environment: [GF_SERVER_ROOT_URL=http://%LOCAL_IP%:3000, GF_SERVER_DOMAIN=%LOCAL_IP%, GF_SERVER_HTTP_ADDR=0.0.0.0, GF_SERVER_HTTP_PORT=3000]
echo   alertmanager:
echo     command: ['--config.file=/etc/alertmanager/config.yml','--storage.path=/alertmanager','--web.listen-address=0.0.0.0:9093','--web.external-url=http://%LOCAL_IP%:9093']
echo   loki: { command: '-config.file=/etc/loki/local-config.yaml -target=all' }
echo   promtail: { volumes: ['/var/log:/var/log:ro', './mitmproxy:/var/log/mitmproxy:ro'] }
) > docker-compose.override.yml
CALL :LOG "Config LAN aplicada"
GOTO :EOF

:CREATE_SHORTCUTS
CALL :STEP "Creando miniswg.bat..."
(
echo @echo off
echo CD /D "%CD%"
echo IF "%%1"=="" GOTO STATUS
echo IF /I "%%1"=="start" docker-compose up -d & GOTO END
echo IF /I "%%1"=="stop" docker-compose down & GOTO END
echo IF /I "%%1"=="restart" docker-compose restart & GOTO END
echo IF /I "%%1"=="logs" docker-compose logs -f %%2 & GOTO END
echo IF /I "%%1"=="status" docker-compose ps & GOTO END
echo IF /I "%%1"=="update" git pull ^&^& docker-compose pull ^&^& docker-compose up -d --build & GOTO END
echo IF /I "%%1"=="clean" docker-compose down -v --remove-orphans & GOTO END
echo IF /I "%%1"=="test" (echo Testing DNS... ^& nslookup google.com 127.0.0.1 ^& echo Testing Proxy... ^& curl -s -x http://127.0.0.1:8080 http://httpbin.org/get ^& echo Testing API... ^& curl -s http://127.0.0.1:8000/health ^& echo Testing Alerting... ^& .\scripts\test-alerting.sh telegram ^& GOTO END)
echo :STATUS & echo docker-compose ps & echo :END
) > "%USERPROFILE%\miniswg.bat"
SETX PATH "%PATH%;%USERPROFILE%" >nul
CALL :LOG "miniswg.bat creado"
GOTO :EOF

:FIREWALL
CALL :STEP "Firewall..."
FOR %%R IN ("Mini-SWG DNS UDP;53;UDP" "Mini-SWG DNS TCP;53;TCP" "Mini-SWG DoH;8053;TCP" "Mini-SWG Proxy;8080;TCP" "Mini-SWG Proxy UI;8081;TCP" "Mini-SWG Grafana;3000;TCP" "Mini-SWG Prometheus;9090;TCP" "Mini-SWG Alertmanager;9093;TCP") DO (
    FOR /F "tokens=1-3 delims=;" %%A IN ("%%R") DO IF NOT DEFINED %%A (New-NetFirewallRule -DisplayName "%%A" -Dir In -Action Allow -Protocol %%C -LocalPort %%B -Profile Any 2>nul & CALL :LOG "FW: %%A (%%C/%%B)")
)
CALL :LOG "Firewall OK"
GOTO :EOF

:START_STACK
CALL :STEP "Iniciando stack..."
docker-compose up -d & TIMEOUT /T 15 /NOBREAK >nul
SET SERVICES=redis opa coredns dns-proxy mitmproxy content-api threat-sync prometheus grafana loki promtail alertmanager
SET FAILED=0
FOR %%S IN (%SERVICES%) DO (docker-compose ps %%S | FIND "Up" >nul && CALL :LOG "  [OK] %%S" || (CALL :WARN "  [FAIL] %%S" & SET /A FAILED+=1))
IF %FAILED% EQU 0 (CALL :LOG "Todos OK") ELSE (CALL :WARN "%FAILED% fallaron")
GOTO :EOF

:VERIFY
CALL :STEP "Verificando..."
nslookup google.com 127.0.0.1 >nul 2>&1 && CALL :LOG "  [OK] DNS" || CALL :WARN "  [FAIL] DNS"
curl -s -x http://127.0.0.1:8080 http://httpbin.org/get --max-time 10 | FIND "origin" >nul && CALL :LOG "  [OK] Proxy" || CALL :WARN "  [FAIL] Proxy"
curl -s http://127.0.0.1:8000/health --max-time 5 | FIND "healthy" >nul && CALL :LOG "  [OK] API" || CALL :WARN "  [FAIL] API"
curl -s http://127.0.0.1:3000/api/health --max-time 5 | FIND "ok" >nul && CALL :LOG "  [OK] Grafana" || CALL :WARN "  [FAIL] Grafana"
GOTO :EOF

:PRINT_FINAL
ECHO. & ECHO %GREEN%==========================================%NC% & ECHO %GREEN%  Mini-SWG INSTALADO%NC% & ECHO %GREEN%==========================================%NC%
ECHO %BLUE%Grafana:%NC% http://%LOCAL_IP%:3000 (admin/miniswg123)
ECHO %BLUE%Proxy:%NC% %LOCAL_IP%:8080 | %BLUE%DNS:%NC% %LOCAL_IP%:5353
ECHO %BLUE%Gestion:%NC% miniswg.bat start^|stop^|restart^|logs^|status^|update^|test
ECHO %YELLOW%Editar:%NC% notepad .env ^& notepad mitmproxy\config.yaml
ECHO %GREEN%==========================================%NC%
GOTO :EOF

:MAIN
CALL :SHOW_BANNER & CALL :CHECK_ADMIN
CALL :CHECK_HW
SET /P CONF="Continuar? (y/N) " & IF /I "!CONF!" NEQ "y" IF /I "!CONF!" NEQ "Y" EXIT /B 0
CALL :INSTALL_DOCKER & CALL :DOWNLOAD & CALL :CONFIG_ENV & CALL :CONFIG_LAN & CALL :CREATE_SHORTCUTS & CALL :FIREWALL & CALL :START_STACK & CALL :VERIFY & CALL :PRINT_FINAL
GOTO :EOF
CALL :MAIN
