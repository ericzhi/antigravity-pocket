#requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [ValidateSet('PublicSideload','GooglePlay')][string]$Channel = 'PublicSideload',
    [string]$SdkRoot = $env:ANDROID_HOME,
    [ValidateRange(1,255)][int]$PlayMinimumTarget = 36,
    [string]$ApprovedSigningCertificateSha256
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
function Get-ZipDigest($Entry) {
    $stream = $Entry.Open()
    $hasher = [System.Security.Cryptography.SHA256]::Create()
    try { return ([BitConverter]::ToString($hasher.ComputeHash($stream))).Replace('-','').ToLowerInvariant() }
    finally { $hasher.Dispose(); $stream.Dispose() }
}
function Get-ChildZip($Entry) {
    # The Python bundle is the only nested ZIP recognized by this version of the gate.
    # Copy into memory so ZipArchive receives a seekable stream, with a fixed size cap.
    if ($Entry.Length -gt 32MB) { throw 'Unexpected Python bundle size (greater than 32 MiB).' }
    $buffer = [System.IO.MemoryStream]::new()
    $source = $Entry.Open()
    try { $source.CopyTo($buffer) } finally { $source.Dispose() }
    $buffer.Position = 0
    return [System.IO.Compression.ZipArchive]::new($buffer, [System.IO.Compression.ZipArchiveMode]::Read)
}
$apkPath = (Resolve-Path -LiteralPath $Apk).Path
$failures = [System.Collections.Generic.List[string]]::new()
$external = [System.Collections.Generic.List[string]]::new()
$pythonDigest = $null
$pythonAsset = 'assets/local-python/python-3.14.10-arm64.zip'
$archive = [System.IO.Compression.ZipFile]::OpenRead($apkPath)
try {
    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -match '(?i)(^|/)(?:agy(?:[-_.].*)?|bash|busybox|git|node)(?:\.so|\.zip|\.tgz|\.tar\.gz)?$') {
            $external.Add($entry.FullName)
        }
        if ($entry.FullName.StartsWith('assets/local-python/') -and $entry.FullName -ne $pythonAsset) {
            $failures.Add("Unreviewed Python asset: " + $entry.FullName)
        }
    }
    if ($external.Count) { $failures.Add("An expected external-only executable or archive may be bundled: " + ($external -join ', ')) }
    $python = $archive.GetEntry($pythonAsset)
    if ($python) {
        $pythonDigest = Get-ZipDigest $python
        $runtime = Get-ChildZip $python
        try {
            $needed = @(
                'python3',
                'lib/python3.14/LICENSE.txt',
                'lib/libpython3.14.so',
                'lib/libssl_python.so',
                'lib/libcrypto_python.so',
                'lib/libsqlite3_python.so'
            )
            foreach ($name in $needed) {
                if (-not $runtime.GetEntry($name)) { $failures.Add("Python archive missing expected entry: " + $name) }
            }
            $pip = @($runtime.Entries | Where-Object { $_.FullName -like 'lib/python3.14/ensurepip/_bundled/pip-*.whl' })
            if ($pip.Count -ne 1) { $failures.Add('Expected exactly one identifiable bundled pip wheel.') }
        } finally { $runtime.Dispose() }
        foreach ($notice in @('CPYTHON', 'OPENSSL', 'PIP', 'COMPONENTS')) {
            $name = "assets/release-notices/$notice.txt"
            $entry = $archive.GetEntry($name)
            if (-not $entry -or $entry.Length -lt 60) { $failures.Add("Python bundled without review-ready notice: " + $name) }
        }
    }
} finally { $archive.Dispose() }

if (-not $SdkRoot) {
    $defaultSdk = Join-Path $HOME 'Android/Sdk'
    if (Test-Path -LiteralPath $defaultSdk) { $SdkRoot = $defaultSdk }
}
$targetSdk = $null
$debuggable = $null
$certificate = @()
$buildTools = $null
if ($SdkRoot) {
    $buildTools = Get-ChildItem -Directory -LiteralPath (Join-Path $SdkRoot 'build-tools') -ErrorAction SilentlyContinue |
        Where-Object { (Test-Path -LiteralPath (Join-Path $_.FullName 'aapt2.exe')) -and (Test-Path -LiteralPath (Join-Path $_.FullName 'apksigner.bat')) } |
        Sort-Object Name -Descending | Select-Object -First 1
}
if ($buildTools) {
    $env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else {
        $localJdk = Join-Path $HOME 'Android/jdk-17'
        if (Test-Path -LiteralPath (Join-Path $localJdk 'bin/java.exe')) { $localJdk }
    }
    $aapt = Join-Path $buildTools.FullName 'aapt2.exe'
    $signer = Join-Path $buildTools.FullName 'apksigner.bat'
    $badging = & $aapt dump badging $apkPath 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { $failures.Add('aapt2 could not read the APK manifest.') }
    if ($badging -match "targetSdkVersion:'(\d+)'") { $targetSdk = [int]$Matches[1] }
    $debuggable = $badging -match '(?m)^application-debuggable'
    if ($debuggable) { $failures.Add('APK is debuggable.') }

    $signing = & $signer verify --print-certs $apkPath 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { $failures.Add('apksigner failed to verify the APK signature.') }
    $certificate = @([regex]::Matches($signing,'(?mi)certificate SHA-256 digest:\s*([a-f0-9]{64})') |
        ForEach-Object { $_.Groups[1].Value.ToLowerInvariant() } | Select-Object -Unique)
    if (!$ApprovedSigningCertificateSha256 -or $ApprovedSigningCertificateSha256 -notmatch '^[A-Fa-f0-9]{64}$') {
        $failures.Add('An independently confirmed release-signing certificate SHA-256 must be specified.')
    } elseif ($certificate.Count -ne 1 -or $certificate[0] -ne $ApprovedSigningCertificateSha256.ToLowerInvariant()) {
        $failures.Add('APK signer does not match the specified single approved release certificate.')
    }
} else {
    $failures.Add('Android build-tools (aapt2 and apksigner) needed for manifest/signature verification.')
}
if ($null -eq $targetSdk) { $failures.Add('APK target SDK could not be independently read.') }
if ($Channel -eq 'GooglePlay' -and $null -ne $targetSdk -and $targetSdk -lt $PlayMinimumTarget) {
    $failures.Add("APK target SDK " + $targetSdk + " is lower than configured Google Play minimum " + $PlayMinimumTarget + '.')
}

[ordered]@{
    scope = 'APK mechanical preflight only; never distribution authorization or complete dependency/notice review.'
    result = if ($failures.Count) { 'blocked' } else { 'mechanical-pass-only' }
    channel = $Channel
    apk = $apkPath
    apkSha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $apkPath).Hash.ToLowerInvariant()
    targetSdk = $targetSdk
    debuggable = $debuggable
    signerSha256 = $certificate
    pythonBundled = [bool]$pythonDigest
    pythonArchiveSha256 = $pythonDigest
    possibleUnexpectedRuntimeFiles = $external.ToArray()
    blockers = $failures.ToArray()
} | ConvertTo-Json -Depth 4
if ($failures.Count) { exit 2 }
