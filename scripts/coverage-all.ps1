foreach ($m in 'patient-service','schedule-service','appointment-service','ai-service') {
  & "$PSScriptRoot\coverage.ps1" $m
  ''
}