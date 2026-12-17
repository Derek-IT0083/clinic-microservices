$base = 'http://localhost:8000/api/v2/tenants/SpringAiTenant/databases/SpringAiDatabase'
$cols = @(Invoke-RestMethod "$base/collections" | ForEach-Object { $_ })
$col = $cols | Where-Object { $_.name -eq 'clinic_knowledge' } | Select-Object -First 1
"collection id: $($col.id)"
"count: " + (Invoke-RestMethod "$base/collections/$($col.id)/count")
$r = Invoke-RestMethod -Method Post -Uri "$base/collections/$($col.id)/get" -ContentType 'application/json' -Body '{"include":["metadatas"],"limit":100}'
for ($i = 0; $i -lt @($r.ids).Count; $i++) {
  '{0}#{1}  {2}' -f $r.metadatas[$i].source, $r.metadatas[$i].chunk, $r.ids[$i]
}