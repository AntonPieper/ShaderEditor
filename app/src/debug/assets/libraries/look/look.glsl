// Look around in a picture: one finger moves it, thrown it glides on, two
// zoom about the place between them.
//
// Include look/look.glsl and draw the place that looked() says:
//   float side = min(resolution.x, resolution.y);
//   vec2 p = looked((gl_FragCoord.xy - 0.5 * resolution) / side);
// Give it places counted from the middle of the screen, 1 being its shorter
// side: then what lies in the middle and how large it is stay when the phone
// is turned. From 0 to 1, as gl_FragCoord.xy / resolution, they would not.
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

/// The place of the picture to draw at the place `p` of the screen, the same
/// until somebody moves it. Both count from the middle, 1 is the shorter side
/// of the screen. Of a finger's place: what lies under it.
highp vec2 looked(highp vec2 p) {
	return looked(lookState, p);
}

/// Where on the screen the place `p` of the picture is, the way back from
/// looked(), counted as there.
highp vec2 shownAt(highp vec2 p) {
	return shownAt(lookState, p);
}

/// How much larger the picture is than at first, as for lines that stay thin.
highp float lookedZoom() {
	return lookedZoom(lookState);
}

#endif
