# 一键在 MuMu 模拟器上构建 + 安装 + 启动 + 崩溃检查
# 用法：
#   .\scripts\run-mumu.ps1              # debug 包
#   .\scripts\run-mumu.ps1 -Release     # release 包（R8）
#   .\scripts\run-mumu.ps1 -NoBuild     # 只装不构建
param(
  [switch]$Release,
  [switch]$NoBuild
)

$ErrorActionPreference = 'Stop'
$Serial  = '127.0.0.1:16384'
$Pkg     = 'com.doubao.imageapp'
$Act     = 'com.doubao.imageapp/.MainActivity'
$Root    = Split-Path -Parent $PSScriptRoot

# 统一的构建环境（全部落在 D 盘，不占用 C 盘）
$env:JAVA_HOME         = 'D:\Android\jdk-21'
$env:ANDROID_HOME      = 'D:\Android\Sdk'
$env:ANDROID_SDK_ROOT  = 'D:\Android\Sdk'
$env:ANDROID_USER_HOME = 'D:\Android\user-home'
$env:GRADLE_USER_HOME  = 'D:\gradle-home'

$Adb     = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
if (-not (Test-Path $Adb)) { $Adb = 'F:\Program Files (x86)\platform-tools\adb.exe' }

function Info($m) { Write-Host "[mumu] $m" -ForegroundColor Cyan }
function Ok($m)   { Write-Host "[ ok ] $m" -ForegroundColor Green }
function Warn($m) { Write-Host "[warn] $m" -ForegroundColor Yellow }

# 1) 连接设备
& $Adb connect $Serial | Out-Null
$devs = & $Adb devices
if (-not ($devs -match [regex]::Escape("$Serial`tdevice"))) {
  throw "未检测到 MuMu 设备 $Serial —— 请先启动 MuMu 模拟器，并在其设置里打开 ADB 调试（端口 16384）。"
}
Ok "已连接 $Serial"

# 2) 固定竖屏（MuMu 有时会自己转横屏）
& $Adb -s $Serial shell settings put system accelerometer_rotation 0 | Out-Null
& $Adb -s $Serial shell settings put system user_rotation 0 | Out-Null

# 3) 构建
$variant = if ($Release) { 'Release' } else { 'Debug' }
$apk = if ($Release) {
  Join-Path $Root 'app\build\outputs\apk\release\app-release.apk'
} else {
  Join-Path $Root 'app\build\outputs\apk\debug\app-debug.apk'
}

if (-not $NoBuild) {
  Info "构建 $variant ..."
  $task = if ($Release) { ':app:assembleRelease' } else { ':app:assembleDebug' }
  Push-Location $Root
  try {
    & cmd /c "gradlew.bat $task --console=plain --no-configuration-cache 2>&1" | Tee-Object -Variable buildOut | Out-Null
    if ($LASTEXITCODE -ne 0) {
      $buildOut | Select-Object -Last 25 | ForEach-Object { Write-Host $_ }
      throw "构建失败（exit=$LASTEXITCODE）"
    }
  } finally { Pop-Location }
  Ok "构建完成"
}

if (-not (Test-Path $apk)) { throw "找不到产物：$apk" }
$sizeMB = [math]::Round((Get-Item $apk).Length / 1MB, 2)

# 4) 安装
Info "安装 $variant ($sizeMB MB) ..."
$install = (& $Adb -s $Serial install -r $apk 2>&1) -join "`n"
if (-not ($install -match 'Success')) { Write-Host $install; throw '安装失败' }
Ok '安装成功'

# 5) 启动并检查崩溃
& $Adb -s $Serial logcat -c | Out-Null
$out = (& $Adb -s $Serial shell am start -W -n $Act 2>&1) -join "`n"
$launch = ((($out -split "`n") | Select-String 'TotalTime' | Select-Object -First 1).Line).Trim()
if (-not ($out -match 'Status: ok')) { Write-Host $out; throw '启动失败' }
Ok "启动成功  $launch"

Start-Sleep -Seconds 3

$fatal = & $Adb -s $Serial logcat -d -t 200 2>&1 | Select-String 'FATAL EXCEPTION|ANR in com.doubao'
if ($fatal) {
  Warn '检测到崩溃/ANR：'
  $fatal | Select-Object -First 20 | ForEach-Object { Write-Host ('  ' + $_.Line) -ForegroundColor Red }
  exit 1
}

$top = (& $Adb -s $Serial shell dumpsys activity activities 2>&1 | Select-String 'topResumedActivity' | Select-Object -First 1).Line
Ok "运行正常，无崩溃"
Write-Host "  前台：$($top.Trim())"
Write-Host "  截图：使用侧栏「实时ADB」或 adb exec-out screencap 查看"
