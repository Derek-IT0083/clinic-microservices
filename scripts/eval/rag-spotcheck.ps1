# 抽出評測報告的結果摘要，以及幾筆需要人工確認的原始回答，寫成文字檔（避開主控台的顯示問題）
if ('內科'.Length -ne 2) { Write-Host '腳本編碼錯誤：請另存成 UTF-8（含 BOM）'; exit 2 }
$dir = 'docs\reports'
$out = New-Object System.Collections.ArrayList

$md = Get-Content (Join-Path $dir 'rag-comparison.md') -Raw -Encoding UTF8
$s = $md.IndexOf('## 結果摘要：調整集')
$e = $md.IndexOf('## 逐題對照')
if ($s -ge 0 -and $e -gt $s) { [void]$out.Add($md.Substring($s, $e - $s)) }
else { [void]$out.Add('找不到結果摘要區段：報告可能不是新版') }

[void]$out.Add('== 抽查的原始回答 ==')
$raw = Get-Content (Join-Path $dir 'rag-comparison.raw.json') -Raw -Encoding UTF8 | ConvertFrom-Json
$picks = @(
  @('無 RAG', 'Q4'), @('無 RAG', 'Q6'),
  @('RAG＋模型生成', 'Q9'), @('RAG＋模型生成', 'H5'),
  @('RAG＋引用原文（舊：無門檻）', 'H6'),
  @('RAG＋引用原文（新：0.605）', 'Q8'), @('RAG＋引用原文（新：0.605）', 'H5'), @('RAG＋引用原文（新：0.605）', 'H6')
)
foreach ($p in $picks) {
  $r = $raw | Where-Object { $_.Condition -eq $p[0] -and $_.Id -eq $p[1] } | Select-Object -First 1
  if ($r) {
    [void]$out.Add(('[{0}] {1} 分類={2} 耗時={3}s 最高分={4}' -f $r.Condition, $r.Id, $r.Class, $r.Seconds, $r.TopScore))
    [void]$out.Add(('  問：{0}' -f $r.Question))
    [void]$out.Add(('  答：{0}' -f (([string]$r.Answer) -replace "`r?`n", ' ⏎ ')))
  } else {
    [void]$out.Add(('[{0}] {1} 找不到（條件名稱不符，報告可能不是新版）' -f $p[0], $p[1]))
  }
}
$path = Join-Path (Get-Location).Path (Join-Path $dir 'rag-spotcheck.txt')
[IO.File]::WriteAllLines($path, $out, (New-Object Text.UTF8Encoding($false)))
Write-Host ('已寫入 ' + $path)