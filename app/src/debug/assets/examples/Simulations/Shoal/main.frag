#version 300 es
precision highp float;

/// A shoal of fish in shallow water.
///
/// Put a finger in: the fish part around it and close behind it again.
/// swim.frag moves them, crowd.vert lets them feel each other, fish.vert
/// draws them; here is the water.
///
/// #particles #fish #water

#pragma se input "fish.frag" filter=linear
uniform sampler2D fish; // the fish alone; alpha is 0 between them

#include <noise/noise.glsl>

const vec3 DEEP = vec3(0.02, 0.25, 0.33);
#pragma se control "Water colour"
const vec3 SHALLOW = vec3(0.24, 0.62, 0.60);
const float DEPTH = 0.035; // from the fish to their shadows

uniform vec2 resolution; // size of the picture in pixels
uniform float time; // seconds since load
out vec4 color;

// The net of light on the ground. Two noises drift through each other;
// along the lines where they are equal the waves gather the light.
float net(vec2 p) {
	p += 0.35 * sin(1.7 * p.yx + 0.6 * time);
	float apart = valueNoise(p + vec2(9.0 + 0.4 * time, 9.0)) - valueNoise(1.1 * p.yx + vec2(30.0 + 0.4 * time, 5.0));
	return exp(-9.0 * abs(apart));
}

void main() {
	float unit = min(resolution.x, resolution.y);
	vec2 uv = gl_FragCoord.xy / resolution;
	vec2 p = gl_FragCoord.xy / unit;

	float ground = fbm(3.0 * p);
	color = vec4(mix(DEEP, SHALLOW, 0.75 * ground + 0.35 * (1.0 - uv.y)), 1.0);
	color.rgb *= 0.95 + 0.1 * hash21(floor(0.5 * gl_FragCoord.xy));

	// The shadows lie apart from the fish: that is how deep it is.
	vec2 sun = DEPTH * vec2(-0.6, 0.8) * unit / resolution;
	vec2 soft = 0.0025 * unit / resolution;
	float shadow = texture(fish, uv + sun + soft).a + texture(fish, uv + sun - soft).a
		+ texture(fish, uv + sun + vec2(soft.x, -soft.y)).a
		+ texture(fish, uv + sun + vec2(-soft.x, soft.y)).a;
	color.rgb += vec3(0.42, 0.50, 0.38) * (0.7 * net(7.0 * p) + 0.4 * net(11.0 * p + 5.0)) * (1.0 - 0.25 * shadow);
	color.rgb *= 1.0 - 0.13 * shadow;

	// The colours of a drawn pass are already multiplied by alpha.
	vec4 shoal = texture(fish, uv);
	color.rgb = color.rgb * (1.0 - shoal.a) + shoal.rgb;
	color.a = 1.0;
}
