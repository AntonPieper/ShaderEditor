package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the names in pieces of the tree mean: for a token, the
 * declaration it names. It follows from the steps the parser wrote
 * ({@link Names}) and the rules of the language: a name means the
 * declaration of it that is nearest around the place and stands
 * before it.
 *
 * A function may have several heads: prototypes, definitions, other
 * forms. The name in a head means that head. A call means the heads
 * that take as many arguments as it has, all of them: which of two
 * forms with as many parameters is meant, the types of the arguments
 * say, and those are not worked out. A prototype and a definition
 * whose parameters are spelled alike, their names apart, are one
 * function, and a call means its definition. As for Mesa, "in" and a
 * precision say nothing there: "in highp float x" is "float".
 *
 * Where an arm that is off may be compiled by a driver and may
 * declare a name ({@link Preprocessor#maybe}), every later use of
 * that name which such a declaration would reach is marked a guess,
 * and so is what follows from its type. Behind a macro whose text is
 * not read, any name nothing declares is a guess.
 */
final class Meanings {
	/** Something declared: a variable, a function or a struct. */
	static final class Declared {
		static final byte VARIABLE = 1;
		static final byte FUNCTION = 2;
		static final byte STRUCT = 3;

		final byte kind;
		/**
		 * Where its name is written: a compiled token of a piece, and
		 * which of the pieces that is; null for a struct without a name.
		 */
		final Piece piece;
		final int at;
		final int token;
		/**
		 * A variable's struct or what a function returns: null for a
		 * type of the language, {@link #UNKNOWN} if the text does not
		 * say.
		 */
		Declared type;
		/** A struct's fields, by symbol. */
		HashMap<Integer, Declared> fields;
		/**
		 * The heads of a function's name, or those a call means: then
		 * this is no declaration itself.
		 */
		List<Declared> heads;
		/** How many parameters a head has. */
		int parameters;
		// How they are spelled, without their names.
		private String spelled;
		/**
		 * Of a prototype: the head that stands for it in a call, the
		 * definition with the same parameters once the text has one.
		 */
		Declared definition;
		/**
		 * Whether a call means these heads or the function of the
		 * language that has their name. GLSL ES 1.00 lets a shader add
		 * forms to a function of the language, and which form a call
		 * means its arguments say.
		 */
		boolean orLanguage;
		/** Whether its type is a guess. */
		boolean guess;
		/** Whether it is a variable outside every function. */
		boolean global;

		Declared(byte kind, Piece piece, int at, int token, Declared type) {
			this.kind = kind;
			this.piece = piece;
			this.at = at;
			this.token = token;
			this.type = type;
		}

		private Declared() {
			this((byte) 0, null, -1, -1, null);
		}
	}

	// In place of a declaration.
	/** A name the language itself has. */
	static final Declared LANGUAGE = new Declared();
	/** A name nothing before the place declares. */
	static final Declared UNDECLARED = new Declared();
	/** A member of a value whose type the text does not say. */
	static final Declared UNKNOWN = new Declared();
	/** A name inside an ERROR node. */
	static final Declared UNREAD = new Declared();
	/**
	 * A name that one scope declares twice. No text a compiler takes
	 * does; in one with a brace missing, a local may have come to
	 * stand beside a global, and which of them is meant cannot be told.
	 */
	static final Declared REDECLARED = new Declared();

	/**
	 * What every compiled token of every piece means: its declaration,
	 * the heads a call means, one of the five above, or null for a
	 * token that is no name or a word of the language.
	 */
	final Declared[][] declared;
	/** For the pieces that have any: which of its tokens mean a guess. */
	final boolean[][] guess;

	// A scope has a declaration by its name's symbol, and by ~symbol
	// what a driver may declare in it.
	private final ArrayList<HashMap<Integer, Declared>> scopes =
			new ArrayList<>();
	private final ArrayList<Declared> structs = new ArrayList<>();
	// How many names a driver may declare, the head read last, and
	// whether the name looked up last may be declared otherwise.
	private int maybes;
	private boolean anything;
	private Declared head;
	private boolean guessed;

	private Meanings(int pieces) {
		declared = new Declared[pieces][];
		guess = new boolean[pieces][];
		scopes.add(new HashMap<>());
	}

	/** Reads what the names of all the pieces of a text mean. */
	static Meanings of(List<Piece> pieces) {
		Meanings meanings = new Meanings(pieces.size());
		for (int i = 0; i < pieces.size(); ++i) {
			meanings.declared[i] = new Declared[pieces.get(i).tokens.size];
			meanings.read(pieces.get(i), i);
		}
		return meanings;
	}

	// Takes the steps of the piece at.
	private void read(Piece piece, int at) {
		Names names = piece.names;
		int[] symbol = piece.tokens.symbol;
		int[] maybe = piece.maybe;
		int m = 0;
		// The type of the value of each step, and whether it is a guess.
		Declared[] types = new Declared[names.size];
		boolean[] unsure = new boolean[names.size];
		for (int i = 0; i < names.size; ++i) {
			int a = names.a[i];
			int b = names.b[i];
			byte step = names.step[i];
			// What a driver may declare before the token of this step.
			int token = step == Names.OPEN || step == Names.CLOSE ? b
					: step == Names.END || step == Names.EITHER ||
							step == Names.PARAMETERS ? -1 : a;
			for (; m < maybe.length && maybe[m] <= token; m += 2) {
				mayDeclare(maybe[m + 1]);
			}
			Declared is = null;
			boolean guess = false;
			switch (step) {
				case Names.OPEN:
					scopes.add(new HashMap<>());
					continue;
				case Names.CLOSE:
					scopes.remove(scopes.size() - 1);
					continue;
				case Names.VARIABLE:
					is = declare(symbol[a], new Declared(Declared.VARIABLE,
							piece, at, a, b < 0 ? null : types[b]));
					is.guess = b >= 0 && unsure[b];
					is.global = scopes.size() == 1;
					break;
				case Names.FUNCTION: {
					is = head = new Declared(Declared.FUNCTION, piece, at, a,
							b < 0 ? null : types[b]);
					is.guess = b >= 0 && unsure[b];
					Declared name = scopes.get(0).get(symbol[a]);
					if (name == null) {
						name = new Declared();
						name.heads = new ArrayList<>();
						name.orLanguage = isBuiltin(piece.spelling(a));
						scopes.get(0).put(symbol[a], name);
					}
					if (name.heads == null) {
						scopes.get(0).put(symbol[a], REDECLARED);
					} else {
						name.heads.add(is);
					}
					break;
				}
				case Names.PARAMETERS:
					head.parameters = a;
					spell(piece, i);
					continue;
				case Names.STRUCT:
				case Names.BLOCK:
					is = new Declared(Declared.STRUCT, a < 0 ? null : piece, at,
							a, null);
					is.fields = new HashMap<>();
					if (a >= 0 && step == Names.STRUCT) {
						declare(symbol[a], is);
					}
					structs.add(is);
					types[i] = is;
					break;
				case Names.FIELD:
					is = new Declared(Declared.VARIABLE, piece, at, a,
							b < 0 ? null : types[b]);
					is.guess = b >= 0 && unsure[b];
					structs.get(structs.size() - 1).fields.put(symbol[a], is);
					break;
				case Names.END: {
					Declared block = structs.remove(structs.size() - 1);
					if (b == 1) {
						// A block without an instance: its fields are variables.
						for (Declared field : block.fields.values()) {
							declare(symbol[field.token], field);
						}
					}
					continue;
				}
				case Names.TYPE:
					// Only a struct is a type.
					is = find(symbol[a]);
					guess = guessed;
					is = is == REDECLARED || (is != null &&
							is.kind == Declared.STRUCT) ? is : null;
					types[i] = is == null || is == REDECLARED ? UNKNOWN : is;
					if (is == null && piece.spelling(a).startsWith("gl_")) {
						// gl_DepthRangeParameters.
						is = LANGUAGE;
						types[i] = null;
					}
					unsure[i] = guess;
					break;
				case Names.VALUE:
					is = find(symbol[a]);
					guess = guessed;
					types[i] = is == null ? UNKNOWN
							: is.kind == Declared.VARIABLE ? is.type : UNKNOWN;
					if (is == null && piece.spelling(a).startsWith("gl_")) {
						is = LANGUAGE;
						types[i] = null;
					}
					unsure[i] = guess || (is != null && is.guess);
					break;
				case Names.CALL:
					// Only a function or a struct is called: a variable
					// of the name does not hide a function of the language.
					is = find(symbol[a]);
					guess = guessed;
					is = is == REDECLARED || (is != null &&
							is.kind != Declared.VARIABLE) ? is : null;
					is = is != null && is.heads != null ? called(is, b) : is;
					types[i] = is == null || is == REDECLARED ? UNKNOWN
							: is.kind == Declared.FUNCTION ? is.type : is;
					if (is == null && isBuiltin(piece.spelling(a))) {
						is = LANGUAGE;
						types[i] = null;
					}
					unsure[i] = guess || (is != null && is.guess);
					break;
				case Names.MEMBER: {
					Declared of = types[b];
					guess = unsure[b];
					if (of == null) {
						is = LANGUAGE;
					} else if (of == UNKNOWN || of.fields == null) {
						is = UNKNOWN;
						types[i] = UNKNOWN;
					} else {
						is = of.fields.get(symbol[a]);
						types[i] = is == null ? UNKNOWN : is.type;
					}
					unsure[i] = guess || (is != null && is.guess);
					break;
				}
				case Names.EITHER:
					types[i] = types[a] == types[b] ? types[a] : UNKNOWN;
					unsure[i] = unsure[a] || unsure[b];
					continue;
				default:
					is = UNREAD;
					break;
			}
			if (a >= 0) {
				declared[at][a] = is == null ? UNDECLARED : is;
				if (guess) {
					if (this.guess[at] == null) {
						this.guess[at] = new boolean[declared[at].length];
					}
					this.guess[at][a] = true;
				}
			}
		}
		for (; m < maybe.length; m += 2) {
			mayDeclare(maybe[m + 1]);
		}
	}

	// A driver may declare a name here, or ~name for all that follows.
	private void mayDeclare(int name) {
		anything |= Math.min(name, ~name) == Preprocessor.ANYTHING;
		scopes.get(name < 0 ? 0 : scopes.size() - 1).put(Math.min(name, ~name),
				UNDECLARED);
		++maybes;
	}

	// Writes down how the parameters of the head read last are
	// spelled: the tokens of its parentheses but for the names the
	// steps before step i declare there, and "in" and precisions. A
	// head with the same spelling is the same function: its definition
	// stands for its prototypes.
	private void spell(Piece piece, int i) {
		Names names = piece.names;
		int[] symbol = piece.tokens.symbol;
		StringBuilder spelled = new StringBuilder();
		int t = head.token + 1;
		for (int depth = 0; t < piece.tokens.size; ++t) {
			boolean name = false;
			for (int k = i - 1; k >= 0 && names.step[k] != Names.FUNCTION; --k) {
				name |= names.step[k] == Names.VARIABLE && names.a[k] == t;
			}
			int s = symbol[t];
			spelled.append(name || s == Words.IN || s == Words.LOWP ||
					s == Words.MEDIUMP || s == Words.HIGHP ? "" : s + " ");
			depth += symbol[t] == Words.LEFT_PAREN ? 1
					: symbol[t] == Words.RIGHT_PAREN ? -1 : 0;
			if (depth == 0) {
				break;
			}
		}
		head.spelled = spelled.toString();
		boolean body = t + 1 < piece.tokens.size &&
				symbol[t + 1] == Words.LEFT_BRACE;
		Declared name = scopes.get(0).get(symbol[head.token]);
		for (Declared other : name.heads == null ? List.of(head) : name.heads) {
			if (other == head || !head.spelled.equals(other.spelled)) {
				continue;
			} else if (body) {
				other.definition = head;
			} else if (head.definition == null) {
				head.definition = other.definition != null ? other.definition
						: other;
			}
		}
	}

	// What a call with count arguments means of a function's heads:
	// those that take as many, or all if none does. One head is the
	// meaning itself. Null if only the language's function does.
	private static Declared called(Declared name, int count) {
		if (name.heads.size() == 1 && !name.orLanguage) {
			return name.heads.get(0);
		}
		List<Declared> all = new ArrayList<>();
		List<Declared> heads = new ArrayList<>();
		for (Declared head : name.heads) {
			Declared function = head.definition != null ? head.definition : head;
			if (!all.contains(function)) {
				all.add(function);
				if (function.parameters == count) {
					heads.add(function);
				}
			}
		}
		if (heads.isEmpty() && name.orLanguage) {
			// None of the shader's takes that many: the language's does.
			return null;
		}
		heads = heads.isEmpty() ? all : heads;
		Declared first = heads.get(0);
		if (heads.size() == 1 && !name.orLanguage) {
			return first;
		}
		Declared call = new Declared(Declared.FUNCTION, null, -1, -1,
				name.orLanguage ? UNKNOWN : first.type);
		call.heads = heads;
		call.orLanguage = name.orLanguage;
		for (Declared head : heads) {
			call.type = head.type == call.type ? call.type : UNKNOWN;
			call.guess |= head.guess;
		}
		return call;
	}

	private Declared declare(int symbol, Declared declared) {
		HashMap<Integer, Declared> scope = scopes.get(scopes.size() - 1);
		scope.put(symbol, scope.containsKey(symbol) ? REDECLARED : declared);
		return declared;
	}

	// The declaration a name means, or null; sets guessed if a driver
	// may declare the name in its scope or in one inside that, or if
	// it is not declared and a macro may have declared anything.
	private Declared find(int symbol) {
		guessed = false;
		for (int i = scopes.size() - 1; i >= 0; --i) {
			HashMap<Integer, Declared> scope = scopes.get(i);
			guessed |= maybes > 0 && scope.containsKey(~symbol);
			Declared declared = scope.get(symbol);
			if (declared != null) {
				return declared;
			}
		}
		guessed |= anything;
		return null;
	}

	// The functions of GLSL ES 1.00 and 3.00 that a fragment shader can
	// call.
	static final Set<String> FUNCTIONS = new HashSet<>(Arrays.asList((
			"radians degrees sin cos tan asin acos atan sinh cosh tanh " +
			"asinh acosh atanh pow exp log exp2 log2 sqrt inversesqrt abs " +
			"sign floor trunc round roundEven ceil fract mod modf min max " +
			"clamp mix step smoothstep isnan isinf floatBitsToInt " +
			"floatBitsToUint intBitsToFloat uintBitsToFloat packSnorm2x16 " +
			"unpackSnorm2x16 packUnorm2x16 unpackUnorm2x16 packHalf2x16 " +
			"unpackHalf2x16 length distance dot cross normalize faceforward " +
			"reflect refract matrixCompMult outerProduct transpose " +
			"determinant inverse lessThan lessThanEqual greaterThan " +
			"greaterThanEqual equal notEqual any all not texture2D " +
			"texture2DProj textureCube textureSize texture textureProj " +
			"textureLod textureOffset texelFetch texelFetchOffset " +
			"textureProjOffset textureLodOffset textureProjLod " +
			"textureProjLodOffset textureGrad textureGradOffset " +
			"textureProjGrad textureProjGradOffset dFdx dFdy fwidth"
	).split(" ")));

	private static boolean isBuiltin(String name) {
		return name.startsWith("gl_") || FUNCTIONS.contains(name);
	}
}
