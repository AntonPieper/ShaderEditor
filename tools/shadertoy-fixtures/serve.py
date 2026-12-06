#!/usr/bin/env python3
"""Answer as the Shadertoy.com API would, from recorded fixtures, so a
debug build can open shaders by their links without a key or a request
to Shadertoy.

    python3 tools/shadertoy-fixtures/serve.py [port]       # 8765
    adb reverse tcp:8765 tcp:8765
    adb shell am start \\
        -n de.markusfisch.android.shadereditor.debug/de.markusfisch.android.shadereditor.activity.MainActivity \\
        --es shadertoy_api_base http://127.0.0.1:8765

A debug build keeps that address until another is given the same way
(https://www.shadertoy.com to go back); only http(s) addresses are
taken. Enter any API key in Settings: the app sends it to
https://www.shadertoy.com only, and the key "fixture" anywhere else.

    id or key        answer
    txtrd1           two passes; Buffer A reads a preset picture and itself
    rings1, trail2,  the test fixtures rings.json, trail.json, ripples.json
    rippl3
    nosrvd           {"Error": "Shader not found"}, as for a shader that is
                     not "Public + API"
    wrongk           {"Error": "Invalid key"}, as for a wrong key
    holdit           txtrd1 once something asks /release (before or
                     after): for Stop and rotation while it is fetched
    /media/a/*.png   a checkerboard PNG

The API's error words are not documented; these are guesses.
"""
import json
import os
import struct
import sys
import threading
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

FIXTURES = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                        '..', '..', 'app', 'src', 'test', 'resources',
                        'shadertoy')
FILES = {'rings1': 'rings.json', 'trail2': 'trail.json',
         'rippl3': 'ripples.json'}
released = threading.Event()


def sampler(filter_, wrap):
    return {'filter': filter_, 'wrap': wrap, 'vflip': 'true',
            'srgb': 'false', 'internal': 'byte'}


TEXTURED = {'Shader': {
    'ver': '0.1',
    'info': {'id': 'txtrd1', 'name': 'Textured trail',
             'username': 'the fixture server',
             'description': 'Written for the device checks.'},
    'renderpass': [
        {'type': 'image', 'name': 'Image', 'outputs': [{'id': 37}],
         'inputs': [{'id': 257, 'src': '/media/previz/buffer00.png',
                     'ctype': 'buffer', 'channel': 0,
                     'sampler': sampler('linear', 'clamp')}],
         'code': 'void mainImage(out vec4 c, in vec2 f) {\n'
                 '\tc = texture(iChannel0, f / iResolution.xy);\n}\n'},
        {'type': 'buffer', 'name': 'Buffer A', 'outputs': [{'id': 257}],
         'inputs': [{'id': 30, 'src': '/media/a/checker.png',
                     'ctype': 'texture', 'channel': 0,
                     'sampler': sampler('mipmap', 'repeat')},
                    {'id': 257, 'src': '/media/previz/buffer00.png',
                     'ctype': 'buffer', 'channel': 1,
                     'sampler': sampler('linear', 'clamp')}],
         'code': 'void mainImage(out vec4 c, in vec2 f) {\n'
                 '\tvec2 uv = f / iResolution.xy;\n'
                 '\tvec4 picture = texture(iChannel0,\n'
                 '\t\tuv * 4.0 + vec2(iTime * 0.1, 0.0));\n'
                 '\tc = mix(texture(iChannel1, uv), picture, 0.05);\n}\n'},
    ]}}


def checker(size=64, cell=8):
    rows = b''
    for y in range(size):
        rows += b'\0' + b''.join(
            b'\xff\xc0\x40' if (x // cell + y // cell) % 2 else b'\x20\x40\xff'
            for x in range(size))

    def chunk(kind, data):
        return (struct.pack('>I', len(data)) + kind + data +
                struct.pack('>I', zlib.crc32(kind + data)))
    return (b'\x89PNG\r\n\x1a\n' +
            chunk(b'IHDR', struct.pack('>IIBBBBB', size, size, 8, 2, 0, 0, 0)) +
            chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        url = urlparse(self.path)
        if url.path == '/release':
            released.set()
            return self.answer(200, b'released\n', 'text/plain')
        if url.path.startswith('/media/a/') and url.path.endswith('.png'):
            return self.answer(200, checker(), 'image/png')
        prefix = '/api/v1/shaders/'
        if not url.path.startswith(prefix):
            return self.answer(404, b'not here\n', 'text/plain')
        id_ = url.path[len(prefix):]
        if id_ == 'wrongk':
            return self.json({'Error': 'Invalid key'})
        if id_ == 'holdit':
            released.wait()
            released.clear()
            id_ = 'txtrd1'
        if id_ == 'txtrd1':
            return self.json(TEXTURED)
        if id_ in FILES:
            with open(os.path.join(FIXTURES, FILES[id_]), 'rb') as f:
                return self.answer(200, f.read(), 'application/json')
        return self.json({'Error': 'Shader not found'})

    def json(self, value):
        self.answer(200, json.dumps(value).encode(), 'application/json')

    def answer(self, status, body, kind):
        try:
            self.send_response(status)
            self.send_header('Content-Type', kind)
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass  # The app stopped.


if __name__ == '__main__':
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    print('Serving recorded Shadertoy answers on port %d' % port)
    ThreadingHTTPServer(('127.0.0.1', port), Handler).serve_forever()
