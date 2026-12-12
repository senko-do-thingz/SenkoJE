param(
    [string]$DistDir = "target/dist",
    [string]$OutputFile = ""
)

$ErrorActionPreference = "Stop"

# Tạo tệp mã băm SHA-256 chuẩn cho toàn bộ gói cài đặt phát hành trong thư mục đích
if (-not (Test-Path -LiteralPath $DistDir -PathType Container)) {
    Write-Error "Distribution directory does not exist: $DistDir"
    exit 1
}

if ([string]::IsNullOrWhiteSpace($OutputFile)) {
    $OutputFile = Join-Path $DistDir "SHA256SUMS.txt"
}

$patterns = @("*.exe", "*.msi", "*.dmg", "*.pkg", "*.deb", "*.rpm", "*.zip", "*.tar.gz")
$files = @()
foreach ($pattern in $patterns) {
    $files += Get-ChildItem -Path $DistDir -Filter $pattern -File -ErrorAction SilentlyContinue
}
$files = $files | Sort-Object -Property Name -Unique

if ($files.Count -eq 0) {
    Write-Error "No release artifacts found in $DistDir"
    exit 1
}

$lines = foreach ($file in $files) {
    $hash = (Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $($file.Name)"
}

Set-Content -LiteralPath $OutputFile -Value $lines -Encoding ascii
Write-Output "Generated SHA-256 checksums at ${OutputFile}:"
Get-Content -LiteralPath $OutputFile
