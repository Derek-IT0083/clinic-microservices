$tok = (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' -Body @{grant_type='password';client_id='clinic-client';username='staff01';password='staff123'}).access_token
$h = @{ Authorization = "Bearer $tok" }
foreach ($f in $args) {
  $q = (Get-Content "$f.txt" -Raw -Encoding UTF8).Trim()
  $u = 'http://localhost:8080/api/ai/knowledge/search?topK=20&q=' + [uri]::EscapeDataString($q)
  $r = Invoke-RestMethod -Uri $u -Headers $h
  $items = @($r | ForEach-Object { $_ })
  "--- $f  共 $($items.Count) 筆"
  $items | Select-Object -First 7 | ForEach-Object { '{0:N3}  {1}#{2}' -f $_.score, $_.source, $_.chunk }
}