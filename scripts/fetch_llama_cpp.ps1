<#
.SYNOPSIS
    Fetches the pinned llama.cpp release (b12870) required to build the Android :app native library.

.DESCRIPTION
    Because app/src/main/cpp/third_party/llama.cpp/ is excluded via .gitignore to keep the Git
    repository lightweight, run this script once after cloning the repository on a new machine
    before building the Android (:app) module with Gradle/CMake.

    Usage:
      powershell -ExecutionPolicy Bypass -File scripts/fetch_llama_cpp.ps1
      powershell -ExecutionPolicy Bypass -File scripts/fetch_llama_cpp.ps1 -Force
#>
param(
    [string]$Tag = "b12870",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$TargetDir = Join-Path $RepoRoot "app\src\main\cpp\third_party\llama.cpp"
$ThirdPartyParent = Split-Path -Parent $TargetDir
$TempCloneDir = Join-Path $ThirdPartyParent ("llama_cpp_tmp_" + [Guid]::NewGuid().ToString("N"))
$RepoUrl = "https://github.com/ggml-org/llama.cpp.git"

if (Test-Path $TargetDir) {
    if (-not $Force) {
        Write-Host "llama.cpp already exists at: $TargetDir"
        Write-Host "Pass -Force to re-download release $Tag."
        exit 0
    }
    Write-Host "Removing existing llama.cpp directory (-Force)..."
    Remove-Item -Path $TargetDir -Recurse -Force
}

if (-not (Test-Path $ThirdPartyParent)) {
    New-Item -ItemType Directory -Path $ThirdPartyParent -Force | Out-Null
}

try {
    Write-Host "Cloning llama.cpp tag '$Tag' (shallow clone)..."
    git clone --depth 1 --branch $Tag $RepoUrl $TempCloneDir
    if ($LASTEXITCODE -ne 0) {
        throw "git clone failed with exit code $LASTEXITCODE"
    }

    $DirsToRemove = @(
        ".git", ".github", ".devops", ".gemini", ".pi",
        "tests", "examples", "media", "docs", "models",
        "pocs", "benches", "ci", "ui", "app"
    )

    foreach ($DirName in $DirsToRemove) {
        $PathToRemove = Join-Path $TempCloneDir $DirName
        if (Test-Path $PathToRemove) {
            Remove-Item -Path $PathToRemove -Recurse -Force
        }
    }

    Move-Item -Path $TempCloneDir -Destination $TargetDir
    Write-Host "Successfully prepared llama.cpp ($Tag) at: $TargetDir"
}
finally {
    if (Test-Path $TempCloneDir) {
        Remove-Item -Path $TempCloneDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
