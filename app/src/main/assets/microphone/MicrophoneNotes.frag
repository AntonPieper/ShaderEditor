precision highp float;
#pragma se target size=512x1 format=rgba16f
#pragma se input microphone
uniform highp sampler2D samples;
#include "lib/spectrum.glsl"

void main() {
	gl_FragColor = spectrum(samples);
}
