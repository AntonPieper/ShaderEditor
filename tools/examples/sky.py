#!/usr/bin/env python3
"""Draw the sky of the Skybox example as a cubemap strip.

Writes app/src/debug/assets/examples/3D/Skybox/textures/sky.png: six square faces
in one row, +X, -X, +Y, -Y, +Z, -Z, as ShaderEditor reads a samplerCube
(SPEC 4). The directions are the world's of rotationMatrix: x east,
y north, z up, so +Z is the zenith and -Z the ground.

Early morning on a lake among mountains: the sun low in the east, the
moon going down in the west, and in the north one high peak with snow on
it, which tells where north is. Every colour depends on the direction
alone, so the faces meet without a seam. Only the Python standard library
is used. Run it from the repository root: python3 tools/examples/sky.py
"""
import math
import multiprocessing
import struct
import zlib

SIZE = 256
OUT = "app/src/debug/assets/examples/3D/Skybox/textures/sky.png"


def direction(face, s, t):
    """The direction of texel (s, t) of face, as GL defines cube faces;
    s and t run from -1 to 1, left to right and top to bottom."""
    return [
        (1.0, -t, -s),
        (-1.0, -t, s),
        (s, 1.0, t),
        (s, -1.0, -t),
        (s, -t, 1.0),
        (-s, -t, -1.0),
    ][face]


def mix(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def scale(a, t):
    return tuple(x * t for x in a)


def smoothstep(e0, e1, x):
    t = min(max((x - e0) / (e1 - e0), 0.0), 1.0)
    return t * t * (3.0 - 2.0 * t)


def normalize(v):
    n = math.sqrt(sum(c * c for c in v))
    return tuple(c / n for c in v)


def hash2(x, y):
    """0..1 that looks random for each pair of whole numbers."""
    n = (x * 374761393 + y * 668265263) & 0xffffffff
    n = ((n ^ (n >> 13)) * 1274126177) & 0xffffffff
    return ((n ^ (n >> 16)) & 0xffff) / 65535.0


def noise(x, y, period=0):
    """Smooth value noise, 0..1; with a period it repeats along x."""
    i, j = math.floor(x), math.floor(y)
    u, v = x - i, y - j
    u, v = u * u * (3.0 - 2.0 * u), v * v * (3.0 - 2.0 * v)
    k = i + 1
    if period:
        i, k = i % period, k % period
    low = hash2(i, j) + (hash2(k, j) - hash2(i, j)) * u
    high = hash2(i, j + 1) + (hash2(k, j + 1) - hash2(i, j + 1)) * u
    return low + (high - low) * v


def fbm(x, y, octaves):
    total, amplitude, weight = 0.0, 1.0, 0.0
    for i in range(octaves):
        total += amplitude * noise(x, y + 17.0 * i)
        weight += amplitude
        x, y, amplitude = 2.0 * x, 2.0 * y, 0.5 * amplitude
    return total / weight


def ridge(bearing, seed, peaks):
    """The height of a range all around, 0..1, with sharp tops. The noise
    repeats after one turn, so the range closes in the south."""
    turn = bearing / (2.0 * math.pi) + 0.5
    total, amplitude = 0.0, 0.55
    for _ in range(4):
        n = noise(turn * peaks, seed, peaks)
        total += amplitude * (1.0 - abs(2.0 * n - 1.0))
        peaks, seed, amplitude = 2 * peaks, seed + 5, 0.45 * amplitude
    return total


SUN = normalize((1.0, 0.08, 0.13))
MOON = normalize((-1.0, 0.25, 0.30))
EDGE = 0.008  # how soft an edge is: over two texels, or it shows as stairs


def angle(a, b):
    return math.acos(min(max(sum(x * y for x, y in zip(a, b)), -1.0), 1.0))


def air(d):
    """The sky without clouds: warm towards the sun, violet away from it."""
    z = max(d[2], 0.0)
    flat = math.hypot(d[0], d[1]) or 1.0
    east = 0.5 + 0.5 * (d[0] * SUN[0] + d[1] * SUN[1]) / flat
    # Straight up there is no east; the sides blend there.
    east += (0.5 - east) * smoothstep(0.75, 1.0, z)
    low = mix((0.50, 0.46, 0.60), (1.00, 0.70, 0.43), east ** 1.6)
    middle = mix((0.47, 0.47, 0.66), (0.62, 0.66, 0.72), east)
    color = mix(low, middle, smoothstep(0.0, 0.30, z))
    color = mix(color, (0.11, 0.19, 0.39), smoothstep(0.08, 0.95, z) ** 0.8)
    sun = angle(d, SUN)
    return mix(color, (1.0, 0.82, 0.55), 0.75 * math.exp(-5.0 * sun))


def clouds(d, color):
    """Long bands on a flat ceiling, so they gather at the horizon."""
    if d[2] <= 0.0:
        return color
    x, y = d[0] / (d[2] + 0.10), d[1] / (d[2] + 0.10)
    bend = fbm(0.5 * x + 9.0, 0.5 * y, 2)
    x, y = 0.9 * x + 1.5 * bend + 40.0, 0.35 * y + 1.2 * bend + 40.0
    cover = fbm(x, y, 4)
    much = smoothstep(0.46, 0.76, cover) * smoothstep(0.03, 0.16, d[2])
    if much <= 0.0:
        return color
    # Lit from below and from the east: the side towards the sun shines.
    thin = smoothstep(-0.02, 0.10, cover - fbm(x + 0.22, y, 4) + 0.05)
    sun = math.exp(-0.9 * angle(d, SUN))
    lit = mix((0.86, 0.60, 0.62), (1.0, 0.80, 0.56), sun)
    dark = mix((0.36, 0.36, 0.52), (0.66, 0.50, 0.54), sun)
    return mix(color, mix(dark, lit, thin), (0.85 - 0.35 * smoothstep(0.4, 0.95, d[2])) * much)


def peak(bearing, height):
    """The peak in the north: (how far below its edge, its colour)."""
    top = 0.36 - 0.62 * abs(bearing + 0.02) ** 0.85
    top += 0.035 * (ridge(bearing, 60, 24) - 0.5)
    crest = 0.03 * (noise(22.0 * height, 3.0) - 0.5) - 0.12 * (0.36 - height) - 0.02
    # The sun stands at the right, in the east: that flank is lit.
    rough = noise(60.0 * bearing + 30.0 * height + 50.0, 30.0 * height, 0)
    light = smoothstep(-0.018, 0.018, bearing - crest + 0.03 * (rough - 0.5))
    snow = smoothstep(0.13, 0.20, height + 0.12 * (rough - 0.5))
    rock = mix((0.27, 0.29, 0.43), (0.62, 0.46, 0.45), light)
    white = mix((0.50, 0.54, 0.74), (1.0, 0.83, 0.70), light)
    return top - height, mix(rock, white, snow)


def above(d):
    """All that stands over the lake, for a direction with z >= 0."""
    color = clouds(d, air(d))
    sun, moon = angle(d, SUN), angle(d, MOON)
    color = mix(color, (1.0, 0.96, 0.84), 1.0 - smoothstep(0.038, 0.054, sun))
    color = mix(color, (0.97, 0.94, 0.90), 0.9 * (1.0 - smoothstep(0.028, 0.043, moon)))
    if d[2] > 0.45:
        return color
    bearing, height = math.atan2(d[0], d[1]), math.asin(d[2])
    haze = air(normalize((d[0], d[1], 0.03)))

    if abs(bearing) < 0.7:
        inside, tint = peak(bearing, height)
        tint = mix(tint, haze, 0.25 + 0.6 * math.exp(-height / 0.06))
        color = mix(color, tint, smoothstep(-EDGE, EDGE, inside))
    # Three ranges, far to near: each lower, darker and less in the haze.
    for seed, peaks, base, rise, deep in (
            (1, 9, 0.00, 0.22, 0.30), (2, 11, 0.00, 0.14, 0.55), (3, 13, 0.004, 0.055, 0.85)):
        # Some of the way around it is high, some of it low.
        swell = 0.25 + 1.1 * noise(bearing / (2.0 * math.pi) * 5.0 + 2.5, 7.0 * seed, 5)
        top = base + rise * swell * ridge(bearing, 10 * seed, peaks)
        if seed == 3:  # the nearest wears trees
            top += 0.010 * noise(bearing / (2.0 * math.pi) * 420.0 + 210.0, 1.0, 420)
        tint = mix(haze, (0.10, 0.15, 0.25), deep)
        tint = mix(tint, haze, 0.55 * math.exp(-height / (0.35 * top + 0.004)))
        color = mix(color, tint, smoothstep(-EDGE, EDGE, top - height))
    return color


def world(x, y, z):
    d = normalize((x, y, z))
    if d[2] >= 0.0:
        color = above(d)
    else:
        # The lake mirrors what is above it. Ripples lie flat on it, so
        # they are fine far off, and there only blur the picture upwards.
        down = -d[2]
        x, y = d[0] / (down + 0.05), d[1] / (down + 0.05)
        wave = (fbm(3.0 * x + 70.0, 3.0 * y + 70.0, 2) - 0.5) * smoothstep(0.02, 0.30, down)
        mirror = normalize((d[0] + 0.05 * wave, d[1] + 0.05 * wave, down + 0.09 * wave + 0.004))
        color = above((mirror[0], mirror[1], max(mirror[2], 0.0)))
        # Looking across it mirrors most; looking down, one sees into it.
        clear = 0.22 + 0.72 * (1.0 - down) ** 2.2
        color = mix((0.03, 0.09, 0.14), color, clear)
    # Mist where the lake meets its shore.
    mist = air(normalize((d[0], d[1], 0.02)))
    return mix(color, mist, 0.55 * math.exp(-abs(d[2]) / 0.012))


def line(row):
    t = (row + 0.5) / SIZE * 2.0 - 1.0
    out = bytearray()
    for face in range(6):
        for col in range(SIZE):
            s = (col + 0.5) / SIZE * 2.0 - 1.0
            out += bytes(round(min(max(c, 0.0), 1.0) * 255) for c in world(*direction(face, s, t)))
    return bytes(out)


def smallest(row, above_it):
    """The row under the PNG filter that leaves the smallest numbers."""
    def paeth(a, b, c):
        p = a + b - c
        da, db, dc = abs(p - a), abs(p - b), abs(p - c)
        return a if da <= db and da <= dc else b if db <= dc else c

    left = bytes(3) + row[:-3]
    corner = bytes(3) + above_it[:-3]
    tries = [
        bytes((v - a) & 0xff for v, a in zip(row, left)),
        bytes((v - b) & 0xff for v, b in zip(row, above_it)),
        bytes((v - (a + b) // 2) & 0xff for v, a, b in zip(row, left, above_it)),
        bytes((v - paeth(a, b, c)) & 0xff for v, a, b, c in zip(row, left, above_it, corner)),
    ]
    costs = [sum(min(v, 256 - v) for v in one) for one in tries]
    best = costs.index(min(costs))
    return bytes([best + 1]) + tries[best]


def main():
    with multiprocessing.Pool() as pool:
        lines = pool.map(line, range(SIZE))
    raw = b"".join(smallest(row, over) for row, over in
                   zip(lines, [bytes(6 * SIZE * 3)] + lines))

    def chunk(kind, data):
        return (struct.pack(">I", len(data)) + kind + data +
                struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff))

    png = (b"\x89PNG\r\n\x1a\n" +
           chunk(b"IHDR", struct.pack(">IIBBBBB", 6 * SIZE, SIZE, 8, 2, 0, 0, 0)) +
           chunk(b"IDAT", zlib.compress(raw, 9)) +
           chunk(b"IEND", b""))
    with open(OUT, "wb") as f:
        f.write(png)


if __name__ == "__main__":
    main()
