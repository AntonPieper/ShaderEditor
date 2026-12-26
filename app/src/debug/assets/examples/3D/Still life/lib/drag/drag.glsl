// A value one drags with a finger, and that stays where it was left.
// The pass that remembers it is drag.frag: read that, and ask here.
//   #pragma se input "lib/drag/drag.frag"
//   uniform sampler2D drag;
//   #include <drag/drag.glsl>
//   vec2 moved = dragged(drag);
// For a start, limits or no coasting, write such a pass: see dragging.glsl.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00, also where a fragment shader
// has no highp: there a drag moves in coarser steps.

#ifndef LIB_DRAG_GLSL
#define LIB_DRAG_GLSL

#if __VERSION__ >= 300
#define DRAG_READ texture
#else
#define DRAG_READ texture2D
#endif

#ifdef GL_FRAGMENT_PRECISION_HIGH
#define DRAG_HIGH highp
#else
#define DRAG_HIGH mediump
#endif

// A number from -128 to 128 in steps of 1/65536 is kept in the red, green
// and blue of a pixel, so that any phone can keep it. No sum here goes past
// 256, which is all that mediump holds exactly.
DRAG_HIGH float dragValue(DRAG_HIGH vec3 bytes) {
	return bytes.r - 128.0 + bytes.g / 256.0 + bytes.b / 65536.0;
}

// Pixel `i` of the six.
DRAG_HIGH float dragNumber(sampler2D drag, float i) {
	return dragValue(floor(DRAG_READ(drag, vec2((i + 0.5) / 6.0, 0.5)).rgb * 255.0 + 0.5));
}

/// The value that was dragged, from -128 to 128. Of drag.frag: how far in all,
/// 1 for a whole width or height; to the right and up are positive.
DRAG_HIGH vec2 dragged(sampler2D drag) {
	return vec2(dragNumber(drag, 0.0), dragNumber(drag, 1.0));
}

#endif
