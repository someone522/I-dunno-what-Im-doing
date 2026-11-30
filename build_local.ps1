# Local build of whisper-jni 1.6.1 with CUDA, then patch the mod jar.
# Run in PowerShell from this folder:  .\build_local.ps1 -ModJar .\dnstnotb-1_0_0.jar
param([string]$ModJar = "$PSScriptRoot\dnstnotb-1_0_0.jar")
$ErrorActionPreference = "Stop"

function Need($cmd, $hint) {
  if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) { throw "Missing '$cmd'. $hint" }
}
function Check($what) { if ($LASTEXITCODE -ne 0) { throw "$what failed (exit $LASTEXITCODE)" } }

Need git   "Install Git for Windows."
Need cmake "Install CMake (3.20+)."
Need python "Install Python 3."
Need nvcc  "Install the CUDA Toolkit 12.4-12.6 (not 13.x, see README)."
if (-not $env:JAVA_HOME) { throw "Set JAVA_HOME to a JDK 21 folder." }
if (-not $env:CUDA_PATH) { throw "CUDA_PATH not set - reinstall the CUDA Toolkit." }

# Need Visual Studio 2022 with the C++ workload (CMake falls back to NMake without it)
$vswhere = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
$vs = $null
if (Test-Path $vswhere) {
  $vs = & $vswhere -latest -products * -version "[17.0,18.0)" `
        -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
}
if (-not $vs) {
  throw "Visual Studio 2022 C++ tools not found. Install them with:`n  winget install Microsoft.VisualStudio.2022.BuildTools --override `"--passive --wait --add Microsoft.VisualStudio.Workload.VCTools --includeRecommended`"`nThen re-run the CUDA Toolkit installer (Custom > Visual Studio Integration) and open a NEW PowerShell."
}

# nvcc refuses newer Visual Studio versions unless told otherwise
$env:CUDAFLAGS = "-allow-unsupported-compiler"

$work = "$PSScriptRoot\work"
if (-not (Test-Path "$work\wj")) {
  New-Item -ItemType Directory -Force -Path $work | Out-Null
  git clone https://github.com/GiviMAD/whisper-jni.git "$work\wj"; Check "git clone"
  Push-Location "$work\wj"
  git checkout whisper_jni_1.6.1; Check "git checkout"
  git submodule update --init --depth 1; Check "submodule"
  Pop-Location
}
Copy-Item "$PSScriptRoot\patch_build.py" "$work\wj\" -Force
Push-Location "$work\wj"
python patch_build.py; Check "patch_build.py"

if (Test-Path build) { Remove-Item build -Recurse -Force }
cmake -B build -G "Visual Studio 17 2022" -A x64 -DBUILD_SHARED_LIBS=0; Check "cmake configure"
cmake --build build --config Release 2>&1 | Tee-Object -FilePath "$work\build.log"
Check "cmake build (see $work\build.log)"
Pop-Location

$dll = "$work\wj\build\Release\whisper-jni.dll"
if (-not (Test-Path $dll)) { throw "Build finished but $dll was not found." }

$dist = "$PSScriptRoot\dist"
New-Item -ItemType Directory -Force -Path $dist | Out-Null
Copy-Item $dll "$dist\whisper-jni_full.dll" -Force
foreach ($n in "cublas64_12.dll","cublasLt64_12.dll") {
  Copy-Item "$env:CUDA_PATH\bin\$n" $dist -Force
}
Write-Host "Built: $dist\whisper-jni_full.dll"

if (Test-Path $ModJar) {
  $out = [IO.Path]::ChangeExtension($ModJar, $null).TrimEnd('.') + "-cuda.jar"
  python "$PSScriptRoot\patch_mod.py" $ModJar "$dist\whisper-jni_full.dll" $out; Check "patch_mod.py"
  Write-Host "Patched mod: $out  -> put this in your mods folder"
} else {
  Write-Host "Mod jar not found at $ModJar - run patch_mod.py yourself."
}
