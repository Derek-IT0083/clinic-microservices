$k = $args[0]
$tok = (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' -Body @{grant_type='password';client_id='clinic-client';username='staff01';password='staff123'}).access_token
$h = @{ Authorization = "Bearer $tok" }
foreach ($f in $args[1..($args.Count - 1)]) {
  $q = (Get-Content "$f.txt" -Raw -Encoding UTF8).Trim()
  $u = "http://localhost:8080/api/ai/knowledge/search?topK=$k&q=" + [uri]::EscapeDataString($q)
  $items = @(Invoke-RestMethod -Uri $u -Headers $h | ForEach-Object { $_ })
  "--- $f  k=$k  共 $($items.Count) 筆"
  $items | ForEach-Object { '{0:N3}  {1}#{2}' -f $_.score, $_.source, $_.chunk }
}