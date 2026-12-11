#requires -Version 7.0
[CmdletBinding()]
param(
  [string]$RuntimeArchive,
  [string]$OutputDirectory
)
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$project=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
if (-not $RuntimeArchive) { $RuntimeArchive=Join-Path $project 'app/src/main/assets/local-python/python-3.14.10-arm64.zip' }
if (-not $OutputDirectory) { $OutputDirectory=Join-Path $project 'app/src/main/assets/release-notices' }
$runtimeHash='4f0f08385b146594a6e39b10e83c0f08afa0bbc75645fd3a616148d775ae3eb8'
$upstreamHash='423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b'
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $RuntimeArchive).Hash -ne $runtimeHash) {
  throw 'Runtime archive differs from the reviewed 3.14.10 ARM64 asset; re-audit dependencies and set new pin.'
}
function Copy-ZipEntry($Entry,[string]$Dest) {
  if (-not $Entry) { throw "Missing expected archive entry for $Dest" }
  [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($Dest))
  $input=$Entry.Open()
  try { $output=[IO.File]::Create($Dest); try { $input.CopyTo($output) } finally { $output.Dispose() } }
  finally { $input.Dispose() }
}
function Read-ZipEntry($Entry) {
  if (-not $Entry) { throw 'Expected archive entry was not found' }
  $reader=[IO.StreamReader]::new($Entry.Open())
  try { return $reader.ReadToEnd() } finally { $reader.Dispose() }
}
function Open-ChildZip($Entry) {
  if (-not $Entry -or $Entry.Length -gt 8MB) { throw 'Unexpected bundled wheel' }
  $memory=[IO.MemoryStream]::new()
  $input=$Entry.Open()
  try { $input.CopyTo($memory) } finally { $input.Dispose() }
  $memory.Position=0
  return [IO.Compression.ZipArchive]::new($memory)
}
function Export-Wheel($Parent,[string]$Name,[string]$Package,[string]$Summary) {
  $item=$Parent.GetEntry($Name)
  $child=Open-ChildZip $item
  try {
    $licenses=@($child.Entries | Where-Object {
      $_.Name -match '^(?:LICENSE(?:\.[A-Za-z0-9.-]+)?|COPYING(?:\.[A-Za-z0-9.-]+)?|NOTICE(?:\.[A-Za-z0-9.-]+)?|AUTHORS(?:\.[A-Za-z0-9.-]+)?|vendor\.txt)$'
    } | Sort-Object FullName)
    if ($licenses.Count -eq 0) { throw "No license files found in $Name" }
    $dest=Join-Path $OutputDirectory "upstream-wheels/$Package"
    $root=[IO.Path]::GetFullPath($dest).TrimEnd([IO.Path]::DirectorySeparatorChar)+[IO.Path]::DirectorySeparatorChar
    $sb=[Text.StringBuilder]::new()
    [void]$sb.AppendLine("Wheel: $Name (from Python runtime asset $runtimeHash)")
    foreach ($entry in $licenses) {
      $path=[IO.Path]::GetFullPath((Join-Path $root $entry.FullName))
      if (-not $path.StartsWith($root,[StringComparison]::OrdinalIgnoreCase)) { throw "Invalid license path: $($entry.FullName)" }
      Copy-ZipEntry $entry $path
      [void]$sb.AppendLine()
      [void]$sb.AppendLine("--- $($entry.FullName) ---")
      [void]$sb.AppendLine((Read-ZipEntry $entry))
    }
    $sb.ToString() | Set-Content -LiteralPath (Join-Path $OutputDirectory $Summary) -Encoding utf8NoBOM
    return $licenses.Count
  } finally { $child.Dispose() }
}
[void][IO.Directory]::CreateDirectory([IO.Path]::GetFullPath($OutputDirectory))
$rt=[IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $RuntimeArchive).Path)
try {
  Copy-ZipEntry $rt.GetEntry('lib/python3.14/LICENSE.txt') (Join-Path $OutputDirectory 'CPYTHON.txt')
  $pip=Export-Wheel $rt 'lib/python3.14/ensurepip/_bundled/pip-26.2.2-py3-none-any.whl' 'pip-26.2.2' 'PIP.txt'
  $setuptools=Export-Wheel $rt 'lib/python3.14/test/wheeldata/setuptools-79.0.1-py3-none-any.whl' 'setuptools-79.0.1-fixture' 'SETUPTOOLS-TEST-WHEEL.txt'
} finally { $rt.Dispose() }

$urls=[ordered]@{
  'OPENSSL.txt'='https://raw.githubusercontent.com/openssl/openssl/openssl-3.5.9/LICENSE.txt'
  'OPENSSL-ACKNOWLEDGEMENTS.txt'='https://raw.githubusercontent.com/openssl/openssl/openssl-3.5.9/ACKNOWLEDGEMENTS.md'
  'BZIP2.txt'='https://sourceware.org/git/?p=bzip2.git;a=blob_plain;f=LICENSE;hb=bzip2-1.0.8'
  'LIBFFI.txt'='https://raw.githubusercontent.com/libffi/libffi/v3.4.4/LICENSE'
  'XZ.txt'='https://raw.githubusercontent.com/tukaani-project/xz/v5.4.6/COPYING'
  'XZ-LGPL-2.1.txt'='https://raw.githubusercontent.com/tukaani-project/xz/v5.4.6/COPYING.LGPLv2.1'
  'ZSTD.txt'='https://raw.githubusercontent.com/facebook/zstd/v1.5.7/LICENSE'
  'CPYTHON-EXPAT.txt'='https://raw.githubusercontent.com/python/cpython/v3.14.10/Modules/expat/COPYING'
  'CPYTHON-MPDECIMAL.txt'='https://raw.githubusercontent.com/python/cpython/v3.14.10/Modules/_decimal/libmpdec/mpdecimal.h'
  'CPYTHON-HACL-SHA2.txt'='https://raw.githubusercontent.com/python/cpython/v3.14.10/Modules/_hacl/Hacl_Hash_SHA2.c'
}
foreach ($name in $urls.Keys) {
  $destination=Join-Path $OutputDirectory $name
  $temporary="$destination.new"
  & curl.exe --fail --silent --show-error --location --retry 2 --max-time 20 --output $temporary $urls[$name]
  if ($LASTEXITCODE -ne 0 -or (Get-Item -LiteralPath $temporary).Length -lt 100) { throw "Could not retrieve a verified-size upstream license: $($urls[$name])" }
  $body=Get-Content -Raw -LiteralPath $temporary
  if ($body -match '(?im)^\s*(?:<!DOCTYPE|<html)') { throw "Unexpected HTML instead of license: $($urls[$name])" }
  if ($name -in @('CPYTHON-MPDECIMAL.txt','CPYTHON-HACL-SHA2.txt')) {
    $match=[regex]::Match($body,'(?s)\A/\*.*?\*/')
    if (-not $match.Success -or $match.Value -notmatch 'Copyright' -or $match.Value.Length -lt 600) {
      throw "Expected upstream license header not found: $($urls[$name])"
    }
    $match.Value | Set-Content -LiteralPath $temporary -Encoding utf8NoBOM
  }
  Move-Item -LiteralPath $temporary -Destination $destination -Force
}
$componentInfo=@"
THIRD-PARTY COMPONENTS: Android ARM64 local Python runtime
CPython release: 3.14.10, published by Python Software Foundation.
Official release: https://www.python.org/downloads/release/python-31410/
Official ARM64 archive SHA-256: $upstreamHash
Local asset SHA-256: $runtimeHash
Android dependency recipe: https://github.com/python/cpython/blob/v3.14.10/Android/android.py
Launcher source and local packaging recipe: tools/android-python/

CPython.txt preserves the full CPython LICENSE from the corresponding embedded runtime asset.
OpenSSL 3.5.9: Apache-2.0; OPENSSL.txt and OPENSSL-ACKNOWLEDGEMENTS.txt.
SQLite 3.53.4: public domain per https://www.sqlite.org/copyright.html.
Embedded pip 26.2.2 wheel: PIP.txt and original $pip licensed/notice/vendor metadata entries in upstream-wheels.
The original CPython test bundle also contains a setuptools 79.0.1 test wheel: SETUPTOOLS-TEST-WHEEL.txt and $setuptools original entries in upstream-wheels.
CPython Android build inputs include bzip2 1.0.8, libffi 3.4.4, XZ Utils 5.4.6 and zstd 1.5.7; exact versioned upstream notices are included.
Bundled Expat notice and the exact CPython source license headers for libmpdec and HACL SHA2 are included. The app is not endorsed by any of these projects.

This component notice is not a complete bill of materials for the app. Preserve the runtime and
wheel notices together. Separately audit any test fixtures, static/native dependencies, downstream
artifacts and Gradle libraries; general release authorization is not granted by these files.
"@
$componentInfo | Set-Content -LiteralPath (Join-Path $OutputDirectory 'COMPONENTS.txt') -Encoding utf8NoBOM
$urls | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $OutputDirectory 'UPSTREAM-URLS.json') -Encoding utf8NoBOM
$dir=(Resolve-Path -LiteralPath $OutputDirectory).Path.TrimEnd([IO.Path]::DirectorySeparatorChar)+[IO.Path]::DirectorySeparatorChar
Get-ChildItem -Recurse -File -LiteralPath $dir | Where-Object { $_.Name -ne 'SHA256SUMS.txt' } | Sort-Object FullName | ForEach-Object {
  "$( (Get-FileHash -LiteralPath $_.FullName).Hash.ToLowerInvariant() )  $( $_.FullName.Substring($dir.Length).Replace('\','/') )"
} | Set-Content -LiteralPath (Join-Path $dir 'SHA256SUMS.txt') -Encoding utf8NoBOM
"Prepared pinned runtime notices; pip entries=$pip; setuptools fixture entries=$setuptools"
