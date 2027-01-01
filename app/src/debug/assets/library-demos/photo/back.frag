#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The photo's furthest layer: the evening sky and the sea.
#pragma se pass size=1024x768

void main(void) {
	vec2 p = gl_FragCoord.xy, sun = vec2(425.0, 372.0);
	float up = (p.y - 300.0) / 468.0, far = length(p - sun);
	vec3 color = mix(vec3(0.99, 0.66, 0.42), vec3(0.24, 0.30, 0.55), smoothstep(0.0, 0.9, up));
	color += vec3(0.5, 0.28, 0.10) * exp(-far / 110.0);
	color = mix(vec3(1.0, 0.93, 0.76), color, smoothstep(37.0, 39.0, far));
	if (up < 0.0) {
		color = mix(vec3(0.80, 0.50, 0.44), vec3(0.10, 0.16, 0.34), sqrt(-up / 0.65));
		// The sun on the waves, wider the nearer they are.
		float deep = 300.0 - p.y, wave = sin(900.0 / (deep + 18.0) * 2.0 + 0.7 * sin(0.013 * p.x));
		float path = exp(-abs(p.x - sun.x) / (22.0 + 0.5 * deep));
		color += vec3(0.75, 0.48, 0.26) * path * smoothstep(-0.2, 0.7, wave);
	}
	gl_FragColor = vec4(color, 1.0);
}
