"""Packt nodejs-project/ (ohne data/ und Ballast) nach android/src/main/assets/nodejs-project.zip.
Aufruf: python -I tools/pack.py   (aus dem Ordner app/)"""
import os, zipfile
root = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
src = os.path.join(root, 'nodejs-project')
dst = os.path.join(root, 'android', 'src', 'main', 'assets', 'nodejs-project.zip')
SKIP_EXT = ('.d.ts', '.map', '.md', '.markdown', '.ts', '.tsbuildinfo')
n = raw = 0
os.makedirs(os.path.dirname(dst), exist_ok=True)
with zipfile.ZipFile(dst, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as z:
    for d, dirs, files in os.walk(src):
        rel = os.path.relpath(d, src)
        parts = rel.split(os.sep)
        if parts[0] == 'data' or any(x in ('@img', 'sharp', '@types') for x in parts):
            dirs[:] = []; continue
        for f in files:
            if f.endswith(SKIP_EXT) and not f.endswith('.d.mts'): continue
            p = os.path.join(d, f)
            z.write(p, os.path.relpath(p, src).replace(os.sep, '/'))
            n += 1; raw += os.path.getsize(p)
print(f'{n} Dateien, {raw/1e6:.1f} MB roh -> {os.path.getsize(dst)/1e6:.1f} MB zip')
