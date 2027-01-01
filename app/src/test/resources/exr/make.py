# Files of OpenEXR's own library (3.5.5) for ExrFileTest.
# python -I make.py <folder>
import sys, os, struct, zipfile, numpy as np, OpenEXR as X
out = sys.argv[1]; os.makedirs(out, exist_ok=True)
W, H = 21, 37
T = {'uint': np.uint32, 'half': np.float16, 'float': np.float32}
C = {'none': X.NO_COMPRESSION, 'rle': X.RLE_COMPRESSION, 'zips': X.ZIPS_COMPRESSION, 'zip': X.ZIP_COMPRESSION}
y, x = np.mgrid[0:H, 0:W]
def value(c, t):  # c: place of the channel in the list of the file's name
    v = x // 4 + y * 3 + c * 100
    return (v if t == 'uint' else v * 0.25).astype(T[t])
def save(name, header, channels, **k):
    X.File(header, channels).write(f'{out}/{name}.exr', **k)
head = lambda c, s=X.scanlineimage, **k: {'compression': c, 'type': s, **k}
for c in C:
    for t in T:
        for n in ('R', 'RG', 'RGB', 'RGBA', 'Z'):
            save(f'{c}-{t}-{n}', head(C[c]), {a: value(i, t) for i, a in enumerate(n)})
save('down-half-RGBA', head(X.ZIP_COMPRESSION, lineOrder=X.DECREASING_Y), {a: value(i, 'half') for i, a in enumerate('RGBA')})
win = (np.array([5, -9], np.int32), np.array([5 + W - 1, -9 + H - 1], np.int32))
save('window-half-RGBA', head(X.ZIP_COMPRESSION, dataWindow=win), {a: value(i, 'half') for i, a in enumerate('RGBA')})
one = {a: value(i, 'half') for i, a in enumerate('RGBA')}
for n in ('PIZ', 'PXR24', 'B44', 'B44A', 'DWAA', 'DWAB', 'HTJ2K256', 'HTJ2K32', 'LJ2K', 'ZSTD'):
    try:
        v = getattr(X, n + '_COMPRESSION'); print(n, int(v))
        save('no-' + n, head(v), one)
    except Exception as e: print(n, e)
td = X.TileDescription(); td.xSize = td.ySize = 16
save('no-tiled', head(X.ZIP_COMPRESSION, X.tiledimage, tiles=td), one)
X.File([X.Part(head(X.ZIP_COMPRESSION), one, 'a'), X.Part(head(X.ZIP_COMPRESSION), one, 'b')]).write(f'{out}/no-multi-part.exr')
save('no-mixed', head(X.ZIP_COMPRESSION), {'R': value(0, 'half'), 'G': value(1, 'float')})
save('no-layer', head(X.ZIP_COMPRESSION), {'sun.R': value(0, 'half'), 'sun.G': value(1, 'half')})
save('no-XY', head(X.ZIP_COMPRESSION), {'X': value(0, 'half'), 'Y': value(1, 'half')})
try:
    d = np.empty((H, W), object)
    for i in range(H):
        for j in range(W): d[i, j] = np.ones(1 + (i + j) % 3, np.float32)
    save('no-deep', head(X.ZIPS_COMPRESSION, X.deepscanline), {'Z': d})
except Exception as e: print('deep', e)
# Subsampled channels by hand: the library's Python reads them and writes none.
W, H = 20, 36
s = lambda t: t.encode() + b'\0'
def attr(name, kind, data): return s(name) + s(kind) + struct.pack('<i', len(data)) + data
ch = b''.join(s(n) + struct.pack('<iB3xii', 1, 0, k, k) for n, k in (('BY', 2), ('RY', 2), ('Y', 1))) + b'\0'
win = struct.pack('<4i', 0, 0, W - 1, H - 1)
head = struct.pack('<Ii', 20000630, 2) + attr('channels', 'chlist', ch) + attr('compression', 'compression', b'\0') + \
    attr('dataWindow', 'box2i', win) + attr('displayWindow', 'box2i', win) + attr('lineOrder', 'lineOrder', b'\0') + \
    attr('pixelAspectRatio', 'float', struct.pack('<f', 1)) + attr('screenWindowCenter', 'v2f', bytes(8)) + \
    attr('screenWindowWidth', 'float', struct.pack('<f', 1)) + b'\0'
rows = []
for y in range(H):
    d = struct.pack('<e', .5) * W
    if y % 2 == 0: d = struct.pack('<e', .25) * (W // 2) * 2 + d
    rows.append(struct.pack('<ii', y, len(d)) + d)
at, table = len(head) + 8 * H, b''
for r in rows: table += struct.pack('<q', at); at += len(r)
open(f'{out}/no-subsampled.exr', 'wb').write(head + table + b''.join(rows))
with zipfile.ZipFile(f'{out}/library.zip', 'w', zipfile.ZIP_DEFLATED) as z:
    for f in sorted(os.listdir(out)):
        if f.endswith('.exr'): z.write(f'{out}/{f}', f, zipfile.ZIP_DEFLATED)
