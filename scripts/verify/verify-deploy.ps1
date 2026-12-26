# 部署驗證：在「全新 clone」的專案根目錄執行。
# 啟動整套環境 -> 健康檢查 -> 煙霧測試 -> down/up 驗證持久化 -> 輸出驗證紀錄
param(
  [switch]$Cleanup,
  [int]$HealthTimeoutSec = 900,
  [string]$OutFile = 'docs\verification\deploy-record.md'
)
$ErrorActionPreference = 'Continue'

if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; exit 2 }
if (-not (Test-Path 'docker-compose.yml')) { Write-Host '請在專案根目錄執行'; exit 2 }

$taken = @(docker ps -a --format '{{.Names}}' 2>$null | Where-Object { $_ -like 'clinic-*' })
if ($taken.Count -gt 0) {
  Write-Host ('已有同名容器：' + ($taken -join ', '))
  Write-Host '請先在原本的專案資料夾執行 docker compose down（不加 -v），再回來執行這個腳本'
  exit 2
}

$proj = ((Split-Path -Leaf (Get-Location).Path).ToLower()) -replace '[^a-z0-9_-]', ''
$checks = New-Object System.Collections.ArrayList

function Add-Check([string]$Section, [string]$Name, [string]$Expected, [string]$Actual, [bool]$Pass) {
  $status = 'FAIL'; if ($Pass) { $status = 'PASS' }
  [void]$checks.Add([pscustomobject]@{ Section = $Section; Name = $Name; Expected = $Expected; Actual = $Actual; Status = $status })
  Write-Host ('[{0}] {1} / {2}  預期: {3}  實際: {4}' -f $status, $Section, $Name, $Expected, $Actual)
}
function Add-Skip([string]$Section, [string]$Name, [string]$Reason) {
  [void]$checks.Add([pscustomobject]@{ Section = $Section; Name = $Name; Expected = '-'; Actual = $Reason; Status = 'SKIP' })
  Write-Host ('[SKIP] {0} / {1}  {2}' -f $Section, $Name, $Reason)
}

function Invoke-Http([string]$Method, [string]$Url, [string]$Token, [string]$Body) {
  $p = @{ Uri = $Url; Method = $Method; UseBasicParsing = $true; TimeoutSec = 180 }
  if ($Token) { $p.Headers = @{ Authorization = "Bearer $Token" } }
  if ($Body) { $p.Body = [Text.Encoding]::UTF8.GetBytes($Body); $p.ContentType = 'application/json; charset=utf-8' }
  try {
    $r = Invoke-WebRequest @p
    $text = [Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray())
    return [pscustomobject]@{ Code = [int]$r.StatusCode; Body = $text }
  } catch {
    $resp = $_.Exception.Response
    if ($resp) {
      $sr = New-Object IO.StreamReader($resp.GetResponseStream(), [Text.Encoding]::UTF8)
      return [pscustomobject]@{ Code = [int]$resp.StatusCode; Body = $sr.ReadToEnd() }
    }
    return [pscustomobject]@{ Code = 0; Body = $_.Exception.Message }
  }
}

function Get-Token([string]$User, [string]$Pass) {
  try {
    (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' `
      -Body @{ grant_type = 'password'; client_id = 'clinic-client'; username = $User; password = $Pass }).access_token
  } catch { $null }
}

function Get-ComposeStatus {
  $rows = @()
  foreach ($line in @(docker compose ps --all --format json 2>$null)) {
    if ($line -and $line.Trim()) {
      foreach ($o in @($line | ConvertFrom-Json)) { $rows += $o }
    }
  }
  return $rows
}

function Wait-Healthy([int]$TimeoutSec) {
  $sw = [Diagnostics.Stopwatch]::StartNew()
  $expected = @(docker compose config --services 2>$null | Where-Object { $_ })
  while ($sw.Elapsed.TotalSeconds -lt $TimeoutSec) {
    $st = @(Get-ComposeStatus)
    $allOk = ($expected.Count -gt 0)
    foreach ($s in $expected) {
      $r = $st | Where-Object { $_.Service -eq $s } | Select-Object -First 1
      if (-not $r -or $r.Health -ne 'healthy') { $allOk = $false; break }
    }
    if ($allOk) { return [int][math]::Round($sw.Elapsed.TotalSeconds) }
    Start-Sleep -Seconds 5
  }
  return -1
}

$base = 'http://localhost:8080'

# ---------------- A. 靜態檢查 ----------------
Write-Host '== A. 靜態檢查 =='
foreach ($d in 'patient-service', 'schedule-service', 'appointment-service', 'api-gateway', 'ai-service') {
  $f = Join-Path $d 'Dockerfile'
  if (-not (Test-Path $f)) { Add-Check 'Dockerfile' $d '存在' '找不到檔案' $false; continue }
  $txt = Get-Content $f -Raw
  $fromCount = ([regex]::Matches($txt, '(?m)^FROM\s')).Count
  $hasUser = [bool]($txt -match '(?m)^USER\s')
  $hasCache = [bool]($txt -match 'mount=type=cache')
  $actual = 'FROM x{0}、USER={1}、快取掛載={2}' -f $fromCount, $hasUser, $hasCache
  Add-Check 'Dockerfile' $d '多階段(FROM>=2)、非 root、快取掛載' $actual (($fromCount -ge 2) -and $hasUser -and $hasCache)
}
$composeText = Get-Content 'docker-compose.yml' -Raw
$svcCount = @(docker compose config --services 2>$null | Where-Object { $_ }).Count
$hcCount = ([regex]::Matches($composeText, '(?m)^\s+healthcheck:')).Count
Add-Check 'compose' 'healthcheck 數量等於服務數' "$svcCount" "$hcCount" ($hcCount -eq $svcCount)
$depCount = ([regex]::Matches($composeText, 'service_healthy')).Count
Add-Check 'compose' 'depends_on 使用 service_healthy' '>= 1' "$depCount" ($depCount -ge 1)
$hasVol = [bool](($composeText -match 'mysql-data') -and ($composeText -match 'chroma-data'))
Add-Check 'compose' '具名 volume mysql-data 與 chroma-data' '存在' "$hasVol" $hasVol
$initFiles = 0
if (Test-Path 'init-db') { $initFiles = @(Get-ChildItem 'init-db' -Recurse -File).Count }
Add-Check 'repo' 'init-db 初始化腳本已提交（clone 後存在）' '>= 1 個檔案' "$initFiles 個" ($initFiles -ge 1)

$models = ''
$ollamaUp = $false
try {
  $o = Invoke-RestMethod 'http://localhost:11434/api/tags' -TimeoutSec 5
  $models = (@($o.models) | ForEach-Object { $_.name }) -join ', '
  $ollamaUp = $true
} catch { }
Add-Check 'ollama' '主機 Ollama 可連線且已有 bge-m3' '含 bge-m3' $models ($ollamaUp -and ($models -match 'bge-m3'))

# ---------------- B. 啟動 ----------------
Write-Host '== B. 啟動 =='
$t0 = Get-Date
docker compose up -d --build *> $null
$upCode = $LASTEXITCODE
$upSec = [int]((Get-Date) - $t0).TotalSeconds
Add-Check 'startup' 'docker compose up -d --build' '結束代碼 0' ("{0}（{1} 秒）" -f $upCode, $upSec) ($upCode -eq 0)
$healthySec = Wait-Healthy $HealthTimeoutSec
Add-Check 'startup' '所有服務 healthy' ("{0} 秒內" -f $HealthTimeoutSec) ("{0} 秒（建置完成後）" -f $healthySec) ($healthySec -ge 0)
$statusRows = @(Get-ComposeStatus)

# ---------------- C. 煙霧測試 ----------------
Write-Host '== C. 煙霧測試 =='
$staff = Get-Token 'staff01' 'staff123'
$patient = Get-Token 'patient01' 'patient123'
Add-Check 'auth' '取得員工與病患 Token' '兩者都成功' ("員工={0}、病患={1}" -f [bool]$staff, [bool]$patient) ([bool]$staff -and [bool]$patient)

$r = Invoke-Http GET "$base/actuator/health" $null $null
Add-Check 'gateway' 'GET /actuator/health' '200' "$($r.Code)" ($r.Code -eq 200)
$r = Invoke-Http GET "$base/swagger-ui.html" $null $null
Add-Check 'swagger' 'GET /swagger-ui.html' '200' "$($r.Code)" ($r.Code -eq 200)
foreach ($s in 'patient', 'schedule', 'appointment', 'ai') {
  $r = Invoke-Http GET "$base/docs/$s/v3/api-docs" $null $null
  Add-Check 'swagger' "GET /docs/$s/v3/api-docs" '200' "$($r.Code)" ($r.Code -eq 200)
}
$r = Invoke-Http GET "$base/api/patients" $null $null
Add-Check 'security' '未帶 Token 查病患' '401' "$($r.Code)" ($r.Code -eq 401)
$r = Invoke-Http GET "$base/api/patients" $patient $null
Add-Check 'security' '病患身分查病患清單' '403' "$($r.Code)" ($r.Code -eq 403)

$r = Invoke-Http POST "$base/api/patients" $staff '{"idNumber":"L123456789","name":"Verify Patient","phone":"0912345678","birthDate":"1990-01-01","gender":"M","username":"patient01"}'
Add-Check 'data' '員工新增病患' '200' "$($r.Code)" ($r.Code -eq 200)
$tomorrow = (Get-Date).AddDays(1).ToString('yyyy-MM-dd')
$r = Invoke-Http POST "$base/api/schedules" $staff ('{"doctorId":"D011","doctorName":"Wang","department":"內科","workDate":"' + $tomorrow + '","shiftType":"MORNING","maxPatients":20}')
Add-Check 'data' '員工新增明天的內科排班' '200' "$($r.Code)" ($r.Code -eq 200)
$r = Invoke-Http GET "$base/api/schedules/departments" $patient $null
Add-Check 'data' '科別清單含內科' '含「內科」' "$($r.Body)" ($r.Body -like '*內科*')

$r = Invoke-Http POST "$base/api/ai/chat" $patient '{"message":"我想掛號"}'
$j = $null; try { $j = $r.Body | ConvertFrom-Json } catch { }
Add-Check 'ai' '「我想掛號」（程式處理，不經模型）' '200 且回覆列出內科' ("{0}" -f $r.Code) (($r.Code -eq 200) -and $j -and ($j.reply -like '*內科*'))

$r = Invoke-Http POST "$base/api/ai/chat" $patient '{"message":"我想掛明天內科"}'
$j = $null; try { $j = $r.Body | ConvertFrom-Json } catch { }
$pendingId = ''
if ($j -and @($j.pendingBookings).Count -ge 1) { $pendingId = $j.pendingBookings[0].pendingId }
Add-Check 'booking' '「我想掛明天內科」建立待確認掛號' 'pendingBookings 有 1 筆' $(if ($pendingId) { '有' } else { '沒有' }) ([bool]$pendingId)
if ($pendingId) {
  $r = Invoke-Http POST "$base/api/ai/bookings/$pendingId/confirm" $patient $null
  Add-Check 'booking' '確認掛號' '200' "$($r.Code)" ($r.Code -eq 200)
  $staff = Get-Token 'staff01' 'staff123'
  $confirmed = $false
  for ($i = 0; $i -lt 20 -and -not $confirmed; $i++) {
    Start-Sleep -Seconds 3
    $r = Invoke-Http GET "$base/api/appointments/staff?patientIdNumber=L123456789" $staff $null
    if ($r.Body -like '*"status":"CONFIRMED"*') { $confirmed = $true }
  }
  Add-Check 'booking' '非同步流程（RabbitMQ）後預約變成 CONFIRMED' '60 秒內' $(if ($confirmed) { '已確認' } else { '逾時' }) $confirmed
}

if ($ollamaUp -and ($models -match 'bge-m3')) {
  $staff = Get-Token 'staff01' 'staff123'
  $out = @(curl.exe -s -w "`n%{http_code}" -X POST "$base/api/ai/knowledge/documents" -H "Authorization: Bearer $staff" -F "file=@knowledge/clinic-guide.md")
  $code = $out[-1]
  Add-Check 'rag' '員工上傳知識庫文件' '200 且 verified:true' ("{0} {1}" -f $code, ($out[0..([math]::Max(0, $out.Count - 2))] -join '')) (($code -eq '200') -and ($out -join '') -like '*"verified":true*')
  $patient = Get-Token 'patient01' 'patient123'
  $r = Invoke-Http POST "$base/api/ai/chat" $patient '{"message":"停車怎麼收費？"}'
  $j = $null; try { $j = $r.Body | ConvertFrom-Json } catch { }
  Add-Check 'rag' '檢索問答（引用原文）' '回覆含「停車」且來源為 clinic-guide.md' ("{0}" -f $r.Code) (($r.Code -eq 200) -and $j -and ($j.reply -like '*停車*') -and (@($j.sources) -contains 'clinic-guide.md'))
} else {
  Add-Skip 'rag' 'RAG 入庫與檢索' '主機 Ollama 無法連線或沒有 bge-m3'
}

# ---------------- D. 持久化 ----------------
Write-Host '== D. 持久化（down 不加 -v，再 up） =='
docker compose down *> $null
Add-Check 'persist' 'docker compose down（不加 -v）' '結束代碼 0' "$LASTEXITCODE" ($LASTEXITCODE -eq 0)
$t1 = Get-Date
docker compose up -d *> $null
$up2Code = $LASTEXITCODE
$upSec2 = [int]((Get-Date) - $t1).TotalSeconds
Add-Check 'persist' 'docker compose up -d（不重建）' '結束代碼 0' ("{0}（{1} 秒）" -f $up2Code, $upSec2) ($up2Code -eq 0)
$healthy2 = Wait-Healthy $HealthTimeoutSec
$total2 = $upSec2 + $healthy2
Add-Check 'persist' '重啟後所有服務 healthy' ("{0} 秒內" -f $HealthTimeoutSec) ("up -d {0} 秒 + 之後 {1} 秒 = 共 {2} 秒" -f $upSec2, $healthy2, $total2) ($healthy2 -ge 0)

$oldStaff = $staff
$staff = Get-Token 'staff01' 'staff123'
$r = Invoke-Http GET "$base/api/patients" $oldStaff $null
Add-Check 'persist' '重啟後舊 Token 失效（Keycloak 重新匯入 realm）' '401' "$($r.Code)" ($r.Code -eq 401)
$r = Invoke-Http GET "$base/api/patients" $staff $null
Add-Check 'persist' 'MySQL：病患資料仍在' '含 L123456789' "$($r.Code)" (($r.Code -eq 200) -and ($r.Body -like '*L123456789*'))
$r = Invoke-Http GET "$base/api/appointments/staff?patientIdNumber=L123456789" $staff $null
Add-Check 'persist' 'MySQL：預約資料仍在' '含 CONFIRMED' "$($r.Code)" (($r.Code -eq 200) -and ($r.Body -like '*"status":"CONFIRMED"*'))
if ($ollamaUp -and ($models -match 'bge-m3')) {
  $q = [uri]::EscapeDataString('停車')
  $r = Invoke-Http GET "$base/api/ai/knowledge/search?topK=2&q=$q" $staff $null
  Add-Check 'persist' 'Chroma：不重新入庫，檢索仍有結果' '含 clinic-guide.md' "$($r.Code)" (($r.Code -eq 200) -and ($r.Body -like '*clinic-guide.md*'))
} else {
  Add-Skip 'persist' 'Chroma 檢索' '主機 Ollama 無法連線或沒有 bge-m3'
}

# ---------------- 輸出紀錄 ----------------
$mb = { param($bytes) if ($bytes) { [math]::Round($bytes / 1MB) } else { '-' } }
$sb = New-Object Text.StringBuilder
[void]$sb.AppendLine('# 部署驗證紀錄')
[void]$sb.AppendLine('')
[void]$sb.AppendLine(('- 日期：{0}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm')))
[void]$sb.AppendLine(('- 版本：{0}（分支 {1}）' -f (git rev-parse --short HEAD), (git branch --show-current)))
[void]$sb.AppendLine(('- 環境：{0}；Docker {1}；Compose {2}' -f [Environment]::OSVersion.VersionString, (docker version --format '{{.Server.Version}}' 2>$null), (docker compose version --short 2>$null)))
[void]$sb.AppendLine('- 驗證方式：全新 clone、`copy .env.example .env`、`docker compose up -d --build`')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 時間')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 項目 | 秒數 |')
[void]$sb.AppendLine('|---|---|')
[void]$sb.AppendLine(('| `up -d --build`（含建置） | {0} |' -f $upSec))
[void]$sb.AppendLine(('| 建置完成後再等到所有服務 healthy（`up -d` 已先等過 `service_healthy` 相依，這是剩餘時間） | {0} |' -f $healthySec))
[void]$sb.AppendLine(('| `down` 後 `up -d` 返回 | {0} |' -f $upSec2))
[void]$sb.AppendLine(('| `down` 後重啟到所有服務 healthy（總計） | {0} |' -f $total2))
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 服務狀態與映像大小')
[void]$sb.AppendLine('')
[void]$sb.AppendLine(('多階段建置：最終映像只含 JRE 與 jar，不含 Maven 與原始碼。各服務映像大小：'))
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 服務 | 映像 | 狀態 | 大小(MB) |')
[void]$sb.AppendLine('|---|---|---|---|')
foreach ($row in ($statusRows | Sort-Object Service)) {
  $size = & $mb ([int64](docker image inspect $row.Image --format '{{.Size}}' 2>$null))
  [void]$sb.AppendLine(('| {0} | {1} | {2} / {3} | {4} |' -f $row.Service, $row.Image, $row.State, $row.Health, $size))
}
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## Volume')
[void]$sb.AppendLine('')
foreach ($v in @(docker volume ls --format '{{.Name}}' 2>$null | Where-Object { $_ -like "$proj*" })) { [void]$sb.AppendLine(('- `{0}`' -f $v)) }
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 檢查項目')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 區塊 | 項目 | 預期 | 實際 | 結果 |')
[void]$sb.AppendLine('|---|---|---|---|---|')
foreach ($c in $checks) {
  $cells = @($c.Section, $c.Name, $c.Expected, $c.Actual) | ForEach-Object { ([string]$_).Replace('|', '\|').Replace("`r", ' ').Replace("`n", ' ') }
  if ($cells[3].Length -gt 120) { $cells[3] = $cells[3].Substring(0, 120) + '…' }
  [void]$sb.AppendLine(('| {0} | {1} | {2} | {3} | {4} |' -f $cells[0], $cells[1], $cells[2], $cells[3], $c.Status))
}
$pass = @($checks | Where-Object { $_.Status -eq 'PASS' }).Count
$fail = @($checks | Where-Object { $_.Status -eq 'FAIL' }).Count
$skip = @($checks | Where-Object { $_.Status -eq 'SKIP' }).Count
[void]$sb.AppendLine('')
[void]$sb.AppendLine(('**結果：通過 {0}、失敗 {1}、略過 {2}**' -f $pass, $fail, $skip))
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 注意事項')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('- BuildKit 快取在同一台機器的專案之間共享，本次建置不是完全冷啟動（Maven 套件與映像層可能命中既有快取）。')
[void]$sb.AppendLine('- Ollama 與模型在主機上，不在 compose 內；沒有它時，RAG 與模型回答的檢查會略過。')
[void]$sb.AppendLine('- Keycloak 為開發模式，資料在容器內：`down` 再 `up` 之後 realm 會由 `keycloak/realm-clinic.json` 重新匯入，舊 Token 失效，在管理介面手動做的修改不會保留。')
[void]$sb.AppendLine('- 驗證用的帳號是 `keycloak/realm-clinic.json` 內的本機測試帳號，不可用於正式環境。')

$full = $OutFile
if (-not [IO.Path]::IsPathRooted($full)) { $full = Join-Path (Get-Location).Path $full }
$dir = Split-Path $full -Parent
if ($dir -and -not (Test-Path $dir)) { New-Item -ItemType Directory -Force $dir | Out-Null }
[IO.File]::WriteAllText($full, $sb.ToString(), (New-Object Text.UTF8Encoding($false)))
Write-Host ''
Write-Host ('結果：通過 {0}、失敗 {1}、略過 {2}；紀錄已寫入 {3}' -f $pass, $fail, $skip, $full)
if ($Cleanup) {
  Write-Host '== 清理：docker compose down -v（只影響目前資料夾這個專案）=='
  docker compose down -v *> $null
}
if ($fail -gt 0) { exit 1 } else { exit 0 }