package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.tree.Nodes;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.tree.ShaderTree.Expression;

/**
 * The whole numbers of a line that stand where GLSL ES, which converts
 * nothing, needs a float (LANGUAGE.md 9.10). Only where the types say so;
 * never in the head of a for, in an index or a shift, nor one out of a
 * macro's text.
 */
public final class WholeNumbers {
	private static final Pattern DECIMAL = Pattern.compile("0|[1-9][0-9]*");
	private static final Set<String> ARITHMETIC = words("+ - * /");
	private static final Set<String> COMPARES = words("< > <= >= == !=");
	private static final Set<String> CHANGES = words("+= -= *= /=");
	// Functions of the language that take floats alone.
	private static final Set<String> OF_FLOATS = words("radians degrees sin " +
			"cos tan asin acos atan sinh cosh tanh asinh acosh atanh pow exp " +
			"log exp2 log2 sqrt inversesqrt floor trunc round roundEven ceil " +
			"fract mod step smoothstep length distance dot cross normalize " +
			"faceforward reflect refract dFdx dFdy fwidth");
	// Those that take floats if one argument is one.
	private static final Set<String> OF_ONE_KIND = words("min max clamp mix");
	// Those whose third argument is a bias or a level.
	private static final Set<String> OF_TEXTURES = words("texture texture2D " +
			"textureCube textureLod texture2DLodEXT textureCubeLodEXT " +
			"textureProj texture2DProj textureProjLod");

	private final String text;
	private final GlslCompletion.Scopes scopes;
	private final GlslTyper typer;
	// Where each that needs it starts, and how it is written.
	private final Map<Integer, String> found = new TreeMap<>();

	private WholeNumbers(ShaderTree tree, String text) {
		this.text = text;
		scopes = GlslCompletion.Scopes.of(tree);
		typer = new GlslTyper(scopes, Knowledge.Scope.NONE);
	}

	/**
	 * Where they start and how they are written, in the order of the text:
	 * those of every expression with a part between from and to.
	 */
	public static Map<Integer, String> of(ShaderTree tree, String text,
			int from, int to) {
		List<ShaderTree.Given> given = tree.expressions(from, to);
		if (given.isEmpty()) {
			return Collections.emptyMap();
		}
		WholeNumbers numbers = new WholeNumbers(tree, text);
		for (ShaderTree.Given each : given) {
			Expression value = numbers.mended(each.value());
			if ("float".equals(each.to())) {
				numbers.asFloat(value);
			}
		}
		return numbers.found;
	}

	private static Set<String> words(String words) {
		return new HashSet<>(Arrays.asList(words.split(" ")));
	}

	// The expression with the numbers it needs as floats written so, which
	// gives it its type.
	private Expression mended(Expression e) {
		List<Expression> parts = new ArrayList<>(e.parts());
		String word = e.tokens().isEmpty() ? "" : e.tokens().get(0);
		if (word.equals("<<") || word.equals(">>")) {
			return e;
		}
		for (int i = 0; i < parts.size(); ++i) {
			if (i == 0 || e.kind() != Nodes.INDEX) {
				parts.set(i, mended(parts.get(i)));
			}
		}
		switch (e.kind()) {
			case Nodes.BINARY:
				if (ARITHMETIC.contains(word) || COMPARES.contains(word)) {
					alike(parts, 0);
				}
				break;
			case Nodes.ASSIGNMENT:
				String to = parts.size() == 2 ? typer.type(parts.get(0)) : null;
				if (word.equals("=") ? "float".equals(to)
						: CHANGES.contains(word) && isFloat(to)) {
					parts.set(1, asFloat(parts.get(1)));
				}
				break;
			case Nodes.TERNARY:
				alike(parts, 1);
				break;
			case Nodes.CALL:
				arguments(e, word, parts);
				break;
			default:
				break;
		}
		return new Expression(e.kind(), e.tokens(), e.start(), e.end(), parts);
	}

	// Of parts from first on, the numbers, if another is made of floats.
	private void alike(List<Expression> parts, int first) {
		boolean floats = false;
		for (int i = first; i < parts.size(); ++i) {
			floats |= isFloat(typer.type(parts.get(i)));
		}
		for (int i = first; floats && i < parts.size(); ++i) {
			parts.set(i, asFloat(parts.get(i)));
		}
	}

	private void arguments(Expression call, String name,
			List<Expression> parts) {
		GlslCompletion.Scopes.Declared seen = scopes.seen(name, call.start());
		if (call.tokens().size() > 1 && call.tokens().get(1).equals("[")) {
			for (int i = 0; name.equals("float") && i < parts.size(); ++i) {
				parts.set(i, parts.get(i).kind() == Nodes.CONSTANT
						? parts.get(i) : asFloat(parts.get(i)));
			}
		} else if (seen != null) {
			List<String> types = seen.function() ? null
					: new ArrayList<>(fields(name, call.start()).values());
			for (GlslCompletion.Scopes.Declared head : scopes.heads(name,
					call.start())) {
				if (head.parameters().size() == parts.size()) {
					// A prototype and its function are one.
					if (types != null && !types.equals(head.parameters())) {
						return;
					}
					types = head.parameters();
				}
			}
			for (int i = 0; types != null && types.size() == parts.size() &&
					i < parts.size(); ++i) {
				if ("float".equals(types.get(i))) {
					parts.set(i, asFloat(parts.get(i)));
				}
			}
		} else if (OF_ONE_KIND.contains(name)) {
			alike(parts, 0);
		} else if (OF_FLOATS.contains(name)) {
			for (int i = 0; i < parts.size(); ++i) {
				parts.set(i, asFloat(parts.get(i)));
			}
		} else if (OF_TEXTURES.contains(name) && parts.size() == 3) {
			parts.set(2, asFloat(parts.get(2)));
		}
	}

	private Map<String, String> fields(String struct, int offset) {
		Map<String, String> fields = scopes.fields(struct, offset);
		return fields != null ? fields : Collections.emptyMap();
	}

	private static boolean isFloat(String type) {
		return GlslTypes.base(type) == 'f' || GlslTypes.columns(type) > 0;
	}

	// e with its numbers as floats if it is made of whole numbers alone,
	// else e.
	private Expression asFloat(Expression e) {
		return isWhole(e) ? floats(e) : e;
	}

	private boolean isWhole(Expression e) {
		String word = e.tokens().isEmpty() ? "" : e.tokens().get(0);
		switch (e.kind()) {
			case Nodes.LITERAL:
				return DECIMAL.matcher(word).matches() &&
						text.startsWith(word, e.start()) &&
						e.end() == e.start() + word.length();
			case Nodes.UNARY:
				return (word.equals("-") || word.equals("+")) &&
						areWhole(e.parts(), 0);
			case Nodes.BINARY:
				return ARITHMETIC.contains(word) && areWhole(e.parts(), 0);
			case Nodes.PARENTHESES:
			case Nodes.CONSTANT:
				return areWhole(e.parts(), 0);
			case Nodes.TERNARY:
				return e.parts().size() == 3 && areWhole(e.parts(), 1);
			default:
				return false;
		}
	}

	private boolean areWhole(List<Expression> parts, int first) {
		for (int i = first; i < parts.size(); ++i) {
			if (!isWhole(parts.get(i))) {
				return false;
			}
		}
		return parts.size() > first;
	}

	private Expression floats(Expression e) {
		List<Expression> parts = new ArrayList<>(e.parts());
		for (int i = e.kind() == Nodes.TERNARY ? 1 : 0; i < parts.size(); ++i) {
			parts.set(i, floats(parts.get(i)));
		}
		List<String> tokens = e.tokens();
		if (e.kind() == Nodes.LITERAL) {
			found.put(e.start(), tokens.get(0));
			tokens = Collections.singletonList(tokens.get(0) + ".0");
		}
		return new Expression(e.kind(), tokens, e.start(), e.end(), parts);
	}
}
