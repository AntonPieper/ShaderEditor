
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

uniform vec2 resolution;
uniform float time;
uniform vec3 gravity;
uniform int pointerCount;
uniform vec3 pointers[10];

#pragma se control "%RINGS%" min=1 max=12
const int RINGS = 5;
#pragma se control "%SIZE%" min=0.2 max=0.8
const float SIZE = 0.5;

void main() {
  vec2 p = (2.0 * gl_FragCoord.xy
    - resolution) / resolution.x;
  p.x -= 0.04 * gravity.x;
  if (pointerCount > 0) {
    vec2 f = (2.0 * pointers[0].xy
      - resolution) / resolution.x - p;
    p += 0.7 * f * exp(-3.0 * dot(f, f));
  }
  vec3 c = vec3(0.0);
  for (int i = 0; i < RINGS; ++i) {
    float a = 0.3 * time + 6.283
      * float(i) / float(RINGS);
    vec2 q = p + 0.2 * vec2(cos(a), sin(a));
    float d = abs(length(q) - SIZE);
    c += 0.01 / max(d, 0.002);
  }
  gl_FragColor = vec4(
    c * vec3(1.0, 0.42, 0.22), 1.0);
}
