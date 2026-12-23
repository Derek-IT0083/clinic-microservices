param([Parameter(Mandatory=$true)][string]$Module)
$file = Join-Path $Module 'target\site\jacoco\jacoco.csv'
if (-not (Test-Path $file)) { "$Module : 沒有報告（沒有測試，或還沒執行 mvn verify）"; return }
$rows = Import-Csv $file
$missed  = ($rows | ForEach-Object { [int]$_.LINE_MISSED }  | Measure-Object -Sum).Sum
$covered = ($rows | ForEach-Object { [int]$_.LINE_COVERED } | Measure-Object -Sum).Sum
"{0}: 行覆蓋率 {1:P1}（{2}/{3} 行）" -f $Module, ($covered / [math]::Max(1, $missed + $covered)), $covered, ($missed + $covered)
$rows | Sort-Object { [int]$_.LINE_MISSED } -Descending | Select-Object -First 8 `
  @{n='類別';e={$_.PACKAGE + '.' + $_.CLASS}}, @{n='未覆蓋';e={[int]$_.LINE_MISSED}}, @{n='已覆蓋';e={[int]$_.LINE_COVERED}} | Format-Table -AutoSize