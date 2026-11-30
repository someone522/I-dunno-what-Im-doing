# GPU (CUDA) Whisper for "DO NOT SAY THE NAME OF THIS BLOCK!" 1.0.0

The mod uses whisper-jni 1.6.1 (whisper.cpp) and already asks for the GPU
(`WhisperContextParams.useGPU = true`). The bundled DLL is CPU-only, so the
only thing to change is that DLL. No mod code changes needed.

## 0. Easiest: build on your own PC
Install: Visual Studio 2022 Build Tools ("Desktop development with C++"), CUDA Toolkit 12.4-12.6,
CMake, Git, Python, a JDK 21 (set JAVA_HOME). Put the mod jar next to the script, then:
    .\build_local.ps1 -ModJar .\dnstnotb-1_0_0.jar
You get `dnstnotb-1_0_0-cuda.jar`. Use CUDA 12.x, not 13.x (13 dropped GPUs older than RTX 20).

## 1. Or build in the cloud (GitHub Actions) (free, ~15-25 min, no CUDA install needed on your PC)
1. Create a new GitHub repo, upload `patch_build.py` and `.github/workflows/build-cuda.yml`.
2. Actions tab -> "Build whisper-jni with CUDA" -> Run workflow.
3. Download the artifact `whisper-jni-cuda-win-x64`. It contains:
   `whisper-jni_full.dll`, `cublas64_12.dll`, `cublasLt64_12.dll`

NOTE: this workflow is untested on a real runner. If a step fails, send me the log.

## 2. Patch the mod
    python patch_mod.py dnstnotb-1_0_0.jar whisper-jni_full.dll dnstnotb-1_0_0-cuda.jar
Put `dnstnotb-1_0_0-cuda.jar` in `mods/` instead of the original.

## 3. CUDA runtime on your PC
Needs an NVIDIA driver plus the two cuBLAS DLLs (CUDA 12) on PATH. Easiest: install the
CUDA Toolkit 12.x (sets PATH for you). Or copy the 2 DLLs into the `bin` folder of
the Java runtime your launcher uses.

## 4. Check it works
In `logs/latest.log` look for `ggml_cuda_init: found 1 CUDA devices`.
Then pick `ggml-small.bin` or `ggml-medium.bin` in the mod's model menu.
If the DLL fails to load, a missing CUDA DLL on PATH is the usual cause.

GPU architectures built in: 61 70 75 80 86 89 (GTX 10 through RTX 40).
For RTX 50 cards, ask me and I'll bump the whisper.cpp version.
