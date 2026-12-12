# SmartCane - dogrulama ve emulator calistirma betigi (Windows PowerShell)
# Kullanim (proje kok dizininde, gradlew.bat'in oldugu klasorde):
#   powershell -ExecutionPolicy Bypass -File .\run-smartcane.ps1
# Her adim loglanir: .\logs\*.log  | Betik tekrar calistirilabilir (kurulu olanlari atlar).

$ErrorActionPreference = 'Continue'
$proj = (Get-Location).Path
$log  = Join-Path $proj 'logs'
New-Item -ItemType Directory -Force -Path $log | Out-Null
$summary = @()

function Step($name, [scriptblock]$body) {
    Write-Host "`n=== $name ===" -ForegroundColor Cyan
    try { $r = & $body } catch { $r = "HATA: $($_.Exception.Message)" }
    Write-Host $r
    $script:summary += "[$name] $r"
}

# --- 0. Proje yolu ASCII mi? (Masaustu/OneDrive sorunu icin) ---
Step 'Proje yolu' {
    if ($proj -match '[^\x00-\x7F]') {
        "UYARI: Yol ASCII disi karakter iceriyor ($proj). Unit testler bu yuzden ClassNotFoundException verebilir. Projeyi C:\dev\Meridyen gibi bir yola kopyalayip orada calistirin."
    } else { 'OK (ASCII)' }
}

# --- 1. JDK 17 ---
$root = "$env:LOCALAPPDATA\SmartCaneToolchain"
$jdk = $null
foreach ($c in @("$root\jdk", "$env:ProgramFiles\Android\Android Studio\jbr")) {
    if (Test-Path "$c\bin\java.exe") { $jdk = $c; break }
}
Step 'JDK' {
    if (-not $jdk) { return 'JDK BULUNAMADI ($root\jdk veya Android Studio jbr)' }
    $env:JAVA_HOME = $jdk
    $env:Path = "$jdk\bin;$env:Path"
    (& "$jdk\bin\java.exe" -version 2>&1 | Out-String).Trim()
}

# --- 2. SDK yolu (local.properties veya varsayilan) ---
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
$lp = Join-Path $proj 'local.properties'
if (Test-Path $lp) {
    $m = Select-String -Path $lp -Pattern '^sdk\.dir=(.+)$' | Select-Object -First 1
    if ($m) { $sdk = ($m.Matches[0].Groups[1].Value.Trim() -replace '\\\\', '\') }
}
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$sdkm = "$sdk\cmdline-tools\latest\bin\sdkmanager.bat"
$avdm = "$sdk\cmdline-tools\latest\bin\avdmanager.bat"
$adb  = "$sdk\platform-tools\adb.exe"
$emu  = "$sdk\emulator\emulator.exe"

Step 'SDK bilesenleri' {
    $t = [ordered]@{
        'cmdline-tools' = $sdkm
        'platform-tools' = $adb
        'platform android-35' = "$sdk\platforms\android-35"
        'build-tools 35.0.0' = "$sdk\build-tools\35.0.0"
        'emulator' = $emu
        'system-image android-35 x86_64' = "$sdk\system-images\android-35\google_apis\x86_64"
    }
    ($t.GetEnumerator() | ForEach-Object { "{0,-34} {1}" -f $_.Key, $(if (Test-Path $_.Value) {'VAR'} else {'YOK'}) }) -join "`n"
}

# --- 3. Eksik SDK paketlerini kur (yalnizca yoksa) ---
if (Test-Path $sdkm) {
    $pk = @()
    if (-not (Test-Path $adb)) { $pk += 'platform-tools' }
    if (-not (Test-Path "$sdk\platforms\android-35")) { $pk += 'platforms;android-35' }
    if (-not (Test-Path "$sdk\build-tools\35.0.0")) { $pk += 'build-tools;35.0.0' }
    if (-not (Test-Path $emu)) { $pk += 'emulator' }
    if (-not (Test-Path "$sdk\system-images\android-35\google_apis\x86_64")) { $pk += 'system-images;android-35;google_apis;x86_64' }
    Step 'SDK kurulum' {
        if ($pk.Count -eq 0) { return 'Eksik paket yok' }
        1..30 | ForEach-Object { 'y' } | & $sdkm --licenses *> "$log\sdk-licenses.log"
        & $sdkm @pk *> "$log\sdk-install.log"
        "Kurulan/denenen: $($pk -join ', ') (bkz. logs\sdk-install.log) cikis kodu: $LASTEXITCODE"
    }
} else {
    $summary += '[SDK kurulum] ATLANDI: cmdline-tools\latest\bin\sdkmanager.bat yok. Android Studio > SDK Manager > SDK Tools > "Android SDK Command-line Tools (latest)" kurun.'
}

# --- 4. Gradle ---
function Gradle($name, $gargs) {
    Step $name {
        & "$proj\gradlew.bat" @gargs *> "$log\$name.log"
        $code = $LASTEXITCODE
        $first = Select-String -Path "$log\$name.log" -Pattern '^e: |FAILED|What went wrong' | Select-Object -First 5 | ForEach-Object { $_.Line }
        "cikis kodu $code" + $(if ($code -ne 0) { "`nIlk hatalar:`n" + ($first -join "`n") + "`n(tam log: logs\$name.log)" } else { '' })
    }
}
Gradle 'gradle-version'  @('--version')
Gradle 'assembleDebug'   @('assembleDebug')
Gradle 'unit-tests'      @('testDebugUnitTest')
Gradle 'androidTest-compile' @('compileDebugAndroidTestKotlin')

Step 'Unit test sonucu' {
    $x = Get-ChildItem "$proj\app\build\test-results\testDebugUnitTest\*.xml" -ErrorAction SilentlyContinue
    if (-not $x) { return 'Sonuc dosyasi yok' }
    $tests = 0; $fail = 0; $err = 0
    foreach ($f in $x) {
        $n = ([xml](Get-Content $f.FullName -Raw)).testsuite
        $tests += [int]$n.tests; $fail += [int]$n.failures; $err += [int]$n.errors
    }
    "toplam=$tests basarisiz=$fail hata=$err"
}

Step 'APK' {
    $apk = "$proj\app\build\outputs\apk\debug\app-debug.apk"
    if (Test-Path $apk) { "$apk ($([math]::Round((Get-Item $apk).Length/1MB,1)) MB, $((Get-Item $apk).LastWriteTime))" } else { 'APK YOK' }
}

# --- 5. Emulator ---
$avdName = 'SmartCane_Pixel_API35'
Step 'Donanim hizlandirma' {
    if (-not (Test-Path $emu)) { return 'emulator.exe yok' }
    (& $emu -accel-check 2>&1 | Out-String).Trim()
}
if ((Test-Path $avdm) -and (Test-Path "$sdk\system-images\android-35\google_apis\x86_64")) {
    Step 'AVD' {
        $have = & $emu -list-avds 2>$null
        if ($have -contains $avdName) { return "$avdName zaten var" }
        'no' | & $avdm create avd -n $avdName -k 'system-images;android-35;google_apis;x86_64' -d 'pixel_6' *> "$log\avd-create.log"
        "olusturma cikis kodu $LASTEXITCODE (logs\avd-create.log)"
    }
    Step 'Emulator baslat ve APK kur' {
        $running = (& $adb devices 2>$null) -match 'emulator-\d+\s+device'
        if (-not $running) {
            Start-Process -FilePath $emu -ArgumentList @('-avd', $avdName, '-no-snapshot-save', '-memory', '2048') -WindowStyle Minimized
            & $adb wait-for-device
            $t0 = Get-Date
            do { Start-Sleep 5; $b = (& $adb shell getprop sys.boot_completed 2>$null).Trim() } until ($b -eq '1' -or ((Get-Date) - $t0).TotalMinutes -gt 6)
            if ($b -ne '1') { return 'Emulator 6 dakikada acilmadi' }
        }
        & "$proj\gradlew.bat" installDebug *> "$log\installDebug.log"
        if ($LASTEXITCODE -ne 0) { return 'installDebug BASARISIZ (logs\installDebug.log)' }
        & $adb logcat -c
        & $adb shell am start -n com.smartcane.app/.MainActivity 2>&1 | Out-Null
        Start-Sleep 4
        cmd /c "`"$adb`" exec-out screencap -p > `"$log\home-screen.png`""
        & $adb logcat -d -s AndroidRuntime:E *> "$log\logcat-errors.log"
        $crash = (Get-Content "$log\logcat-errors.log" -ErrorAction SilentlyContinue | Measure-Object -Line).Lines
        $pid1 = (& $adb shell pidof com.smartcane.app 2>$null)
        "Uygulama sureci: $(if ($pid1) {'CALISIYOR'} else {'YOK'}); AndroidRuntime hata satiri: $crash; ekran goruntusu: logs\home-screen.png"
    }
}

Write-Host "`n`n########## OZET ##########" -ForegroundColor Green
$summary | ForEach-Object { Write-Host $_; Write-Host '' }
$summary | Out-File "$log\SUMMARY.txt" -Encoding utf8
Write-Host "Ozet: $log\SUMMARY.txt"
