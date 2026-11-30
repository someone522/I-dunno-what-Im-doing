"""Swap the CPU whisper-jni DLL inside the mod jar for your CUDA build.

usage: python patch_mod.py dnstnotb-1_0_0.jar whisper-jni_full.dll dnstnotb-1_0_0-cuda.jar
"""
import io, sys, zipfile

NESTED = "META-INF/jars/whisper-jni-1.6.1.jar"
TARGET = "win-amd64/whisper-jni_full.dll"

def rewrite(src_bytes, replace_name, replace_data):
    out = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(src_bytes)) as zin, \
         zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            data = replace_data if item.filename == replace_name else zin.read(item.filename)
            zout.writestr(item, data)
    return out.getvalue()

def main(mod_jar, dll, out_jar):
    dll_bytes = open(dll, "rb").read()
    with zipfile.ZipFile(mod_jar) as z:
        nested = z.read(NESTED)
    with zipfile.ZipFile(io.BytesIO(nested)) as z:
        assert TARGET in z.namelist(), f"{TARGET} not found in nested jar"
    new_nested = rewrite(nested, TARGET, dll_bytes)
    with open(mod_jar, "rb") as f:
        new_mod = rewrite(f.read(), NESTED, new_nested)
    open(out_jar, "wb").write(new_mod)
    print("wrote", out_jar)

if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
