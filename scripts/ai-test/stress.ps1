$base = 'http://localhost:8080/api/ai'
function Get-Token {
  (Invoke-RestMethod -Method Post -Uri 'http://localhost:8180/realms/clinic/protocol/openid-connect/token' -Body @{grant_type='password';client_id='clinic-client';username='staff01';password='staff123'}).access_token
}
function Upload($file) {
  $tok = Get-Token
  $out = curl.exe -s -X POST "$base/knowledge/documents" -H "Authorization: Bearer $tok" -F "file=@$file"
  "UPLOAD $file -> $out"
}
function Remove($src) {
  $tok = Get-Token
  $out = curl.exe -s -X DELETE "$base/knowledge/documents?source=$src" -H "Authorization: Bearer $tok"
  "DELETE $src -> $out"
}
function Check($label) {
  $tok = Get-Token
  $h = @{ Authorization = "Bearer $tok" }
  $parts = foreach ($f in 'q5','q3','q6') {
    $q = (Get-Content "$f.txt" -Raw -Encoding UTF8).Trim()
    $u = "$base/knowledge/search?topK=2&q=" + [uri]::EscapeDataString($q)
    $items = @(Invoke-RestMethod -Uri $u -Headers $h | ForEach-Object { $_ })
    "$f=" + (($items | ForEach-Object { '{0}#{1}' -f $_.source, $_.chunk }) -join ',')
  }
  "CHECK[$label] " + ($parts -join '  ')
  ''
}

Upload 'knowledge\clinic-guide.md';  Check '1 guide 首次'
Upload 'knowledge\clinic-faq.md';    Check '2 faq 首次'
Upload 'knowledge\clinic-guide.md';  Check '3 guide 重傳'
Upload 'knowledge\clinic-faq.md';    Check '4 faq 重傳'
Remove 'clinic-faq.md';              Check '5 faq 刪除'
Upload 'knowledge\clinic-faq.md';    Check '6 faq 刪除後再傳'