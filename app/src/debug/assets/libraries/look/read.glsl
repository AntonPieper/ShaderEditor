// Reads what a pass of look keeps: for a pass of your own, which has its own
// input line. look.glsl brings the ready one along.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.

#ifndef LIB_LOOK_READ_GLSL
#define LIB_LOOK_READ_GLSL

#if __VERSION__ >= 300
#define LOOK_READ texture
#else
#define LOOK_READ texture2D
#endif

// A number from -128 to 128 in steps of 1/16777216 is kept in the four bytes
// of a pixel, so that any phone can keep it. This is pixel `i` of the 14.
highp vec4 lookBytes(highp sampler2D look, highp float i) {
	return floor(LOOK_READ(look, vec2((i + 0.5) / 14.0, 0.5)) * 255.0 + 0.5);
}
highp float lookNumber(highp sampler2D look, highp float i) {
	highp vec4 c = lookBytes(look, i);
	return c.r - 128.0 + (c.g + (c.b + c.a / 256.0) / 256.0) / 256.0;
}
highp vec2 lookPair(highp sampler2D look, highp float i) {
	return vec2(lookNumber(look, i), lookNumber(look, i + 1.0));
}

/// The place of the picture to draw at the place `p` of the screen, both from
/// the middle; 1 is the shorter side of the screen.
highp vec2 looked(highp sampler2D look, highp vec2 p) {
	return lookPair(look, 0.0) + p * lookNumber(look, 2.0);
}

/// Where on the screen the place `p` of the picture is.
highp vec2 shownAt(highp sampler2D look, highp vec2 p) {
	return (p - lookPair(look, 0.0)) / lookNumber(look, 2.0);
}

/// How much larger the picture is than one that fills the screen.
highp float lookedZoom(highp sampler2D look) {
	return 1.0 / lookNumber(look, 2.0);
}

#endif
