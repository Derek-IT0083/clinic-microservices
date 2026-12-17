@echo off
set PENDING=
call get-token.bat patient01 patient123
curl -s --max-time 300 -X POST http://localhost:8080/api/ai/chat -H "Authorization: Bearer %TOKEN%" -H "Content-Type: application/json; charset=utf-8" -d @%1 > resp.json
echo ---- 回應 ----
type resp.json
echo.
for /f "usebackq delims=" %%i in (`powershell -NoProfile -Command "$j = Get-Content resp.json -Raw -Encoding UTF8 | ConvertFrom-Json; if ($j.pendingBookings.Count -gt 0) { $j.pendingBookings[0].pendingId }"`) do set PENDING=%%i
if "%PENDING%"=="" (
  echo [沒有待確認掛號] 模型沒有建立掛號，不要執行 confirm
) else (
  echo [取得 UUID] %PENDING%
)