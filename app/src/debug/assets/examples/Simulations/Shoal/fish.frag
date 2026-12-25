#version 300 es
precision highp float;

/// The skin of a fish seen from above: a dark back, bright flanks.

in vec2 skin;
flat in float kind;
out vec4 color;

void main() {
	float side = abs(skin.y);
	vec3 back = mix(vec3(0.10, 0.24, 0.30), vec3(0.22, 0.42, 0.42), kind);
	vec3 flank = mix(vec3(0.55, 0.78, 0.80), vec3(0.85, 0.92, 0.86), kind);
	if (kind > 0.93) { // one in fourteen is a goldfish
		back = vec3(0.80, 0.24, 0.05);
		flank = vec3(1.0, 0.62, 0.20);
	}
	vec3 paint = mix(back, flank, smoothstep(0.15, 0.7, side));
	paint = mix(paint, back, 0.7 * smoothstep(0.75, 0.95, skin.x)); // the tail
	float soft = fwidth(skin.y);
	float inside = 1.0 - smoothstep(1.0 - 1.5 * soft, 1.0, side);
	inside *= smoothstep(0.0, 0.03, 0.91 + 0.09 * side - skin.x); // a notch in the tail
	color = vec4(paint, inside);
}
