"""Add the debug HUD / fixes to a dnstnotb jar (your CUDA jar is fine - the GPU DLL is left untouched).

usage: python apply_debug_patch.py dnstnotb-1_0_0-cuda.jar dnstnotb-1_0_0-cuda-debug.jar
"""
import pathlib, sys, zipfile

HERE = pathlib.Path(__file__).parent / "classes"

def main(src, dst):
    patch = {p.relative_to(HERE).as_posix(): p.read_bytes() for p in HERE.rglob("*.class")}
    if not patch:
        sys.exit("no classes found next to this script")
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as zout:
        names = set()
        for item in zin.infolist():
            if item.filename in patch:
                zout.writestr(item.filename, patch[item.filename])   # replaced
                print("replaced", item.filename)
            else:
                zout.writestr(item, zin.read(item.filename))
            names.add(item.filename)
        for name, data in patch.items():
            if name not in names:
                zout.writestr(name, data)                              # new class
                print("added   ", name)
    print("wrote", dst)

if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
