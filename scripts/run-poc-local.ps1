param(
    [ValidateSet("deterministic", "spring-ai")]
    [string]$JudgeMode = "deterministic",
    [string]$LlmBaseUrl = "http://127.0.0.1:8080",
    [string]$LlmModel = "qwen4-heretic-ko",
    [int]$Port = 8090
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent $PSScriptRoot
$gatewayDir = Join-Path $repoRoot "interview-gateway-spring"

$env:JAVA_HOME = "C:\Users\1\.jdks\corretto-21.0.5"
$env:SERVER_PORT = "$Port"
$env:ARCHPROBE_JUDGE_MODE = $JudgeMode
$env:ARCHPROBE_LLM_BASE_URL = $LlmBaseUrl
$env:ARCHPROBE_LLM_MODEL = $LlmModel

Write-Host "Starting ArchProbe AI Interview Workbench on http://localhost:$Port (mode=$JudgeMode)..." -ForegroundColor Cyan
Set-Location $gatewayDir
& .\gradlew.bat bootRun --no-daemon --args="--server.port=$Port"
