# 示範用的小工具：取得 Token、呼叫 API、印出結果。用法見 docs/demo/demo-guide.md
# 載入方式（在專案根目錄的 PowerShell）：
#   Set-ExecutionPolicy -Scope Process Bypass
#   . .\scripts\demo\demo-helpers.ps1
# 規則：不加 -Quiet：印出請求與回應，不回傳；加 -Quiet：只回傳，不印出。
#       最後一次的結果永遠在 $LastResponse（有 Code 與 Data 兩個欄位）。
if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; return }

$script:GatewayBase = 'http://localhost:8080'
$script:DemoUsers = @{ patient = @('patient01', 'patient123'); staff = @('staff01', 'staff123') }

function Get-DemoToken([string]$Who) {
  $u = $script:DemoUsers[$Who]
  if (-not $u) { throw "未知的角色：$Who（只能是 patient 或 staff）" }
  (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' `
    -Body @{ grant_type = 'password'; client_id = 'clinic-client'; username = $u[0]; password = $u[1] }).access_token
}

function enc([string]$Text) { [uri]::EscapeDataString($Text) }

function api {
  param(
    [Parameter(Mandatory = $true, Position = 0)][string]$Method,
    [Parameter(Mandatory = $true, Position = 1)][string]$Path,
    [ValidateSet('none', 'patient', 'staff')][string]$As = 'none',
    $Body = $null,
    [string]$Token = '',
    [switch]$Quiet
  )
  $headers = @{}
  $tok = $Token
  if (-not $tok -and $As -ne 'none') { $tok = Get-DemoToken $As }
  if ($tok) { $headers['Authorization'] = "Bearer $tok" }
  $p = @{ Uri = ($script:GatewayBase + $Path); Method = $Method; Headers = $headers; UseBasicParsing = $true; TimeoutSec = 300 }
  if ($null -ne $Body) {
    $json = if ($Body -is [string]) { $Body } else { ConvertTo-Json -InputObject $Body -Compress -Depth 8 }
    $p.Body = [Text.Encoding]::UTF8.GetBytes($json)
    $p.ContentType = 'application/json; charset=utf-8'
  }
  $code = 0; $text = ''
  try {
    $r = Invoke-WebRequest @p
    $code = [int]$r.StatusCode
    $text = [Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray())
  } catch {
    $resp = $_.Exception.Response
    if ($resp) {
      $code = [int]$resp.StatusCode
      $text = ''
      try {
        $sr = New-Object IO.StreamReader($resp.GetResponseStream(), [Text.Encoding]::UTF8)
        $text = $sr.ReadToEnd()
      } catch { }
      if (-not $text -and $_.ErrorDetails -and $_.ErrorDetails.Message) { $text = $_.ErrorDetails.Message }
    } else { $text = $_.Exception.Message }
  }
  $data = $null
  if ($text) { try { $data = $text | ConvertFrom-Json } catch { $data = $text } }
  $result = [pscustomobject]@{ Code = $code; Data = $data }
  $global:LastResponse = $result
  if ($Quiet) { return $result }

  Write-Host ('{0} {1}  ->  HTTP {2}' -f $Method, $Path, $code) -ForegroundColor Cyan
  if ($data -is [string]) { Write-Host $data }
  elseif ($data -is [array]) { Write-Host $text }          # 陣列直接印原文，避免 PowerShell 5.1 重新序列化時多包一層
  elseif ($null -ne $data) { Write-Host (ConvertTo-Json -InputObject $data -Depth 8) }
}

# 以病患身分跟 AI 助理說話
function chat([string]$Text) { api POST /api/ai/chat -As patient -Body @{ message = $Text } }

# 開新對話：清除病患自己的對話記憶
function Reset-Chat { api DELETE /api/ai/chat/memory -As patient -Quiet | Out-Null; Write-Host '（已清除對話記憶）' -ForegroundColor DarkGray }

# 列出某天的排班與剩餘名額
function Show-Slots([string]$Date) {
  $d = api GET "/api/schedules?date=$Date" -As staff -Quiet
  $d.Data | Select-Object id, department, doctorName, shiftType, maxPatients, availableSlots | Format-Table -AutoSize
}

# 等掛號從 PENDING 變成最終狀態（排班服務透過 RabbitMQ 非同步處理）
function Wait-Appointment([long]$Id, [int]$MaxSeconds = 60) {
  if ($Id -le 0) { Write-Host '沒有預約編號：請先確認掛號請求回的是 HTTP 202（編號在回應內文的 data.id）' -ForegroundColor Red; return }
  $end = (Get-Date).AddSeconds($MaxSeconds)
  $a = $null
  do {
    $a = api GET "/api/appointments/$Id" -As patient -Quiet
    if ($a.Code -eq 200 -and $a.Data.status -and $a.Data.status -ne 'PENDING') { break }
    Start-Sleep -Seconds 2
  } while ((Get-Date) -lt $end)
  $global:LastResponse = $a
  if ($a.Code -ne 200) { Write-Host ('查詢預約 #{0} 失敗：HTTP {1}' -f $Id, $a.Code) -ForegroundColor Red; return }
  Write-Host ('預約 #{0} 狀態：{1}' -f $Id, $a.Data.status) -ForegroundColor Green
}

Write-Host '示範工具已載入：api、chat、Reset-Chat、Show-Slots、Wait-Appointment、enc、Get-DemoToken；最後一次的結果在 $LastResponse' -ForegroundColor Green