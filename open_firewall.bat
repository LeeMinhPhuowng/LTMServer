@echo off
chcp 65001 >nul
echo Dang mo cong Windows Firewall cho LTM Judge Server (Radmin VPN / LAN)...
echo Luu y: Can chay file nay bang quyen Administrator (Run as administrator).
echo.

netsh advfirewall firewall delete rule name="LTMJudge-TCP" >nul 2>&1
netsh advfirewall firewall delete rule name="LTMJudge-UDP" >nul 2>&1

netsh advfirewall firewall add rule name="LTMJudge-TCP" dir=in action=allow protocol=TCP localport=1099,1100,2206,2207,2208,2209,8080
netsh advfirewall firewall add rule name="LTMJudge-UDP" dir=in action=allow protocol=UDP localport=2207,2208,2209

if errorlevel 1 (
    echo [LOI] Hay click chuot phai vao open_firewall.bat va chon "Run as administrator"!
) else (
    echo [OK] Da mo thanh cong cac cong:
    echo   - TCP: 1099, 1100 (RMI), 2206-2209 (TCP), 8080 (Web UI & SOAP)
    echo   - UDP: 2207-2209 (UDP)
)
pause
