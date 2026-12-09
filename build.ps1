if ($PSVersionTable.PSVersion -lt [version]'7.3') {
    # Only PowerShell 7.3+ stops on a failing javac/d8/aapt2; 5.1 would package stale classes.
    throw 'Run this build with pwsh 7.3 or later.'
}
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

$toolRoot = Join-Path $PSScriptRoot '..\pipepipe-tab3'
$sdk = Join-Path $toolRoot 'android-sdk\build-tools\36.0.0'
$androidJar = Join-Path $toolRoot 'android-sdk\platforms\android-37.0\android.jar'
$javaHome = Join-Path $toolRoot 'jdk\jdk-25.0.5.1+2'
$env:JAVA_HOME = (Resolve-Path -LiteralPath $javaHome).Path
$build = Join-Path $PSScriptRoot 'build'
$classes = Join-Path $build 'classes'
$keystore = Join-Path $PSScriptRoot 'saucersweep-debug.keystore'
$output = Join-Path $PSScriptRoot 'SaucerSweep-Tab3.apk'
# Start from empty class output so deleted or renamed classes never ship.
if (Test-Path -LiteralPath $classes) { Remove-Item -LiteralPath $classes -Recurse -Force }
New-Item -ItemType Directory -Path $classes -Force | Out-Null

$sourceFiles = (Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -File).FullName
& (Join-Path $javaHome 'bin\javac.exe') --release 8 -classpath $androidJar -d $classes @sourceFiles
$classFiles = (Get-ChildItem -LiteralPath $classes -Filter '*.class' -File -Recurse).FullName
& (Join-Path $sdk 'd8.bat') --min-api 25 --lib $androidJar --output $build @classFiles
$resourceArchive = Join-Path $build 'resources.zip'
& (Join-Path $sdk 'aapt2.exe') compile --dir (Join-Path $PSScriptRoot 'res') -o $resourceArchive
& (Join-Path $sdk 'aapt2.exe') link -I $androidJar --manifest (Join-Path $PSScriptRoot 'AndroidManifest.xml') -o (Join-Path $build 'unsigned.apk') $resourceArchive
Push-Location -LiteralPath $build
try {
    & (Join-Path $sdk 'aapt.exe') add 'unsigned.apk' 'classes.dex'
    & (Join-Path $sdk 'zipalign.exe') -f 4 'unsigned.apk' 'aligned.apk'
} finally {
    Pop-Location
}

if (-not (Test-Path -LiteralPath $keystore)) {
    & (Join-Path $javaHome 'bin\keytool.exe') -genkeypair -keystore $keystore -storepass android -keypass android -alias saucersweep -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Saucer Sweep local development'
}
& (Join-Path $sdk 'apksigner.bat') sign --ks $keystore --ks-pass pass:android --key-pass pass:android --ks-key-alias saucersweep --out $output (Join-Path $build 'aligned.apk')
& (Join-Path $sdk 'apksigner.bat') verify --min-sdk-version 25 $output
Get-Item -LiteralPath $output | Select-Object FullName,Length
