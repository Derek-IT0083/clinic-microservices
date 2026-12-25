# 診斷：RAG 評測中可疑題目的原始回答，以及 10 題各自的最高檢索分數
if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; exit 2 }
if (-not (Test-Path 'docs\reports\rag-comparison.raw.json')) { Write-Host '找不到 raw.json，請在專案根目錄執行'; exit 2 }
$out = New-Object System.Collections.ArrayList

[void]$out.Add('== 原始回答 ==')
$raw = Get-Content 'docs\reports\rag-comparison.raw.json' -Raw -Encoding UTF8 | ConvertFrom-Json
foreach ($r in $raw) {
  $suspect = ($r.Condition -eq '無 RAG' -and $r.Id -eq 'Q4') -or
             ($r.Condition -like 'RAG*引用原文' -and ($r.Id -eq 'Q2' -or $r.Id -eq 'Q9' -or $r.Id -eq 'Q10'))
  if ($suspect) {
    [void]$out.Add(('[{0}] {1} 分類={2} 耗時={3}s' -f $r.Condition, $r.Id, $r.Class, $r.Seconds))
    [void]$out.Add(('  問：{0}' -f $r.Question))
    [void]$out.Add(('  答：{0}' -f (([string]$r.Answer) -replace "`r?`n", ' ⏎ ')))
    [void]$out.Add(('  來源：{0}' -f $r.Sources))
  }
}

$tok = (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' `
  -Body @{ grant_type = 'password'; client_id = 'clinic-client'; username = 'staff01'; password = 'staff123' }).access_token
$h = @{ Authorization = "Bearer $tok" }
$qs = @(
  @('Q1',  '停車怎麼收費？', $true),            @('Q2',  '第一次看診要帶什麼？', $true),
  @('Q3',  '掛號後想取消，要在什麼時候之前？', $true), @('Q4',  '需要診斷證明書要怎麼辦？', $true),
  @('Q5',  '小孩看診要注意什麼？', $true),      @('Q6',  '過號了怎麼辦？', $true),
  @('Q7',  '第一次來診所的流程是什麼？', $true), @('Q8',  '診所有賣保健食品嗎？', $false),
  @('Q9',  '診所幾點營業？', $false),          @('Q10', '診所可以刷信用卡嗎？', $false)
)
[void]$out.Add('')
[void]$out.Add('== 每題最高檢索分數（聊天用的門檻是 0.56，這裡不過濾） ==')
foreach ($q in $qs) {
  $u = 'http://localhost:8080/api/ai/knowledge/search?topK=2&q=' + [uri]::EscapeDataString($q[1])
  $items = @(Invoke-RestMethod -Uri $u -Headers $h | ForEach-Object { $_ })
  $top = $items | Select-Object -First 1
  $scope = if ($q[2]) { '有答案' } else { '沒答案' }
  [void]$out.Add(('{0,-4} {1}  最高分 {2:N3}  {3}#{4}  {5}' -f $q[0], $scope, $top.score, $top.source, $top.chunk, $q[1]))
}

$path = Join-Path (Get-Location).Path 'docs\reports\rag-diagnose.txt'
[IO.File]::WriteAllLines($path, $out, (New-Object Text.UTF8Encoding($false)))
Write-Host ('已寫入 ' + $path)