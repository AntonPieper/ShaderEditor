// What the passes of the fluid agree on.
//
// Speeds are in pixels of the flow a step, at most FASTEST either way.
// A step is a sixtieth of a second, as fps=60 says in every pass.

#include "../lib/pack.glsl"

const float FASTEST = 8.0; // a share of it is what the pictures hold
const float PRESSURE = 16.0; // the highest pressure they can hold

uniform vec2 resolution; // size of this pass's picture in pixels
