# 建立示範資料：一位病患（對應 Keycloak 帳號 patient01）與未來三天的排班。可重複執行。
if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; exit 2 }
$base = 'http://localhost:8080'
$tok = (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' `
  -Body @{ grant_type = 'password'; client_id = 'clinic-client'; username = 'staff01'; password = 'staff123' }).access_token

function Send-Json([string]$Path, $Obj) {
  $bytes = [Text.Encoding]::UTF8.GetBytes(($Obj | ConvertTo-Json -Compress))
  try {
    Invoke-RestMethod -Method Post -Uri "$base$Path" -Headers @{ Authorization = "Bearer $tok" } `
      -ContentType 'application/json; charset=utf-8' -Body $bytes | Out-Null
    return '新增'
  } catch {
    $code = [int]$_.Exception.Response.StatusCode
    if ($code -eq 400 -or $code -eq 500) { return "略過（可能已存在，HTTP $code）" }
    return "失敗（HTTP $code）"
  }
}

'病患 L123456789        : ' + (Send-Json '/api/patients' @{ idNumber = 'L123456789'; name = '測試病患'; phone = '0912345678'; birthDate = '1990-01-01'; gender = 'M'; username = 'patient01' })
foreach ($i in 1..3) {
  $d = (Get-Date).AddDays($i).ToString('yyyy-MM-dd')
  '排班 {0} 內科早診 : {1}' -f $d, (Send-Json '/api/schedules' @{ doctorId = 'D011'; doctorName = '王大明'; department = '內科'; workDate = $d; shiftType = 'MORNING'; maxPatients = 20 })
  '排班 {0} 外科午診 : {1}' -f $d, (Send-Json '/api/schedules' @{ doctorId = 'D012'; doctorName = '李小華'; department = '外科'; workDate = $d; shiftType = 'AFTERNOON'; maxPatients = 15 })
}