#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The layer before it: islands, and nothing around them.
#pragma se pass size=1024x768

// How much of a pixel lies under a ridge.
float under(float y, float ridge) {
	return clamp(ridge - y + 0.5, 0.0, 1.0);
}

void main(void) {
	vec2 p = gl_FragCoord.xy;
	float far = 292.0 + 95.0 * exp(-pow((p.x - 90.0) / 120.0, 2.0)) +
			70.0 * exp(-pow((p.x - 740.0) / 130.0, 2.0)) + 5.0 * sin(0.05 * p.x) - 22.0;
	float near = 262.0 + 90.0 * exp(-pow((p.x - 930.0) / 110.0, 2.0)) +
			26.0 * exp(-pow((p.x - 180.0) / 70.0, 2.0)) + 3.0 * sin(0.08 * p.x) - 14.0;
	float a = under(p.y, far) * under(284.0, p.y), b = under(p.y, near) * under(262.0, p.y);
	gl_FragColor = vec4(mix(vec3(0.45, 0.33, 0.47), vec3(0.27, 0.22, 0.38), b), max(a, b));
}
