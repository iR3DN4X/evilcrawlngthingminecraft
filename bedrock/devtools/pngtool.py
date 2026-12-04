"""Tiny PNG reader/writer (1-16 bit grey/RGB/RGBA/palette, plain or Adam7-interlaced) - Python's standard library has none."""
import struct
import zlib

# Adam7: (x0, y0, dx, dy) of each pass
ADAM7 = [(0, 0, 8, 8), (4, 0, 8, 8), (0, 4, 4, 8), (2, 0, 4, 4), (0, 2, 2, 4), (1, 0, 2, 2), (0, 1, 1, 2)]


def _rows(raw, i, w, h, ch, depth):
    """Unfilter h rows of a w-pixel (sub)image starting at raw[i]: (rows of samples 0..255, next i)."""
    stride = (w * ch * depth + 7) // 8
    bpp = max(1, ch * depth // 8)
    rows = []
    prev = bytearray(stride)
    for _ in range(h):
        f = raw[i]
        line = bytearray(raw[i + 1:i + 1 + stride])
        i += 1 + stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b = prev[x]
            c = prev[x - bpp] if x >= bpp else 0
            if f == 1:
                line[x] = (line[x] + a) & 255
            elif f == 2:
                line[x] = (line[x] + b) & 255
            elif f == 3:
                line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                pr = a if pa <= pb and pa <= pc else (b if pb <= pc else c)
                line[x] = (line[x] + pr) & 255
        rows.append(line)
        prev = line
    if depth == 16:
        rows = [line[0::2] for line in rows]          # 16-bit samples keep their high byte
    elif depth < 8:
        per, mask, unpacked = 8 // depth, (1 << depth) - 1, []
        for line in rows:
            vals = bytearray()
            for byte in line:
                for k in range(per):
                    vals.append((byte >> (8 - depth * (k + 1))) & mask)
            unpacked.append(vals[:w * ch])
        rows = unpacked
    return rows, i


def read(path_or_bytes):
    data = path_or_bytes if isinstance(path_or_bytes, (bytes, bytearray)) else open(path_or_bytes, "rb").read()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", "not a PNG"
    pos = 8
    idat = b""
    palette = None
    trns = None
    w = h = depth = ctype = interlace = 0
    while pos < len(data):
        n, kind = struct.unpack(">I4s", data[pos:pos + 8])
        chunk = data[pos + 8:pos + 8 + n]
        pos += 12 + n
        if kind == b"IHDR":
            w, h, depth, ctype, _, _, interlace = struct.unpack(">IIBBBBB", chunk)
            assert depth in (1, 2, 4, 8, 16), "unknown bit depth"
        elif kind == b"PLTE":
            palette = [tuple(chunk[i:i + 3]) for i in range(0, len(chunk), 3)]
        elif kind == b"tRNS":
            trns = chunk
        elif kind == b"IDAT":
            idat += chunk
        elif kind == b"IEND":
            break
    ch = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[ctype]
    raw = zlib.decompress(idat)
    grey_max = (1 << min(depth, 8)) - 1

    def pixel(line, x):
        if ctype == 6:
            return tuple(line[x * 4:x * 4 + 4])
        if ctype == 2:
            return tuple(line[x * 3:x * 3 + 3]) + (255,)
        if ctype == 0:
            g = line[x] * 255 // grey_max
            return (g, g, g, 255)
        if ctype == 4:
            g = line[x * 2]
            return (g, g, g, line[x * 2 + 1])
        idx = line[x]
        r, g, b = palette[idx]
        return (r, g, b, trns[idx] if trns is not None and idx < len(trns) else 255)

    if not interlace:
        rows, _ = _rows(raw, 0, w, h, ch, depth)
        return w, h, [[pixel(line, x) for x in range(w)] for line in rows]
    px = [[(0, 0, 0, 0)] * w for _ in range(h)]
    i = 0
    for x0, y0, dx, dy in ADAM7:
        pw, ph = (w - x0 + dx - 1) // dx, (h - y0 + dy - 1) // dy
        if pw <= 0 or ph <= 0:
            continue
        rows, i = _rows(raw, i, pw, ph, ch, depth)
        for r, line in enumerate(rows):
            for c in range(pw):
                px[y0 + r * dy][x0 + c * dx] = pixel(line, c)
    return w, h, px


def size(data):
    assert data[:8] == b"\x89PNG\r\n\x1a\n"
    return struct.unpack(">II", data[16:24])


def _filtered(line, prev, bpp):
    """The PNG filter (0-4) leaving the smallest sum of absolute values: the usual encoder heuristic."""
    best = None
    for f in range(5):
        out = bytearray([f])
        for x in range(len(line)):
            a = line[x - bpp] if x >= bpp else 0
            b = prev[x]
            c = prev[x - bpp] if x >= bpp else 0
            if f == 0:
                v = line[x]
            elif f == 1:
                v = line[x] - a
            elif f == 2:
                v = line[x] - b
            elif f == 3:
                v = line[x] - (a + b) // 2
            else:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                v = line[x] - (a if pa <= pb and pa <= pc else (b if pb <= pc else c))
            out.append(v & 255)
        score = sum(v if v < 128 else 256 - v for v in out[1:])
        if best is None or score < best[0]:
            best = (score, out)
    return best[1]


def write(path, w, h, px):
    raw = bytearray()
    prev = bytearray(w * 4)
    for row in px:
        line = bytearray()
        for p in row:
            line.extend(bytes(p[:4]) if len(p) >= 4 else bytes(p) + b"\xff")
        raw.extend(_filtered(line, prev, 4))
        prev = line

    def chunk(kind, body):
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body) & 0xFFFFFFFF)

    out = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(out)


def scale(w, h, px, nw, nh):
    """Box-filter resize."""
    out = []
    for y in range(nh):
        y0, y1 = y * h // nh, max(y * h // nh + 1, (y + 1) * h // nh)
        row = []
        for x in range(nw):
            x0, x1 = x * w // nw, max(x * w // nw + 1, (x + 1) * w // nw)
            acc = [0, 0, 0, 0]
            n = 0
            for yy in range(y0, y1):
                for xx in range(x0, x1):
                    p = px[yy][xx]
                    for k in range(4):
                        acc[k] += p[k]
                    n += 1
            row.append(tuple(v // n for v in acc))
        out.append(row)
    return out
