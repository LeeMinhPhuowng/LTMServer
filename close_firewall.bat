@echo off
chcp 65001 >nul
echo Dang dong cac cong Windows Firewall cua LTM Judge Server...
echo Luu y: Can chay file nay bang quyen Administrator (Run as administrator).
echo.

netsh advfirewall firewall delete rule name="LTMJudge-TCP"
netsh advfirewall firewall delete rule name="LTMJudge-UDP"

if errorlevel 1 (
    echo [LOI] Hay click chuot phai vao close_firewall.bat va chon "Run as administrator"!
) else (
    echo [OK] Da xoa thanh cong cac rule tuong lua LTMJudge-TCP va LTMJudge-UDP.
)
pause
