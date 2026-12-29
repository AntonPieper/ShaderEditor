// How the phone lies in space: `vec4 q = attitude();`, and where up is,
// `vec3 up = senseGravity();`.
//
// The pass attitude.frag comes along and works it out of the gyroscope, the
// accelerometer and the compass. turn.glsl makes a compass of it.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.
#ifndef LIB_SENSE_ATTITUDE_GLSL
#define LIB_SENSE_ATTITUDE_GLSL
#pragma se input "attitude.frag"
uniform highp sampler2D senseAttitude;
#if __VERSION__ >= 300
#define SENSE_AT(i) texelFetch(senseAttitude, ivec2(i, 0), 0).rgb
#else
#define SENSE_AT(i) texture2D(senseAttitude, vec2((float(i) + 0.5) / 8.0, 0.5)).rgb
#endif
highp float senseNumber(highp vec3 c) { return dot(floor(c * 255.0 + 0.5), vec3(65536.0, 256.0, 1.0)) / 8388607.0 - 1.0; }

/// The turn from the phone's axes to east, north and up, a quaternion.
/// All 0 until the sensors have said something.
highp vec4 attitude() {
	highp vec4 q = vec4(senseNumber(SENSE_AT(0)), senseNumber(SENSE_AT(1)), senseNumber(SENSE_AT(2)), senseNumber(SENSE_AT(3)));
	// The black of a new picture reads as -1 four times, which is no quaternion.
	return abs(dot(q, q) - 1.0) > 0.1 ? vec4(0.0) : normalize(q);
}
/// Where up is for the phone, 9.81 long: what `gravity` was. All 0 until the sensors
/// have said something.
highp vec3 senseGravity() {
	highp vec4 q = attitude();
	return 9.81 * vec3(2.0 * (q.x * q.z - q.y * q.w), 2.0 * (q.y * q.z + q.x * q.w), q.w * q.w + q.z * q.z - q.x * q.x - q.y * q.y);
}
#endif
