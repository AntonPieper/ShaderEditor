package de.markusfisch.android.shadereditor.syntax;

import java.util.Set;

/**
 * The stage a file is written for, which decides the words of the
 * language completion offers in it: what only a vertex shader has is
 * not offered in a fragment shader, and the other way round. A file
 * either stage may read, as an include, is offered both.
 */
public enum ShaderStage {
	VERTEX,
	FRAGMENT,
	BOTH;

	private static final Set<String> VERTEX_ONLY = Set.of("gl_Position",
			"gl_PointSize", "gl_VertexID", "gl_InstanceID");
	private static final Set<String> FRAGMENT_ONLY = Set.of("gl_FragCoord",
			"gl_FrontFacing", "gl_FragColor", "gl_FragData", "gl_FragDepth",
			"gl_PointCoord", "gl_HelperInvocation", "discard", "dFdx", "dFdy",
			"fwidth");

	/** Whether a word of the language is the language's in this stage. */
	public boolean has(String word) {
		return this == BOTH || !(this == VERTEX
				? FRAGMENT_ONLY : VERTEX_ONLY).contains(word);
	}
}
