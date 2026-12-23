$min = 0.60
$fail = $false
foreach ($m in 'patient-service', 'schedule-service', 'appointment-service', 'ai-service') {
  $file = Join-Path $PSScriptRoot "..\..\$m\target\site\jacoco\jacoco.csv"
  if (-not (Test-Path $file)) {
    '{0,-20} 沒有覆蓋率報告  失敗' -f $m
    $fail = $true
    continue
  }
  $rows = Import-Csv $file
  $missed  = ($rows | ForEach-Object { [int]$_.LINE_MISSED }  | Measure-Object -Sum).Sum
  $covered = ($rows | ForEach-Object { [int]$_.LINE_COVERED } | Measure-Object -Sum).Sum
  $ratio = $covered / [math]::Max(1, $missed + $covered)
  $ok = $ratio -ge $min
  '{0,-20} {1,7:P1}  ({2}/{3} 行)  {4}' -f $m, $ratio, $covered, ($missed + $covered), $(if ($ok) { '通過' } else { '未達 60%' })
  if (-not $ok) { $fail = $true }
}
if ($fail) { exit 1 } else { exit 0 }