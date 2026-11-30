"""Patch whisper-jni 1.6.1 sources so the native build uses CUDA.

Run from the root of a whisper-jni checkout (with submodules initialised).
whisper-jni's CMakeLists hard-codes the cmake args it passes to whisper.cpp,
so WHISPER_CUDA never reaches it unless we add it. whisper.cpp's default CUDA
architectures (52 61 70) also miss RTX 20/30/40 cards, so we replace them.
"""
import pathlib, re, sys

ARCHS = "61 70 75 80 86 89"  # GTX10, V100, RTX20, A100, RTX30, RTX40

# 1) add -DWHISPER_CUDA=ON to the args whisper-jni forwards to whisper.cpp
jni = pathlib.Path("CMakeLists.txt")
t = jni.read_text(encoding="utf-8")
needle = "-DWHISPER_STANDALONE=1"
if needle not in t:
    sys.exit("CMakeLists.txt: could not find " + needle)
if "-DWHISPER_CUDA=ON" not in t:
    t = t.replace(needle, needle + " -DWHISPER_CUDA=ON", 1)

# 1b) link the CUDA libraries into whisper-jni.dll itself. whisper-jni only links
# `whisper`, so with CUDA on you get ~59 "unresolved external symbol cuda*/cublas*".
old = "target_link_libraries(whisper-jni\n  whisper\n)"
new = ("find_package(CUDAToolkit REQUIRED)\n"
       "target_link_libraries(whisper-jni\n  whisper\n"
       "  CUDA::cudart_static CUDA::cublas CUDA::cublasLt CUDA::cuda_driver\n)")
if "CUDA::cudart_static" not in t:
    if old not in t:
        sys.exit("CMakeLists.txt: could not find target_link_libraries block")
    t = t.replace(old, new, 1)
jni.write_text(t, encoding="utf-8")

# 2) set CUDA architectures in the pinned whisper.cpp
w = pathlib.Path("src/main/native/whisper/CMakeLists.txt")
t = w.read_text(encoding="utf-8")
t2, n = re.subn(r"set\(GGML_CUDA_ARCHITECTURES\s+52 61 70\)",
                f"set(GGML_CUDA_ARCHITECTURES {ARCHS})", t)
if n != 1 and f"set(GGML_CUDA_ARCHITECTURES {ARCHS})" not in t:
    sys.exit("whisper.cpp CMakeLists.txt: architecture line not found")
w.write_text(t2, encoding="utf-8")
print("patched OK")
