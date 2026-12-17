@echo off
echo === 1 重啟 ===
docker compose restart chroma ai-service
timeout /t 45 /nobreak > NUL
powershell -NoProfile -ExecutionPolicy Bypass -File scoresk.ps1 2 q5 q3 q6
echo === 2 刪除 chroma 容器（volume 保留） ===
docker compose rm -sf chroma
docker compose up -d chroma
docker compose restart ai-service
timeout /t 45 /nobreak > NUL
powershell -NoProfile -ExecutionPolicy Bypass -File scoresk.ps1 2 q5 q3 q6
echo === 3 整套 down / up（不加 -v） ===
docker compose down
docker compose up -d
timeout /t 90 /nobreak > NUL
powershell -NoProfile -ExecutionPolicy Bypass -File scoresk.ps1 2 q5 q3 q6