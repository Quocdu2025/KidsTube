# Phát hành bản app mới lên GitHub. Điện thoại sẽ tự thấy "Có bản mới".
#
# Cách dùng (chạy trong thư mục KidsTube, trên máy tính này):
#   .\release.ps1 -Notes "Sửa lỗi ..."
#   .\release.ps1 -Notes "..." -Version 3.0     # tự đặt số phiên bản
#
# QUAN TRỌNG: phải build trên máy này (khoá ký ở %USERPROFILE%\.android\debug.keystore).
# Nếu ký bằng khoá khác, điện thoại sẽ không cài đè được.

param(
    [string]$Notes = "",
    [string]$Version = ""
)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
$utf8 = New-Object System.Text.UTF8Encoding($false)

# Chạy lệnh ngoài (git, gh, gradlew): chỉ coi là lỗi khi mã thoát khác 0,
# không coi các dòng cảnh báo in ra stderr là lỗi (PowerShell 5.1).
function Exec([string]$what, [scriptblock]$cmd) {
    $ErrorActionPreference = "Continue"
    & $cmd 2>&1 | ForEach-Object { Write-Host $_ }
    if ($LASTEXITCODE -ne 0) { throw "$what thất bại (mã $LASTEXITCODE)" }
}

$repo = ((Get-Content gradle.properties) | Where-Object { $_ -match '^kt\.repo=' }) -replace '^kt\.repo=', ''
if (-not $repo) { throw "Chưa đặt kt.repo trong gradle.properties" }

# 1. Tăng số phiên bản
$gradleFile = Join-Path $PSScriptRoot "app\build.gradle.kts"
$g = [IO.File]::ReadAllText($gradleFile, $utf8)
$code = [int]([regex]::Match($g, 'versionCode = (\d+)').Groups[1].Value) + 1
$oldName = [regex]::Match($g, 'versionName = "([^"]+)"').Groups[1].Value
if (-not $Version) {
    $parts = $oldName.Split('.')
    $parts[$parts.Length - 1] = [string]([int]$parts[$parts.Length - 1] + 1)
    $Version = $parts -join '.'
}
$g = $g -replace 'versionCode = \d+', "versionCode = $code"
$g = $g -replace 'versionName = "[^"]+"', "versionName = `"$Version`""
[IO.File]::WriteAllText($gradleFile, $g, $utf8)
Write-Host "==> Phiên bản mới: $Version (code $code)"

# 2. Build
Exec "Build" { .\gradlew.bat assembleRelease --console=plain -q }
$tmp = Join-Path $env:TEMP "kidstube-release"
New-Item -ItemType Directory -Force $tmp | Out-Null
$apk = Join-Path $tmp "KidsTube.apk"
Copy-Item "app\build\outputs\apk\release\app-release.apk" $apk -Force

# 3. Đẩy mã nguồn, tạo Release kèm file APK
$tag = "v$Version"
Exec "git add" { git add -A }
Exec "git commit" { git commit -q -m "Phát hành $Version" }
Exec "git push" { git push -q }
if (-not $Notes) { $Notes = "Bản $Version" }
Exec "Tạo release" { gh release create $tag $apk --repo $repo --title "Kids Tube $Version" --notes $Notes }

# 4. Cập nhật update.json SAU khi APK đã có trên GitHub
$info = [ordered]@{
    versionCode = $code
    versionName = $Version
    apk         = "https://github.com/$repo/releases/download/$tag/KidsTube.apk"
    notes       = $Notes
}
[IO.File]::WriteAllText((Join-Path $PSScriptRoot "update.json"), ($info | ConvertTo-Json), $utf8)
Exec "git add" { git add update.json }
Exec "git commit" { git commit -q -m "update.json -> $Version" }
Exec "git push" { git push -q }
Write-Host "==> Xong! Điện thoại sẽ thấy bản $Version (tự kiểm tra 6 giờ/lần, hoặc Cài đặt phụ huynh > Kiểm tra cập nhật)."
