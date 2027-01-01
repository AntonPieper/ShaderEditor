// Look around in a picture: one finger moves it, thrown it glides on, two
// zoom about the place between them.
//
// Include look/look.glsl and draw the place that looked() says:
//   vec2 p = looked(gl_FragCoord.xy / resolution);
// The include brings the pass that remembers it, look.frag. For a start or
// limits of your own, write a pass of your own: see looking.glsl.
// Near by, keep p in highp: mediump shows it in steps.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.

#ifndef LIB_LOOK_GLSL
#define LIB_LOOK_GLSL

#include "read.glsl"

#pragma se input "look.frag"
uniform highp sampler2D lookState;

/// The place of the picture to draw at `uv` of the screen, both 0 to 1 until
/// somebody moves it. Of a finger's place: what lies under it.
highp vec2 looked(highp vec2 uv) {
	return looked(lookState, uv);
}

/// Where on the screen the place `p` of the picture is, the way back from
/// looked(): 0 to 1, and beyond where it is out of sight.
highp vec2 shownAt(highp vec2 p) {
	return shownAt(lookState, p);
}

/// How much larger the picture is than at first, as for lines that stay thin.
highp float lookedZoom() {
	return lookedZoom(lookState);
}

#endif
