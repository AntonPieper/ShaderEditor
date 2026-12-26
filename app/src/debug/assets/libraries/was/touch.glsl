// `touch`, `touchStart`, `mouse`, `pointers` and `pointerCount`, as the app's
// old names had them, for a shader that still reads them.
//
// Include this file and ask, with the size of the picture:
//   vec2 touch = wasTouch(resolution);
// wasStart, wasMouse, wasPointer(i, resolution) and wasCounted() are the
// others. The pressure, z of a pointer, is always 1 here. A new shader takes
// touch/touch.glsl instead.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.
#ifndef LIB_WAS_TOUCH_GLSL
#define LIB_WAS_TOUCH_GLSL
#pragma se input "touch.frag"
uniform highp sampler2D wasTouches;
#if __VERSION__ >= 300
#define WAS_AT(x, y) texelFetch(wasTouches, ivec2(x, y), 0)
#else
#define WAS_AT(x, y) texture2D(wasTouches, (vec2(x, y) + 0.5) / vec2(20.0, 4.0))
#endif
highp float wasNumber(highp vec3 c) { return dot(floor(c * 255.0 + 0.5), vec3(65536.0, 256.0, 1.0)) / 8388608.0 - 0.5; }
#define wasPlace(i, y) vec2(wasNumber(WAS_AT(2 * (i), y).rgb), wasNumber(WAS_AT(2 * (i) + 1, y).rgb))
highp vec2 wasTouch(highp vec2 size) { return wasPlace(0, 3) * size; }
highp vec2 wasStart(highp vec2 size) { return wasPlace(1, 3) * size; }
int wasCounted() { return int(WAS_AT(4, 3).r * 255.0 + 0.5); }
highp vec3 wasPointer(int i, highp vec2 size) { return vec3(wasPlace(i, 0) * size, 1.0); }
/// As ShaderToy has it: z is negative without a finger, w positive only in the frame it came.
highp vec4 wasMouse(highp vec2 size) { highp vec4 s = WAS_AT(4, 3); return vec4(wasTouch(size), wasStart(size) * vec2(s.g > 0.5 ? 1.0 : -1.0, s.b > 0.5 ? 1.0 : -1.0)); }
#endif
