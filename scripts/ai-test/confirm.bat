@echo off
if "%PENDING%"=="" (
  echo 沒有 PENDING，請先執行 call book-test.bat t5.json
  echo 沒有 PENDING，請先執行 call book-test.bat t15.json
  exit /b 1
)
curl -s -w "\nHTTP %%{http_code}\n" -X POST http://localhost:8080/api/ai/bookings/%PENDING%/confirm -H "Authorization: Bearer %TOKEN%"