// How the wind and the pressure fit into the four bytes of a pixel.

const float STORM = 4.0; // the most a wind or a pressure can be

// The wind each way, as roots, so that a breeze has fine steps too.
vec2 windOf(vec4 pixel) {
	vec2 root = (floor(pixel.xy * 255.0 + 0.5) - 128.0) / 127.0;
	return STORM * root * abs(root);
}

// The pressure; 0 is at rest.
float pressureOf(vec4 pixel) {
	return STORM * (dot(floor(pixel.zw * 255.0 + 0.5), vec2(256.0, 1.0)) - 32768.0) / 32767.0;
}

vec4 packAir(vec2 wind, float pressure) {
	vec2 root = sign(wind) * sqrt(min(abs(wind) / STORM, 1.0));
	float p = floor(clamp(pressure / STORM, -1.0, 1.0) * 32767.0 + 32768.5);
	return vec4(floor(root * 127.0 + 128.5), floor(p / 256.0), mod(p, 256.0)) / 255.0;
}
