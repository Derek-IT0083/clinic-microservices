# 建立示範資料：一位病患（對應 Keycloak 帳號 patient01）與未來三天的排班。可重複執行。
if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; exit 2 }
$base = 'http://localhost:8080'
$tok = (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' `
  -Body @{ grant_type = 'password'; client_id = 'clinic-client'; username = 'staff01'; password = 'staff123' }).access_token
$h = @{ Authorization = "Bearer $tok" }

function Send-Json([string]$Path, $Obj) {
  $bytes = [Text.Encoding]::UTF8.GetBytes(($Obj | ConvertTo-Json -Compress))
  try {
    Invoke-RestMethod -Method Post -Uri "$base$Path" -Headers $h -ContentType 'application/json; charset=utf-8' -Body $bytes | Out-Null
    return '新增'
  } catch {
    $code = 0
    if ($_.Exception.Response) { $code = [int]$_.Exception.Response.StatusCode }
    return "失敗（HTTP $code）"
  }
}

# 病患：先查，已經存在就不新增
$existing = $null
try { $existing = Invoke-RestMethod -Uri "$base/api/patients/id-number/L123456789" -Headers $h } catch { }
if ($existing) {
  '病患 L123456789        : 已存在，略過'
} else {
  '病患 L123456789        : ' + (Send-Json '/api/patients' @{ idNumber = 'L123456789'; name = '測試病患'; phone = '0912345678'; birthDate = '1990-01-01'; gender = 'M'; username = 'patient01' })
}

# 排班：先查那一天有沒有同醫師、同診別的排班
foreach ($i in 1..3) {
  $d = (Get-Date).AddDays($i).ToString('yyyy-MM-dd')
  $day = @()
  try { $day = @(Invoke-RestMethod -Uri "$base/api/schedules?date=$d" -Headers $h | ForEach-Object { $_ }) } catch { }
  foreach ($s in @(
    @{ doctorId = 'D011'; doctorName = '王大明'; department = '內科'; shiftType = 'MORNING';   label = '內科早診'; max = 20 },
    @{ doctorId = 'D012'; doctorName = '李小華'; department = '外科'; shiftType = 'AFTERNOON'; label = '外科午診'; max = 15 })) {
    $has = @($day | Where-Object { $_.doctorId -eq $s.doctorId -and $_.shiftType -eq $s.shiftType }).Count -gt 0
    if ($has) {
      '排班 {0} {1} : 已存在，略過' -f $d, $s.label
    } else {
      '排班 {0} {1} : {2}' -f $d, $s.label, (Send-Json '/api/schedules' @{
        doctorId = $s.doctorId; doctorName = $s.doctorName; department = $s.department
        workDate = $d; shiftType = $s.shiftType; maxPatients = $s.max })
    }
  }
}