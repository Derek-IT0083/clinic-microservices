@echo off
setlocal enabledelayedexpansion
echo [1/3] 清空向量庫
docker compose rm -sf chroma
docker volume rm clinic-microservices_chroma-data
docker compose up -d chroma
docker compose restart ai-service
echo [2/3] 等待 ai-service 啟動（約 60 秒）
timeout /t 60 /nobreak > NUL
echo [3/3] 重新入庫 knowledge 資料夾內的文件
for %%f in (knowledge\*.md knowledge\*.txt) do (
  call scripts\ai-test\get-token.bat staff01 staff123 > NUL
  echo 入庫 %%f
  curl -s -X POST http://localhost:8080/api/ai/knowledge/documents -H "Authorization: Bearer !TOKEN!" -F "file=@%%f"
  echo.
)