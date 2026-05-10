@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo.
echo === 中草药复核 API（Uvicorn）===
echo 1. 请先在本终端执行:  activate 你的虚拟环境（例如 myenv）
echo 2. 本窗口在测试期间请保持打开；关闭窗口或按 Ctrl+C 会停止服务，手机/浏览器将立刻连不上。
echo 3. 本机先验证: http://127.0.0.1:8000/docs
echo 4. 手机/真机: 用 ipconfig 里「无线局域网适配器 WLAN」的 IPv4，例如 http://172.20.10.4:8000/docs
echo.

python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
echo.
echo 服务已退出。若未主动按 Ctrl+C，请查看上方是否有报错（如端口被占用）。
pause
