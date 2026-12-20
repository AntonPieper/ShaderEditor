#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The firs, as they stand. Painting it takes long, and it never changes: so
// firs.frag paints it once, at the start and when the screen
// turns, and this pass only hands its own picture on. Once a second is
// the slowest a pass can be asked for.
#pragma se target fps=1 initial="firs.frag"
#pragma se input "forest.frag" frame=previous
uniform sampler2D kept;

uniform vec2 resolution; // size of this pass's picture in pixels

void main(void) {
	gl_FragColor = texture2D(kept, gl_FragCoord.xy / resolution);
}
