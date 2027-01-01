// Buttons on the picture: whether one is held or was tapped, and whether a
// finger began on one, so that only the others paint or steer.
//
//   Button ok = roundButton(buttonPlace(vec2(1.0, 0.0), vec2(0.15),
//       pictureResolution, coveredEdges / resolution.xyxy), 0.09, pictureResolution);
//   if (buttonTapped(ok)) { ... }
//   if (finger(0).down && !buttonBegan(ok, finger(0))) { ... } // paints
//
// Places count from the lower left, 1 is the picture's shorter side: a pixel
// is at gl_FragCoord.xy / min(resolution.x, resolution.y). The lines
// above say the same in a pass of any size.
//
// A tap came down on the button and was lifted on it, however long it took;
// it is told in one frame. So ask in a small pass that remembers what was
// tapped, which also costs less than to ask in each pixel. With fps= or steps=
// that pass is drawn less or more often than once a frame: let it remember
// lifts() too, one byte is enough, and ask with the one of its last draw:
//   buttonTapped(ok, before)
// Of several fingers with one number that lift between two draws the last counts.
// Nothing is drawn here: draw with buttonAway(), or with sdf and text.
// TalkBack cannot press what a shader paints. What everybody must reach is
// better a control, a uniform with a slider or a switch in the app.
//
// It includes the library touch, whose pass remembers the fingers.
// MIT licence. Runs in GLSL ES 1.00 and 3.00.
#ifndef LIB_BUTTONS_GLSL
#define LIB_BUTTONS_GLSL
#include <touch/touch.glsl>
#ifndef TOUCH_LIFTS
#error The library buttons needs version 4 of the library touch. Open the folder lib/touch and choose Look for an update.
#endif

struct Button {
	highp vec2 at, reach; // its middle, and how far it goes from there
	highp float corner; // the radius of its corners
	highp vec2 screen; // the picture's size, its shorter side is 1
};

/// A place counted from a corner or an edge of what nothing covers.
/// @param corner 0,0 is the lower left, 1,1 the upper right, 0.5 the middle
/// @param inwards how far from there into the picture, from the middle to
///   the right and up
/// @param pixels pictureResolution
/// @param covered coveredEdges / resolution.xyxy, in shares of the picture
highp vec2 buttonPlace(vec2 corner, vec2 inwards, highp vec2 pixels, highp vec4 covered) {
	highp float side = min(pixels.x, pixels.y);
	highp vec2 low = min(covered.xy, 1.0) * pixels / side;
	highp vec2 high = max((1.0 - covered.zw) * pixels / side, low);
	return clamp(mix(low, high, corner) + inwards * (1.0 - 2.0 * step(0.51, corner)), low, high);
}

/// A button with its middle `at` that goes `reach` to each side and up and
/// down, its corners rounded by `corner`.
Button boxButton(highp vec2 at, highp vec2 reach, highp float corner, highp vec2 pixels) {
	return Button(at, reach, corner, pixels / min(pixels.x, pixels.y));
}

/// A round button.
Button roundButton(highp vec2 at, highp float radius, highp vec2 pixels) {
	return boxButton(at, vec2(radius), radius, pixels);
}

/// How far `p` is from the button's edge, negative inside.
highp float buttonAway(Button b, highp vec2 p) {
	highp vec2 d = abs(p - b.at) - b.reach + b.corner;
	return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - b.corner;
}

/// Whether finger `f` came down on the button, wherever it is now: then it
/// is not for the picture. Ask for a finger that is down or goes.
bool buttonBegan(Button b, Finger f) {
	return buttonAway(b, f.from * b.screen) < 0.0;
}

// Whether it began there and is there now.
bool buttonUnder(Button b, Finger f) {
	return buttonBegan(b, f) && buttonAway(b, f.at * b.screen) < 0.0;
}

/// Whether a finger that came down on the button is on it now.
bool buttonHeld(Button b) {
	for (int i = 0; i < 10; ++i) {
		Finger f = finger(i);
		if (f.down && buttonUnder(b, f)) { return true; }
	}
	return false;
}

// Whether it began there and was lifted there.
bool buttonLifted(Button b, Lift l) {
	return buttonAway(b, l.from * b.screen) < 0.0 && buttonAway(b, l.at * b.screen) < 0.0;
}

/// Whether a finger that came down on the button was lifted on it just now.
bool buttonTapped(Button b) {
	for (int i = 0; i < 10; ++i) {
		Lift l = lastLift(i);
		if (l.now && buttonLifted(b, l)) { return true; }
	}
	return false;
}

/// Whether that happened since `lifts()` was `before`, of which the remainder
/// by 256 will do: for a pass that is not drawn once a frame.
bool buttonTapped(Button b, highp int before) {
	// Not with fresh / 256 * 256: a Mac's compiler makes that fresh.
	highp int all = lifts(), fresh = int(mod(float(all - before), 256.0) + 0.5);
	for (int i = 0; i < 10; ++i) {
		Lift l = lastLift(i);
		if (l.order > 0 && l.order > all - fresh && buttonLifted(b, l)) { return true; }
	}
	return false;
}

/// The button as a slider along its longer side: where a finger that began on
/// it is, or `was` without one. 0 and 1 are where its rounded ends begin, so
/// that a knob there is under the finger. Ask in a pass drawn in each frame: one
/// with fps= misses a finger that came and went between two of its draws.
highp float buttonSlid(Button b, highp float was) {
	bool lies = b.reach.x > b.reach.y;
	highp float way = max((lies ? b.reach.x : b.reach.y) - b.corner, 1.0e-3);
	for (int i = 0; i < 10; ++i) {
		Finger f = finger(i);
		if ((f.down || f.goes) && buttonBegan(b, f)) {
			highp vec2 d = f.at * b.screen - b.at;
			was = clamp(0.5 + 0.5 * (lies ? d.x : d.y) / way, 0.0, 1.0);
		}
	}
	return was;
}
#endif
