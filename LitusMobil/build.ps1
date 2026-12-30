# APK derler:  powershell -ExecutionPolicy Bypass -File build.ps1 -Sdk <klasor> -Jdk <klasor>
#   Sdk: icinde build-tools (aapt2.exe, zipalign.exe, lib\d8.jar, lib\apksigner.jar) ve android.jar bulunan klasor. Android Studio SDK'si da olur.
# Ilk derlemede imza\ klasorunde anahtar olusturulur. Ayni anahtar olmadan sonraki surum eskisinin uzerine kurulamaz: YEDEKLE, PAYLASMA.
param([string]$Sdk = $env:ANDROID_HOME, [string]$Jdk = $env:JAVA_HOME, [switch]$SkipTests)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
function Find-One([string]$name, [string]$dir) { $f = Get-ChildItem $dir -Recurse -Filter $name -File | Sort-Object FullName | Select-Object -Last 1; if (-not $f) { throw "$name bulunamadi: $dir" }; $f.FullName }
function Invoke-Tool([string]$exe) { $flat = @(foreach ($a in $args) { $a }); & $exe $flat; if ($LASTEXITCODE) { throw "$(Split-Path $exe -Leaf) hata verdi ($LASTEXITCODE)" } }
$aapt2 = Find-One 'aapt2.exe' $Sdk; $zipalign = Find-One 'zipalign.exe' $Sdk; $d8 = Find-One 'd8.jar' $Sdk; $apksigner = Find-One 'apksigner.jar' $Sdk; $android = Find-One 'android.jar' $Sdk; $lambda = Find-One 'core-lambda-stubs.jar' $Sdk
$java = Join-Path $Jdk 'bin\java.exe'; $javac = Join-Path $Jdk 'bin\javac.exe'

$obj = Join-Path $env:TEMP ("litus_mobil_" + [guid]::NewGuid().ToString('N')); $dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force $obj, "$obj\classes", "$obj\gen", "$obj\test", $dist | Out-Null
try {
    $core = (Get-ChildItem "$root\src" -Recurse -Filter *.java).FullName
    if (-not $SkipTests) {
        Invoke-Tool $javac -encoding UTF-8 '-Xlint:-options' -source 8 -target 8 -d "$obj\test" $core (Get-ChildItem "$root\test" -Filter *.java).FullName
        Invoke-Tool $java '-Dstdout.encoding=UTF-8' -cp "$obj\test" com.litusscanner.mobil.Testler "$root\assets"
    }
    Invoke-Tool $aapt2 compile --dir "$root\res" -o "$obj\res.zip"
    Invoke-Tool $aapt2 link -o "$obj\app.apk" -I $android --manifest "$root\AndroidManifest.xml" -A "$root\assets" --java "$obj\gen" "$obj\res.zip"
    Invoke-Tool $javac -encoding UTF-8 '-Xlint:-options' -source 8 -target 8 -bootclasspath "$android;$lambda" -d "$obj\classes" $core (Get-ChildItem "$root\src-android", "$obj\gen" -Recurse -Filter *.java).FullName
    [IO.File]::WriteAllLines("$obj\classes.txt", [string[]](Get-ChildItem "$obj\classes" -Recurse -Filter *.class).FullName)
    Invoke-Tool $java -cp $d8 com.android.tools.r8.D8 --release --min-api 26 --lib $android --output $obj "@$obj\classes.txt"
    Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::Open("$obj\app.apk", 'Update')
    [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$obj\classes.dex", 'classes.dex'); $zip.Dispose()
    Invoke-Tool $zipalign -f -p 4 "$obj\app.apk" "$obj\aligned.apk"

    $keys = Join-Path $root 'imza'; $store = Join-Path $keys 'litus-mobil.p12'; $pass = Join-Path $keys 'parola.txt'
    if (-not (Test-Path $store)) {
        New-Item -ItemType Directory -Force $keys | Out-Null
        $b = New-Object byte[] 24; $rng = [Security.Cryptography.RandomNumberGenerator]::Create(); $rng.GetBytes($b); $rng.Dispose()
        [IO.File]::WriteAllText($pass, -join ($b | ForEach-Object { $_.ToString('x2') }))
        $env:LITUS_KEYPASS = [IO.File]::ReadAllText($pass)
        Invoke-Tool (Join-Path $Jdk 'bin\keytool.exe') -genkeypair -keystore $store -storetype PKCS12 -alias litus -keyalg RSA -keysize 3072 -validity 10950 -dname 'CN=LitusScanner Mobil' '-storepass:env' LITUS_KEYPASS
    }
    $out = Join-Path $dist 'LitusScanner-Mobil.apk'
    Invoke-Tool $java -jar $apksigner sign --ks $store --ks-key-alias litus --ks-pass "file:$pass" --v4-signing-enabled false --out $out "$obj\aligned.apk"
    Invoke-Tool $java -jar $apksigner verify --print-certs $out
    "Hazir: $out ({0:N0} KB)" -f ((Get-Item $out).Length / 1KB)
} finally { $env:LITUS_KEYPASS = $null; Remove-Item -Recurse -Force $obj }
