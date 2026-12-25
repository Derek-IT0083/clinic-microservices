foreach ($s in 'patient','schedule','appointment','ai') {
  $r = Invoke-WebRequest "http://localhost:8080/docs/$s/v3/api-docs" -UseBasicParsing
  $j = $r.Content | ConvertFrom-Json
  $paths = @($j.paths.PSObject.Properties.Name)
  $internal = @($paths | Where-Object { $_ -like '/api/internal*' }).Count
  "{0,-12} HTTP {1}  端點數={2}  內部端點={3}" -f $s, $r.StatusCode, $paths.Count, $internal
}