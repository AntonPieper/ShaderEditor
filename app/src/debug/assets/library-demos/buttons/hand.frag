#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// What the buttons did, in two pixels. 0: the ink, how wide the brush is, and
// whether to wipe. 1: which are held.
#pragma se pass size=2x1
#pragma se input self frame=previous
uniform sampler2D before;
#include "layout.glsl"
uniform highp int frame;

void main(void) {
	if (gl_FragCoord.x > 1.0) {
		gl_FragColor = vec4(buttonHeld(inkButton()), buttonHeld(widthSlider()), buttonHeld(wipeButton()), 1.0);
		return;
	}
	vec4 hand = frame == 0 ? vec4(0.0, 0.5, 0.0, 1.0) : texture2D(before, vec2(0.25, 0.5));
	float ink = floor(hand.r * 255.0 + 0.5);
	if (buttonTapped(inkButton())) { ink = mod(ink + 1.0, 4.0); }
	gl_FragColor = vec4(ink / 255.0, buttonSlid(widthSlider(), hand.g), buttonTapped(wipeButton()), 1.0);
}
