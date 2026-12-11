# 构建锁：多个 agent 共用同一个 Gradle 工程时，串行化所有 gradle 调用
# 用法：
#   powershell -NoProfile -File scripts\with-build-lock.ps1 -Command ".\gradlew.bat :app:compileDebugKotlin --console=plain"
#
# 机制：独占创建 .build-lock 文件；拿不到就等，最多等 15 分钟；拿到后执行命令，结束即释放。
param(
  [Parameter(Mandatory = $true)][string]$Command,
  [int]$TimeoutSeconds = 900
)

$ErrorActionPreference = 'Stop'
$Root = Split-Path -Parent $PSScriptRoot
$Lock = Join-Path $Root '.build-lock'
$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
$acquired = $false
$me = "$PID@$env:COMPUTERNAME"

while (-not $acquired) {
  try {
    # 独占创建：已存在会抛异常，用作互斥
    $fs = [IO.File]::Open($Lock, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    $bytes = [Text.Encoding]::UTF8.GetBytes("$me @ $(Get-Date -Format 'HH:mm:ss')")
    $fs.Write($bytes, 0, $bytes.Length)
    $fs.Close()
    $acquired = $true
    Write-Host "[lock] acquired by $me" -ForegroundColor DarkGray
  } catch {
    if ((Get-Date) -gt $deadline) {
      Write-Host "[lock] 等待超时（${TimeoutSeconds}s）：$Lock" -ForegroundColor Red
      Write-Host "[lock] 可能是上一个构建崩了没释放，确认没有 gradle 在跑后可手动删除该文件" -ForegroundColor Yellow
      exit 2
    }
    # 陈旧锁保护：超过 20 分钟视为残留
    if (Test-Path $Lock) {
      $age = (Get-Date) - (Get-Item $Lock).LastWriteTime
      if ($age.TotalMinutes -gt 20) {
        Write-Host "[lock] 清理陈旧锁（${age.TotalMinutes:N0} 分钟前）" -ForegroundColor Yellow
        Remove-Item $Lock -Force -ErrorAction SilentlyContinue
        continue
      }
    }
    Start-Sleep -Milliseconds 1500
  }
}

try {
  Push-Location $Root
  & cmd /c $Command
  $code = $LASTEXITCODE
} finally {
  Pop-Location
  Remove-Item $Lock -Force -ErrorAction SilentlyContinue
  Write-Host "[lock] released" -ForegroundColor DarkGray
}

exit $code
