// A value one drags with a finger, and that stays where it was left.
//
// Include drag/drag.glsl and ask:
//   vec2 moved = dragged();
// The include brings the pass that remembers it, drag.frag. For a start,
// limits or no coasting, write a pass of your own: see dragging.glsl.
// In a file with `precision mediump float;` it moves in coarser steps.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00, also where a fragment shader
// has no highp.

#ifndef LIB_DRAG_GLSL
#define LIB_DRAG_GLSL

#include "read.glsl"

#pragma se input "drag.frag"
uniform sampler2D dragState;

/// How far fingers have dragged in all, 1 for a whole width or height; to
/// the right and up are positive.
vec2 dragged() {
	return dragged(dragState);
}

#endif
