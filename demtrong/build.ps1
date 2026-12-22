# Build DemTrong.apk không cần Gradle. Chạy: powershell -ExecutionPolicy Bypass -File demtrong\build.ps1 [-Install]
# Cần JDK 17, Android build-tools 35 và platform 35. Chỉ thư mục bằng -Tools, bên trong có:
#   jdk\<jdk-17...>\bin, bt\<android-15>\aapt2.exe, pf\<android-35>\android.jar
param([string]$Tools = 'E:\O0987\.android-tools\x', [switch]$Install, [string]$Adb = 'adb')
$ErrorActionPreference = 'Stop'
$jdk = (Get-ChildItem "$Tools\jdk" -Directory | Select-Object -First 1).FullName
$bt = (Get-ChildItem "$Tools\bt" -Directory | Select-Object -First 1).FullName
$jar = (Get-ChildItem "$Tools\pf" -Directory | Select-Object -First 1).FullName + '\android.jar'
$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"
$out = Join-Path $PSScriptRoot 'build'
function Invoke-Tool { param([string]$Exe, [string[]]$Arguments) & $Exe @Arguments; if ($LASTEXITCODE -ne 0) { throw "$Exe lỗi $LASTEXITCODE" } }

if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory "$out\gen", "$out\classes", "$out\test" | Out-Null
Push-Location $PSScriptRoot
try {
    # Kiểm tra bộ máy đánh trống trước khi đóng gói
    Invoke-Tool "$jdk\bin\javac.exe" @('-encoding', 'UTF-8', '-d', "$out\test", 'src\vn\demtrong\Kit.java', 'src\vn\demtrong\Style.java', 'src\vn\demtrong\Engine.java', 'test\EngineTest.java')
    Invoke-Tool "$jdk\bin\java.exe" @('-Dfile.encoding=UTF-8', '-cp', "$out\test", 'vn.demtrong.EngineTest', 'assets')

    Invoke-Tool "$bt\aapt2.exe" @('compile', '--dir', 'res', '-o', "$out\res.zip")
    Invoke-Tool "$bt\aapt2.exe" @('link', '-I', $jar, '--manifest', 'AndroidManifest.xml', '-A', 'assets', '--java', "$out\gen", '-o', "$out\base.apk", "$out\res.zip")
    $src = @(Get-ChildItem 'src', "$out\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
    Invoke-Tool "$jdk\bin\javac.exe" (@('-encoding', 'UTF-8', '-Xlint:-options', '--release', '11', '-classpath', $jar, '-d', "$out\classes") + $src)
    $cls = @(Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName })
    Invoke-Tool "$bt\d8.bat" (@('--release', '--min-api', '29', '--lib', $jar, '--output', $out) + $cls)
    Invoke-Tool "$jdk\bin\jar.exe" @('uf0', "$out\base.apk", '-C', $out, 'classes.dex')
    Invoke-Tool "$bt\zipalign.exe" @('-f', '-P', '16', '4', "$out\base.apk", "$out\aligned.apk")
    # Khoá ký thử nghiệm chuẩn của Android; bản đưa lên cửa hàng phải ký bằng khoá riêng
    $key = "$env:USERPROFILE\.android\debug.keystore"
    if (-not (Test-Path $key)) {
        New-Item -ItemType Directory -Force (Split-Path $key) | Out-Null
        Invoke-Tool "$jdk\bin\keytool.exe" @('-genkeypair', '-keystore', $key, '-storepass', 'android', '-keypass', 'android', '-alias', 'androiddebugkey', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000', '-dname', 'CN=Android Debug,O=Android,C=US')
    }
    Invoke-Tool "$bt\apksigner.bat" @('sign', '--ks', $key, '--ks-pass', 'pass:android', '--out', "$out\DemTrong.apk", "$out\aligned.apk")
    Write-Host ("OK: $out\DemTrong.apk ({0:N1} MB)" -f ((Get-Item "$out\DemTrong.apk").Length / 1MB))
    if ($Install) { Invoke-Tool $Adb @('install', '-r', "$out\DemTrong.apk") }
} finally { Pop-Location }
