#ifndef SHAPES_GLSL
#define SHAPES_GLSL

#define RADIUS 0.3
#define SCALED(x) ((x) * k)

struct Circle {
	vec2 center;
	float radius;
};

float disc(vec2 p, Circle c) {
	return length(p - c.center) - c.radius;
}

float ring(float x) {
	float k = 2.0;
	return SCALED(x);
}

#endif
