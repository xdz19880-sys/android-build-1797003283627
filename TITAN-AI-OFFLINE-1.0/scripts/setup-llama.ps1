$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$ThirdParty = Join-Path $Root "third_party"
$Repo = Join-Path $ThirdParty "llama.cpp"
$Commit = "60caf03"
New-Item -ItemType Directory -Force -Path $ThirdParty | Out-Null

if (!(Test-Path (Join-Path $Repo ".git"))) {
  if (Test-Path $Repo) { Remove-Item -Recurse -Force $Repo }
  git clone --filter=blob:none https://github.com/ggml-org/llama.cpp.git $Repo
}
Push-Location $Repo
try {
  git fetch --depth 1 origin $Commit
  git checkout --detach FETCH_HEAD
  git submodule sync --recursive
  git submodule update --init --recursive
  if (!(Test-Path "CMakeLists.txt") -or !(Test-Path "ggml/CMakeLists.txt")) {
    throw "llama.cpp source or ggml submodule is missing"
  }
  Write-Host "llama.cpp pinned source ready: $((git rev-parse HEAD).Trim())"
} finally { Pop-Location }
