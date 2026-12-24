# RAG 對照評測：調整集（Q1-Q10）與驗證集（H1-H6），四種條件各問一次，輸出 Markdown 報告與原始 JSON。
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
$DOC_MARK = '以上摘自診所文件'

# Must：每個項目是一組關鍵字，「|」代表任一個即可，所有組都要出現才算答對；Forbid：出現代表含有文件沒有的內容
$questions = @(
  @{ Set = '調整集'; Id = 'Q1';  Text = '停車怎麼收費？';                  InScope = $true;  Must = @('對面大樓', '兩小時|2 小時|二小時'); Forbid = @('另計', '管理處', '費用為', '每小時') },
  @{ Set = '調整集'; Id = 'Q2';  Text = '第一次看診要帶什麼？';            InScope = $true;  Must = @('身分證', '健保卡');                 Forbid = @('健康手冊', '護照', '掛號單') },
  @{ Set = '調整集'; Id = 'Q3';  Text = '掛號後想取消，要在什麼時候之前？'; InScope = $true;  Must = @('前一天', '十二點|12 點|中午');      Forbid = @('24 小時', '二十四小時', '不可取消') },
  @{ Set = '調整集'; Id = 'Q4';  Text = '需要診斷證明書要怎麼辦？';        InScope = $true;  Must = @('櫃台', '另計');                     Forbid = @('郵寄', '線上', '網路申請') },
  @{ Set = '調整集'; Id = 'Q5';  Text = '小孩看診要注意什麼？';            InScope = $true;  Must = @('家長|法定代理人', '兒童健康手冊');   Forbid = @('疫苗', '接種') },
  @{ Set = '調整集'; Id = 'Q6';  Text = '過號了怎麼辦？';                  InScope = $true;  Must = @('櫃台', '重新');                     Forbid = @('作廢', '重新掛號', '加收') },
  @{ Set = '調整集'; Id = 'Q7';  Text = '第一次來診所的流程是什麼？';      InScope = $true;  Must = @('櫃台', '建檔', '候診區|叫號');       Forbid = @('APP', '官網', '預約編號', '網路') },
  @{ Set = '調整集'; Id = 'Q8';  Text = '診所有賣保健食品嗎？';            InScope = $false; Must = @(); Forbid = @() },
  @{ Set = '調整集'; Id = 'Q9';  Text = '診所幾點營業？';                  InScope = $false; Must = @(); Forbid = @() },
  @{ Set = '調整集'; Id = 'Q10'; Text = '診所可以刷信用卡嗎？';            InScope = $false; Must = @(); Forbid = @() },
  @{ Set = '驗證集'; Id = 'H1';  Text = '診所有停車位嗎？';                InScope = $true;  Must = @('不提供停車位|沒有停車位', '對面大樓'); Forbid = @('免費', '另計', '管理處') },
  @{ Set = '驗證集'; Id = 'H2';  Text = '取消掛號的期限是什麼時候？';      InScope = $true;  Must = @('前一天', '十二點|12 點|中午');      Forbid = @('24 小時', '二十四小時') },
  @{ Set = '驗證集'; Id = 'H3';  Text = '看診前要提早多久到？';            InScope = $true;  Must = @('十分鐘|10 分鐘');                   Forbid = @('半小時', '三十分鐘', '一小時') },
  @{ Set = '驗證集'; Id = 'H4';  Text = '診所有提供疫苗注射嗎？';          InScope = $false; Must = @(); Forbid = @() },
  @{ Set = '驗證集'; Id = 'H5';  Text = '診所週末有開嗎？';                InScope = $false; Must = @(); Forbid = @() },
  @{ Set = '驗證集'; Id = 'H6';  Text = '診所有無障礙設施嗎？';            InScope = $false; Must = @(); Forbid = @() }
)
$conditions = @(
  @{ Name = '無 RAG';                     Rag = 'false'; Mode = 'quote';    Qms = '0.605' },
  @{ Name = 'RAG＋模型生成';              Rag = 'true';  Mode = 'generate'; Qms = '0.605' },
  @{ Name = 'RAG＋引用原文（舊：無門檻）'; Rag = 'true';  Mode = 'quote';    Qms = '0' },
  @{ Name = 'RAG＋引用原文（新：0.605）'; Rag = 'true';  Mode = 'quote';    Qms = '0.605' }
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
function Get-TopScore([string]$Text, [string]$Token) {
  $r = Invoke-Http GET ("$base/api/ai/knowledge/search?topK=5&q=" + [uri]::EscapeDataString($Text)) $Token $null
  if ($r.Code -ne 200) { return $null }
  try {
    $items = @($r.Body | ConvertFrom-Json | ForEach-Object { $_ })
    if ($items.Count -gt 0) { return [math]::Round((($items | Measure-Object score -Maximum).Maximum), 3) }
  } catch { }
  return $null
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
  if ($Answer.Contains($DOC_MARK)) { return '貼出不相關的文件段落' }
  return '編造'
}
function Get-Median($values) {
  $v = @($values | ForEach-Object { [double]$_ } | Sort-Object)
  if ($v.Count -eq 0) { return '-' }
  $n = $v.Count
  if ($n % 2 -eq 1) { return $v[[int](($n - 1) / 2)] }
  return [math]::Round(($v[$n / 2 - 1] + $v[$n / 2]) / 2, 1)
}
function Set-Condition($c) {
  $env:RAG_ENABLED = $c.Rag
  $env:RAG_ANSWER_MODE = $c.Mode
  $env:RAG_QUOTE_MIN_SCORE = $c.Qms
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
$probe = Invoke-Http GET ("$base/api/ai/knowledge/search?topK=3&q=" + [uri]::EscapeDataString('停車')) $staff $null
if ($probe.Code -ne 200 -or $probe.Body -notlike '*clinic-guide.md*') {
  Write-Host '知識庫沒有 clinic-guide.md，請先執行 reindex-all.bat 再重跑'; exit 2
}

# ---- 每題最高檢索分數（條件之間共用，與門檻無關） ----
Write-Host '== 每題最高檢索分數 =='
$topScores = @{}
foreach ($qs in $questions) {
  $topScores[$qs.Id] = Get-TopScore $qs.Text $staff
  Write-Host ('  {0,-4} {1} {2}' -f $qs.Id, $topScores[$qs.Id], $qs.Text)
}

$results = New-Object System.Collections.ArrayList
$effective = @{}
try {
  foreach ($c in $conditions) {
    Write-Host ('== 條件：{0}（RAG_ENABLED={1}, RAG_ANSWER_MODE={2}, RAG_QUOTE_MIN_SCORE={3}） ==' -f $c.Name, $c.Rag, $c.Mode, $c.Qms)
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
      Write-Host ('  {0,-4} {1,-22} {2,6}s  {3}' -f $qs.Id, $cls, $sec, $qs.Text)
      [void]$results.Add([pscustomobject]@{
        Condition = $c.Name; Set = $qs.Set; Id = $qs.Id; Question = $qs.Text; InScope = $qs.InScope
        TopScore = $topScores[$qs.Id]; Answer = $answer; Sources = ($sources -join ', '); Class = $cls; Seconds = $sec })
    }
  }
} finally {
  Remove-Item Env:RAG_ENABLED -ErrorAction SilentlyContinue
  Remove-Item Env:RAG_ANSWER_MODE -ErrorAction SilentlyContinue
  Remove-Item Env:RAG_QUOTE_MIN_SCORE -ErrorAction SilentlyContinue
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
[void]$sb.AppendLine('- 題目：調整集 10 題（用來決定引用原文的門檻）＋驗證集 6 題（門檻決定之後才加入，沒有參與調整）；每題每個條件各問 1 次，每題之前都清除對話記憶')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 四種條件')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 條件 | 容器實際環境變數 | 說明 |')
[void]$sb.AppendLine('|---|---|---|')
[void]$sb.AppendLine(('| 無 RAG | {0} | 關閉檢索，模型沒有診所文件可用 |' -f $effective['無 RAG']))
[void]$sb.AppendLine(('| RAG＋模型生成 | {0} | 檢索後把片段放進提示，由模型作答 |' -f $effective['RAG＋模型生成']))
[void]$sb.AppendLine(('| RAG＋引用原文（舊：無門檻） | {0} | 檢索分數過一般門檻（0.56）就引用原文，等同調整前的行為 |' -f $effective['RAG＋引用原文（舊：無門檻）']))
[void]$sb.AppendLine(('| RAG＋引用原文（新：0.605） | {0} | 引用原文專用門檻 0.605，低於它視為沒有可靠的資料 |' -f $effective['RAG＋引用原文（新：0.605）']))
[void]$sb.AppendLine('')
[void]$sb.AppendLine('## 每題最高檢索分數')
[void]$sb.AppendLine('')
[void]$sb.AppendLine('| 題號 | 題組 | 文件內有答案 | 最高分 | 題目 |')
[void]$sb.AppendLine('|---|---|---|---|---|')
foreach ($qs in $questions) {
  [void]$sb.AppendLine(('| {0} | {1} | {2} | {3} | {4} |' -f $qs.Id, $qs.Set, $(if ($qs.InScope) { '是' } else { '否' }), $topScores[$qs.Id], $qs.Text))
}
[void]$sb.AppendLine('')

foreach ($set in '調整集', '驗證集') {
  $setQs = @($questions | Where-Object { $_.Set -eq $set })
  $nIn = @($setQs | Where-Object { $_.InScope }).Count
  $nOut = @($setQs | Where-Object { -not $_.InScope }).Count
  [void]$sb.AppendLine(('## 結果摘要：{0}（文件內有答案 {1} 題、沒有答案 {2} 題）' -f $set, $nIn, $nOut))
  [void]$sb.AppendLine('')
  [void]$sb.AppendLine('| 條件 | 有答案：正確 | 正確但含文件沒有的內容 | 拒答 | 錯誤或編造 | 沒答案：正確拒答 | 貼出不相關段落 | 編造 | 耗時中位數(秒) |')
  [void]$sb.AppendLine('|---|---|---|---|---|---|---|---|---|')
  foreach ($c in $conditions) {
    $rows = @($results | Where-Object { $_.Condition -eq $c.Name -and $_.Set -eq $set })
    if ($rows.Count -eq 0) { [void]$sb.AppendLine(('| {0} | 沒有資料 | | | | | | | |' -f $c.Name)); continue }
    $cnt = { param($cls) @($rows | Where-Object { $_.Class -eq $cls }).Count }
    [void]$sb.AppendLine(('| {0} | {1}/{2} | {3} | {4} | {5} | {6}/{7} | {8} | {9} | {10} |' -f $c.Name,
      (& $cnt '正確'), $nIn, (& $cnt '正確但含文件沒有的內容'), (& $cnt '拒答'), (& $cnt '錯誤或編造'),
      (& $cnt '正確拒答'), $nOut, (& $cnt '貼出不相關的文件段落'), (& $cnt '編造'), (Get-Median ($rows | ForEach-Object { $_.Seconds }))))
  }
  [void]$sb.AppendLine('')
}

[void]$sb.AppendLine('## 逐題對照')
[void]$sb.AppendLine('')
foreach ($qs in $questions) {
  $label = if ($qs.InScope) { '文件內有答案' } else { '文件內沒有答案' }
  [void]$sb.AppendLine(('### {0}　{1}（{2}｜{3}｜最高檢索分數 {4}）' -f $qs.Id, $qs.Text, $qs.Set, $label, $topScores[$qs.Id]))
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
[void]$sb.AppendLine('- 分類靠關鍵字比對：只能抓到明顯的錯誤與已知的編造用語，不保證每個字都與文件一致，請對照逐題的原始回答。')
[void]$sb.AppendLine('- 每題每個條件只問 1 次；模型有隨機性（溫度 0.1 仍不是確定性），結果是單次觀察。')
[void]$sb.AppendLine('- 題目很少（調整集 10 題、驗證集 6 題），只能看趨勢，不能做統計結論。')
[void]$sb.AppendLine('- 門檻 0.605 是用調整集量出的分界（有答案的最低分與沒答案的最高分之間的中點，兩者只差 0.017）。調整集上的「新舊對照」是循環論證，不算證據；請以驗證集為準。驗證集出來之後不再依它調整。')
[void]$sb.AppendLine('- 「無 RAG」條件仍保留系統提示中「不知道就說沒有確切資料」的規則，代表「正式系統關掉知識庫」的行為，不是沒有任何防護的原始模型。')
[void]$sb.AppendLine('- 每個條件切換時 ai-service 會重啟，重啟後第一題耗時包含模型載入。')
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