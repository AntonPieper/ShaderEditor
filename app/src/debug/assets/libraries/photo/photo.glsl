// Fill any screen with a photo, unstretched, whole or in layers that shift
// against each other.
//
//   const vec2 SIZE = vec2(4096.0, 3072.0); // the photo's pixels
//   vec2 at = photoAt(gl_FragCoord.xy, resolution, SIZE, vec2(0.5));
//   gl_FragColor = texture2D(photo, at);
//
// Places in the photo count from 0 to 1, from its lower left corner, as
// texture2D() takes them. In GLSL ES 3.00 the size is
// vec2(textureSize(photo, 0)).
// To draw something into the photo, count its pixels of the screen:
//   float far = length((at - vec2(0.3, 0.6)) * SIZE) * photoScale(resolution, SIZE, 0.0);
//
// Use it with `precision highp float`: in mediump a place is off by up to three
// pixels of a photo of 4096, which shows as steps.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.

#ifndef LIB_PHOTO_GLSL
#define LIB_PHOTO_GLSL

/// The place in a photo to draw at a pixel of the screen. The photo fills the
/// screen and keeps its shape; what is too much is cut off at two sides.
/// On the screen it is always from 0 to 1, beside it beyond. Read the photo with
/// wrap=clamp, the default: wrap=repeat mixes the opposite edge into the last pixels.
/// @param pixel gl_FragCoord.xy
/// @param screen resolution
/// @param size width and height of the photo, in its pixels
/// @param keep the place in the photo that matters, from 0 to 1: it comes as
/// near to the middle of the screen as it can without an edge in sight
vec2 photoAt(vec2 pixel, vec2 screen, vec2 size, vec2 keep) {
	// How much of its width and height is seen: all of one of them.
	vec2 seen = screen / size;
	seen /= max(seen.x, seen.y);
	return clamp(keep - 0.5 * seen, vec2(0.0), 1.0 - seen) + pixel / screen * seen;
}

/// As photoAt(), for a layer of the photo that is moved by `shift`, by tilting,
/// a finger or time: a nearer layer further than one behind it. It is just so
/// much larger that no edge comes into sight.
/// Layers with the same `size`, `keep` and `room` lie in place at shift 0.
/// To follow the pages of the home screen evenly, give
/// shift.x = room * (1.0 - 2.0 * offset.x); `keep` would stand still at both ends.
/// @param shift how far it is moved to the right and up, 1 is the shorter side
/// of the screen; it stops at `room`
/// @param room the furthest that any of the layers is moved, as 0.05
vec2 layerAt(vec2 pixel, vec2 screen, vec2 size, vec2 keep, vec2 shift, float room) {
	// It fills a screen with that much more on each side.
	float side = min(screen.x, screen.y);
	return photoAt(pixel + side * (room - clamp(shift, -room, room)),
			screen + 2.0 * side * room, size, keep);
}

/// How many pixels of the screen one pixel of the photo takes, in width as in
/// height.
/// @param room as given to layerAt(), 0.0 for photoAt()
float photoScale(vec2 screen, vec2 size, float room) {
	vec2 scale = (screen + 2.0 * min(screen.x, screen.y) * room) / size;
	return max(scale.x, scale.y);
}

/// Where a place in the photo lies in a picture cut out of it: xy from 0 to 1,
/// for texture2D(), and z 1 inside of it, 0 outside. Multiply alpha by z.
/// @param at what photoAt() or layerAt() says
/// @param part left, bottom, width and height of what was cut out, from 0 to 1:
/// of its pixels vec4(540.0, 740.0, 320.0, 760.0) / SIZE.xyxy, with the bottom
/// counted from the photo's lower edge
vec3 cutAt(vec2 at, vec4 part) {
	vec2 p = (at - part.xy) / part.zw;
	vec2 inside = step(0.0, p) * step(p, vec2(1.0));
	return vec3(p, inside.x * inside.y);
}

#endif
