param([Parameter(Mandatory)][string]$NdkRoot)
$ErrorActionPreference = 'Stop'
$project = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$pythonVersion = '3.14.10'
$pythonSha256 = '423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b'
$stage = Join-Path $project 'app/build/android-python'
$upstream = Join-Path $stage 'upstream'
$assetDir = Join-Path $project 'app/src/main/assets/local-python'
New-Item -ItemType Directory -Force -Path $stage,$upstream,$assetDir | Out-Null
$name = "python-$pythonVersion-aarch64-linux-android.tar.gz"
$archive = Join-Path $stage $name
if (-not (Test-Path -LiteralPath $archive)) {
    $temp = "$archive.new"
    & curl.exe -fLsS --retry 2 --max-time 180 -o $temp "https://www.python.org/ftp/python/$pythonVersion/$name"
    if ($LASTEXITCODE -ne 0) { throw 'Could not download official Python ARM64 archive' }
    if ((Get-FileHash -Algorithm SHA256 -LiteralPath $temp).Hash -ne $pythonSha256) { throw 'Official Python archive SHA256 mismatch' }
    Move-Item -LiteralPath $temp -Destination $archive -Force
}
if ((Get-FileHash -Algorithm SHA256 -LiteralPath $archive).Hash -ne $pythonSha256) { throw 'Cached Python archive SHA256 mismatch' }
$prefix = Join-Path $upstream 'prefix'
$libDir = Join-Path $prefix 'lib'
& tar.exe -xf $archive -C $upstream 'prefix/include/python3.14' 'prefix/lib/python3.14' 'prefix/lib/libpython3.14.so' 'prefix/lib/libpython3.so' 'prefix/lib/libcrypto_python.so' 'prefix/lib/libssl_python.so' 'prefix/lib/libsqlite3_python.so' 'prefix/lib/ossl-modules'
if ($LASTEXITCODE -ne 0) { throw 'Could not extract the official Python distribution' }
Copy-Item -LiteralPath (Join-Path $libDir 'libsqlite3_python.so') -Destination (Join-Path $libDir 'libsqlite3.so.0') -Force
$compiler = Join-Path $NdkRoot 'toolchains/llvm/prebuilt/windows-x86_64/bin/clang.exe'
$launcher = Join-Path $prefix 'python3'
& $compiler --target=aarch64-linux-android26 -fPIE -pie -O2 '-Wl,-z,max-page-size=16384' -I (Join-Path $prefix 'include/python3.14') -L $libDir '-lpython3.14' -o $launcher (Join-Path $PSScriptRoot 'python_main.c')
if ($LASTEXITCODE -ne 0) { throw 'Could not build the native Python launcher' }
$destination = Join-Path $assetDir 'python-3.14.10-arm64.zip'
& tar.exe -a -cf $destination -C $prefix 'python3' 'lib'
if ($LASTEXITCODE -ne 0) { throw 'Could not package Android Python runtime' }
Get-FileHash -Algorithm SHA256 -LiteralPath $destination
