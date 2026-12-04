package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

/**
 * The nodes of a piece of the tree. A node is a kind and the compiled
 * tokens it covers, [first, end); a node's children come before it,
 * so the last node of an item is the item. An ERROR node holds tokens
 * that fit nowhere; a MISSING node is empty and stands where a token
 * should be; a CONSTANT node holds an expression GLSL needs as a
 * constant.
 */
public final class Nodes {
	public static final byte FUNCTION = 1;
	public static final byte PROTOTYPE = 2;
	public static final byte DECLARATION = 3;
	public static final byte PRECISION = 4;
	public static final byte STRUCT = 5;
	public static final byte FIELD = 6;
	public static final byte PARAMETER = 7;
	public static final byte QUALIFIERS = 8;
	public static final byte TYPE = 9;
	public static final byte DECLARATOR = 10;
	public static final byte BLOCK = 11;
	public static final byte IF = 12;
	public static final byte LOOP = 13;
	public static final byte SWITCH = 14;
	public static final byte LABEL = 15;
	public static final byte JUMP = 16;
	public static final byte EXPRESSION_STATEMENT = 17;
	public static final byte CALL = 18;
	public static final byte INDEX = 19;
	public static final byte MEMBER = 20;
	public static final byte BINARY = 21;
	public static final byte UNARY = 22;
	public static final byte TERNARY = 23;
	public static final byte ASSIGNMENT = 24;
	public static final byte PARENTHESES = 25;
	public static final byte NAME = 26;
	public static final byte LITERAL = 27;
	// ERROR, MISSING and MISSING_SEMICOLON follow each other, in this
	// order: ShaderTree.first counts them from ERROR.
	public static final byte ERROR = 28;
	public static final byte MISSING = 29;
	/** A MISSING node of a ';'. */
	public static final byte MISSING_SEMICOLON = 30;
	/**
	 * An expression where GLSL needs a constant: an array's size, a
	 * value in layout(), a case label, the initializer of a const or a
	 * global variable, and in GLSL ES 1.00 an index and the header of a
	 * for loop (Appendix A).
	 */
	public static final byte CONSTANT = 31;

	int size;
	byte[] kind = new byte[64];
	int[] first = new int[64];
	int[] end = new int[64];

	void add(byte kind, int first, int end) {
		if (size == this.kind.length) {
			resize(Math.max(16, size * 2));
		}
		this.kind[size] = kind;
		this.first[size] = first;
		this.end[size++] = end;
	}

	void trim() {
		resize(size);
	}

	private void resize(int capacity) {
		kind = Arrays.copyOf(kind, capacity);
		first = Arrays.copyOf(first, capacity);
		end = Arrays.copyOf(end, capacity);
	}
}
