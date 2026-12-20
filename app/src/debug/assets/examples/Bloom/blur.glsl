// One half of a Gaussian blur, for blur-x.frag and blur-y.frag.
//
// A round blur of 17 x 17 reads is the same as 17 reads along x and
// then 17 along y over the result: 34 instead of 289.

// How far the glow reaches; 1 = the short side of the screen.
const float REACH = 0.2;

// The mean of picture around uv along axis, (1, 0) or (0, 1). Near
// reads count more, by a bell curve.
//
// The small pictures hold the square root of the light: 8 bits have few
// steps in the dark, where a glow ends, and the root has more there.
// So each read is squared, and the result is a root again.
vec3 blur(sampler2D picture, vec2 uv, vec2 axis, vec2 resolution) {
	vec2 reach = axis * REACH * min(resolution.x, resolution.y) / resolution;
	vec3 sum = vec3(0.0);
	float total = 0.0;
	for (int i = -8; i <= 8; ++i) {
		float x = float(i) / 8.0; // -1 to 1
		float weight = exp(-5.0 * x * x);
		vec3 root = texture2D(picture, uv + x * reach).rgb;
		sum += weight * root * root;
		total += weight;
	}
	return sqrt(sum / total);
}
