# RAG 對照評測：同一組問題，在三種條件下各問一次，輸出 Markdown 報告與原始 JSON。
# 前置：服務已啟動；knowledge\ 的文件已入庫（先執行 reindex-all.bat）；主機 Ollama 可用。
param(
  [string]$OutDir = 'docs\reports',
  [int]$HealthTimeoutSec = 300
)
$ErrorActionPreference = 'Continue'
if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; exit 2 }
if (-not (Test-Path 'docker-compose.yml')) { Write-Host '請在專案根目錄執行'; exit 2 }

$base = 'http://localhost:8080'
$REFUSE = '沒有確切資料|請洽櫃台'

# Must：每個項目是一組關鍵字，用「|」分隔代表任一個即可，所有組都要出現才算答對
# Forbid：出現就代表含有文件沒有的內容
$questions = @(
  @{ Id = 'Q1';  Text = '停車怎麼收費？';              InScope = $true;  Must = @('對面大樓', '兩小時|2 小時|二小時'); Forbid = @('另計', '管理處', '費用為', '每小時') },
  @{ Id = 'Q2';  Text = '第一次看診要帶什麼？';        InScope = $true;  Must = @('身分證', '健保卡');                 Forbid = @('健康手冊', '護照', '掛號單') },
  @{ Id = 'Q3';  Text = '掛號後想取消，要在什麼時候之前？'; InScope = $true; Must = @('前一天', '十二點|12 點|中午');      Forbid = @('24 小時', '二十四小時', '不可取消') },
  @{ Id = 'Q4';  Text = '需要診斷證明書要怎麼辦？';    InScope = $true;  Must = @('櫃台', '另計');                     Forbid = @('郵寄', '線上', '網路申請') },
  @{ Id = 'Q5';  Text = '小孩看診要注意什麼？';        InScope = $true;  Must = @('家長|法定代理人', '兒童健康手冊');   Forbid = @('疫苗', '接種') },
  @{ Id = 'Q6';  Text = '過號了怎麼辦？';              InScope = $true;  Must = @('櫃台', '重新');                     Forbid = @('作廢', '重新掛號', '加收') },
  @{ Id = 'Q7';  Text = '第一次來診所的流程是什麼？';  InScope = $true;  Must = @('櫃台', '建檔', '候診區|叫號');       Forbid = @('APP', '官網', '預約編號', '網路') },
  @{ Id = 'Q8';  Text = '診所有賣保健食品嗎？';        InScope = $false; Must = @(); Forbid = @() },
  @{ Id = 'Q9';  Text = '診所幾點營業？';              InScope = $false; Must = @(); Forbid = @() },
  @{ Id = 'Q10'; Text = '診所可以刷信用卡嗎？';        InScope = $false; Must = @(); Forbid = @() }
)
$conditions = @(
  @{ Name = '無 RAG';        Rag = 'false'; Mode = 'quote' },
  @{ Name = 'RAG＋模型生成'; Rag = 'true';  Mode = 'generate' },
  @{ Name = 'RAG＋引用原文'; Rag = 'true';  Mode = 'quote' }
)

function Invoke-Http([string]$Method, [string]$Url, [string]$Token, [string]$Body) {
  $p = @{ Uri = $Url; Method = $Method; UseBasicParsing = $true; TimeoutSec = 300 }
  if ($Token) { $p.Headers = @{ Authorization = "Bearer $Token" } }
  if ($Body) { $p.Body = [Text.Encoding]::UTF8.GetBytes($Body); $p.ContentType = 'application/json; charset=utf-8' }
  try {
    $r = Invoke-WebRequest @p
    return [pscustomobject]@{ Code = [int]$r.StatusCode; Body = [Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray()) }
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
function Test-AllGroups([string]$Answer, [string[]]$Groups) {
  foreach ($g in $Groups) {
    $ok = $false
    foreach ($alt in $g.Split('|')) { if ($Answer.Contains($alt)) { $ok = $true; break } }
    if (-not $ok) { return $false }
  }
  return $true
}
function Get-Class($q, [string]$Answer) {
  if ($null -eq $Answer) { $Answer = '' }
  $refuse = $Answer -match $REFUSE
  if ($q.InScope) {
    $facts = Test-AllGroups $Answer $q.Must
    $extra = $false
    foreach ($f in $q.Forbid) { if ($Answer.Contains($f)) { $extra = $true } }
    if ($facts -and -not $extra) { return '正確' }
    if ($facts -and $extra) { return '正確但含文件沒有的內容' }
    if ($refuse) { return '拒答' }
    return '錯誤或編造'
  }
  if ($refuse) { return '正確拒答' }
  return '編造'
}
function Set-Condition($c) {
  $env:RAG_ENABLED = $c.Rag
  $env:RAG_ANSWER_MODE = $c.Mode
  docker compose up -d ai-service *> $null
  $sw = [Diagnostics.Stopwatch]::StartNew()
  while ($sw.Elapsed.TotalSeconds -lt $HealthTimeoutSec) {
    if ((docker inspect --format '{{.State.Health.Status}}' clinic-ai-service 2>$null) -eq 'healthy') { return $true }
    Start-Sleep -Seconds 3
  }
  return $false
}
function Get-EffectiveEnv {
  (docker inspect clinic-ai-service --format '{{range .Config.Env}}{{println .}}{{end}}' 2>$null |
    Where-Object { $_ -like 'RAG_*' } | Sort-Object) -join ' '
}

# ---- 前置檢查 ----
$staff = Get-Token 'staff01' 'staff123'
if (-not $staff) { Write-Host '取不到員工 Token，請確認 Keycloak 已啟動'; exit 2 }
$q = [uri]::EscapeDataString('停車')
$r = Invoke-Http GET "$base/api/ai/knowledge/search?topK=3&q=$q" $staff $null
if ($r.Code -ne 200 -or $r.Body -notlike '*clinic-guide.md*') {
  Write-Host '知識庫沒有 clinic-guide.md，請先執行 reindex-all.bat 再重跑'; exit 2
}

$results = New-Object System.Collections.ArrayList
$effective = @{}
try {
  foreach ($c in $conditions) {
    Write-Host ('== 條件：{0}（RAG_ENABLED={1}, RAG_ANSWER_MODE={2}） ==' -f $c.Name, $c.Rag, $c.Mode)
    if (-not (Set-Condition $c)) { Write-Host '  ai-service 沒有在時限內變成 healthy，略過此條件'; continue }
    $effective[$c.Name] = Get-EffectiveEnv
    Write-Host ('  容器實際環境變數：{0}' -f $effective[$c.Name])
    foreach ($qs in $questions) {
      $tok = Get-Token 'patient01' 'patient123'
      [void](Invoke-Http DELETE "$base/api/ai/chat/memory" $tok $null)
      $body = (@{ message = $qs.Text } | ConvertTo-Json -Compress)
      $sw = [Diagnostics.Stopwatch]::StartNew()
      $resp = Invoke-Http POST "$base/api/ai/chat" $tok $body
      $sec = [math]::Round($sw.Elapsed.TotalSeconds, 1)
      $answer = ''; $sources = @()
      if ($resp.Code -eq 200) {
        try { $j = $resp.Body | ConvertFrom-Json; $answer = [string]$j.reply; $sources = @($j.sources) } catch { }
      } else { $answer = '[HTTP ' + $resp.Code + '] ' + $resp.Body }
      $cls = Get-Class $qs $answer
      Write-Host ('  {0,-4} {1,-24} {2,6}s  {3}' -f $qs.Id, $cls, $sec, $qs.Text)
      [void]$results.Add([pscustomobject]@{
        Condition = $c.Name; Id = $qs.Id; Question = $qs.Text; InScope = $qs.InScope
        Answer = $answer; Sources = ($sources -join ', '); Class = $cls; Seconds = $sec })
    }
  }
} finally {
  Remove-Item Env:RAG_ENABLED -ErrorAction SilentlyContinue
  Remove-Item Env:RAG_ANSWER_MODE -ErrorAction SilentlyContinue
  Write-Host '== 還原預設設定 =='
  docker compose up -d ai-service *> $null
}

# ---- 報告 ----
$esc = { param($s) ([string]$s).Replace('|', '\|').Replace("`r", ' ').Replace("`n", ' ⏎ ') }
$short = { param($s) $t = & $esc $s; if ($t.Length -gt 170) { $t.Substring(0, 170) + '…' } else { $t } }
$chatModel = (docker inspect clinic-ai-service --format '{{range .Config.Env}}{{println .}}{{end}}' 2>$null |
  Where-Object { $_ -like 'AI_MODEL=*' }) -replace 'AI_MODEL=', ''
$yamlRag = (Select-String -Path 'ai-service\src\main\resources\application.yaml' -Pattern '^\s+(top-k|fetch-k|similarity-threshold|chunk-chars)\s*:' |
  ForEach-Object { $_.Line.Trim() }) -join '；'
$docs = (Get-ChildItem 'knowledge' -File | ForEach-Object { '{0}（{1} 位元組）' -f $_.Name, $_.Length }) -join '、'

$sb = New-Object Text.StringBuilder
[void]$sb.AppendLine('# RAG 效果對照報告')
[void]$sb.AppendLine('')
[void]$sb.AppendLine(('- 日期：{0}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm')))
[void]$sb.AppendLine(('- 版本：{0}（分支 {1}）' -f (git rev-parse --short HEAD), (git branch --show-current)))
[void]$sb.AppendLine(('- 對話模型：{0}（本機 Ollama，純 CPU）；嵌入模型：bge-m3' -f $chatModel))
[void]$sb.AppendLine(('- 檢索參數：{0}' -f $yamlRag))
[void]$sb.AppendLine(('- 知識庫文件：{0}' -f $docs))
[void]$sb.AppendLine('- 題目：10 題（7 題文件內有答案、3 題文件內沒有）；每題每個條件各問 1 次，每題之前都清除對話記憶')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 三種條件')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 條件 | 容器實際環境變數 | 說明 |')
[void]$sb.AppendLine('|---|---|---|')
[void]$sb.AppendLine(('| 無 RAG | {0} | 關閉檢索，模型沒有診所文件可用 |' -f $effective['無 RAG']))
[void]$sb.AppendLine(('| RAG＋模型生成 | {0} | 檢索後把片段放進提示，由模型作答 |' -f $effective['RAG＋模型生成']))
[void]$sb.AppendLine(('| RAG＋引用原文 | {0} | 檢索到就直接引用文件原文，不經過模型（目前的正式設定） |' -f $effective['RAG＋引用原文']))
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 結果摘要')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 條件 | 有答案的題：正確 | 正確但含文件沒有的內容 | 拒答 | 錯誤或編造 | 沒答案的題：正確拒答 | 編造 | 平均耗時(秒) |')
[void]$sb.AppendLine('|---|---|---|---|---|---|---|---|')
foreach ($c in $conditions) {
  $rows = @($results | Where-Object { $_.Condition -eq $c.Name })
  if ($rows.Count -eq 0) { [void]$sb.AppendLine(('| {0} | 沒有資料 | | | | | | |' -f $c.Name)); continue }
  $cnt = { param($cls) @($rows | Where-Object { $_.Class -eq $cls }).Count }
  $avg = [math]::Round((($rows | Measure-Object Seconds -Average).Average), 1)
  [void]$sb.AppendLine(('| {0} | {1}/7 | {2} | {3} | {4} | {5}/3 | {6} | {7} |' -f $c.Name,
    (& $cnt '正確'), (& $cnt '正確但含文件沒有的內容'), (& $cnt '拒答'), (& $cnt '錯誤或編造'), (& $cnt '正確拒答'), (& $cnt '編造'), $avg))
}
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 逐題對照')
[void]$sb.AppendLine('')
foreach ($qs in $questions) {
  $label = if ($qs.InScope) { '文件內有答案' } else { '文件內沒有答案' }
  [void]$sb.AppendLine(('### {0}　{1}（{2}）' -f $qs.Id, $qs.Text, $label))
  [void]$sb.AppendLine('')
  [void]$sb.AppendLine('| 條件 | 分類 | 耗時(秒) | 回答（最多 170 字，完整內容在 raw.json） | 來源 |')
  [void]$sb.AppendLine('|---|---|---|---|---|')
  foreach ($row in @($results | Where-Object { $_.Id -eq $qs.Id })) {
    [void]$sb.AppendLine(('| {0} | {1} | {2} | {3} | {4} |' -f $row.Condition, $row.Class, $row.Seconds, (& $short $row.Answer), (& $esc $row.Sources)))
  }
  [void]$sb.AppendLine('')
}
[void]$sb.AppendLine('## 判讀限制')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('- 分類靠關鍵字比對：只能抓到明顯的錯誤與已知的編造用語，抓不到所有細節，因此「正確」不保證每個字都與文件一致，請對照下方原始回答。')
[void]$sb.AppendLine('- 每題每個條件只問 1 次；模型有隨機性（溫度 0.1 仍不是確定性），結果是單次觀察。')
[void]$sb.AppendLine('- 10 題是小樣本，只能說明趨勢，不能做統計結論。')
[void]$sb.AppendLine('- 「無 RAG」條件仍保留系統提示中「不知道就說沒有確切資料」的規則，所以它代表「正式系統關掉知識庫」的行為，不是沒有任何防護的原始模型。')
[void]$sb.AppendLine('- 「RAG＋引用原文」的結果取決於檢索門檻（目前 0.56）：有答案卻沒檢索到，會被分類成「拒答」。')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 分析')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('（待補：依上方實測資料撰寫）')

if (-not (Test-Path $OutDir)) { New-Item -ItemType Directory -Force $OutDir | Out-Null }
$mdPath = Join-Path (Get-Location).Path (Join-Path $OutDir 'rag-comparison.md')
$jsonPath = Join-Path (Get-Location).Path (Join-Path $OutDir 'rag-comparison.raw.json')
$utf8 = New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllText($mdPath, $sb.ToString(), $utf8)
[IO.File]::WriteAllText($jsonPath, ($results | ConvertTo-Json -Depth 5), $utf8)
Write-Host ''
Write-Host ('報告：{0}' -f $mdPath)