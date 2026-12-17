@echo off
set TOKEN=
for /f "usebackq delims=" %%t in (`powershell -NoProfile -Command "try { (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' -Body @{grant_type='password';client_id='clinic-client';username='%~1';password='%~2'}).access_token } catch { '' }"`) do set TOKEN=%%t
if "%TOKEN%"=="" (
  echo [FAIL] 取不到 Token，請確認 Keycloak 與帳密
) else (
  echo [OK] 已取得 %~1 的 Token
)