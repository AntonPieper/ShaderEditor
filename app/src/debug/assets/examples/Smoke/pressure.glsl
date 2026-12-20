// One round of solving for the pressure. Where more air flows in than
// out, pressure rises until as much leaves. Each round brings a pixel
// closer to what its four neighbours and the air piling up at it ask for;
// four a frame are enough, as the next frame goes on from this one.
// Red and green hold the pressure, blue and alpha the air piling up.

#include "fluid.glsl"

vec4 round4(sampler2D last, float piling) {
	vec2 px = 1.0 / resolution;
	vec2 at = gl_FragCoord.xy * px;
	float sum = unpackSigned(texture2D(last, at + vec2(px.x, 0.0))).x +
		unpackSigned(texture2D(last, at - vec2(px.x, 0.0))).x +
		unpackSigned(texture2D(last, at + vec2(0.0, px.y))).x +
		unpackSigned(texture2D(last, at - vec2(0.0, px.y))).x;
	// The room is open at the top: no pressure holds the smoke there.
	float closed = step(gl_FragCoord.y, resolution.y - 1.0);
	return packSigned(vec2(0.25 * closed * (sum - piling * FASTEST / PRESSURE), piling));
}
