package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.syntax.GlslCompletion.Scopes.Declared;
import de.markusfisch.android.shadereditor.syntax.Knowledge.Kind;
import de.markusfisch.android.shadereditor.syntax.Knowledge.Symbol;
import de.markusfisch.android.shadereditor.tree.Nodes;
import de.markusfisch.android.shadereditor.tree.ShaderTree.Expression;

/**
 * The types of the expressions of the syntax tree, as the language
 * names them: a name has the type its declaration seen where it is
 * written says, a call the type it constructs or what its function
 * returns ({@link GlslTypes#builtin} for one of the language), a member
 * or an index what the field of a struct or {@link GlslTypes} says.
 *
 * What the text does not declare where a name is written is asked of
 * the files around it, then of the variables of the language. A type
 * that cannot be told is null; nothing is guessed.
 */
final class GlslTyper {
	private final GlslCompletion.Scopes scopes;
	private final Knowledge.Scope outside;

	// A type, and where its word is written: there a struct's name
	// means the struct seen there. -1 where the text does not write it.
	private record Typed(String type, int at) {
	}

	GlslTyper(GlslCompletion.Scopes scopes, Knowledge.Scope outside) {
		this.scopes = scopes;
		this.outside = outside;
	}

	/** The type of value, or null. */
	String type(Expression value) {
		Typed typed = typed(value);
		return typed == null ? null : typed.type;
	}

	/** The types of the arguments of call, in their order. */
	List<String> arguments(Expression call) {
		List<String> types = new ArrayList<>();
		for (Expression argument : arguments(call.parts())) {
			types.add(type(argument));
		}
		return types;
	}

	/**
	 * The names of the members of value, a struct's fields in their
	 * order or a vector's components; null for none.
	 */
	List<String> members(Expression value) {
		Typed typed = typed(value);
		Map<String, String> fields = struct(typed);
		List<String> members = fields != null ? new ArrayList<>(fields.keySet())
				: typed != null ? GlslTypes.swizzles(typed.type)
				: Collections.<String>emptyList();
		return members.isEmpty() ? null : members;
	}

	/** The arguments of parts of a call: no array's size, nothing missing. */
	static List<Expression> arguments(List<Expression> parts) {
		List<Expression> arguments = new ArrayList<>(parts.size());
		for (Expression part : parts) {
			if (part.kind() != Nodes.CONSTANT && part.kind() != Nodes.MISSING) {
				arguments.add(part);
			}
		}
		return arguments;
	}

	private Typed typed(Expression value) {
		if (value == null) {
			return null;
		}
		List<Expression> parts = value.parts();
		String word = value.tokens().isEmpty() ? "" : value.tokens().get(0);
		switch (value.kind()) {
			case Nodes.NAME:
				return variable(word, value.start());
			case Nodes.LITERAL:
				return typed(word.equals("true") || word.equals("false") ? "bool"
						: GlslTypes.literal(word), -1);
			case Nodes.CALL:
				return call(value);
			case Nodes.MEMBER:
				return member(typed(parts.get(0)), value);
			case Nodes.INDEX:
				Typed array = typed(parts.get(0));
				return array == null ? null
						: typed(GlslTypes.element(array.type), array.at);
			case Nodes.UNARY:
				return word.equals("!") ? typed("bool", -1) : typed(parts.get(0));
			case Nodes.BINARY:
				Typed a = typed(parts.get(0));
				Typed b = typed(parts.get(parts.size() - 1));
				return word.length() == 1 && "+-*/%&|^".indexOf(word.charAt(0)) >= 0
						? typed(GlslTypes.arithmetic(a == null ? null : a.type,
								word.charAt(0), b == null ? null : b.type), -1)
						: word.equals(",") ? b
						: word.equals("<<") || word.equals(">>") ? a
						: typed("bool", -1);
			case Nodes.TERNARY:
				// The arms have one type, if it is told.
				Typed yes = parts.size() > 1 ? typed(parts.get(1)) : null;
				return yes != null || parts.size() < 3 ? yes : typed(parts.get(2));
			case Nodes.PARENTHESES:
			case Nodes.ASSIGNMENT:
			case Nodes.CONSTANT:
				return parts.isEmpty() ? null : typed(parts.get(0));
			default:
				return null;
		}
	}

	private static Typed typed(String type, int at) {
		return type == null ? null : new Typed(type, at);
	}

	// The type of the variable name as it is seen at offset.
	private Typed variable(String name, int offset) {
		Declared seen = scopes.seen(name, offset);
		if (seen != null) {
			return seen.function() ? null : typed(seen.type(), seen.from() - 1);
		}
		for (Symbol symbol : outside.find(name)) {
			if (symbol.kind() != Kind.FUNCTION && symbol.kind() != Kind.TYPE &&
					symbol.kind() != Kind.MACRO) {
				return typed(symbol.type(), -1);
			}
		}
		return typed(builtinVariable(name), -1);
	}

	// What call constructs or returns: of the heads of its function the
	// text has where it is written and those of the files around it,
	// the ones that take its arguments. A variable seen there hides
	// the function.
	private Typed call(Expression call) {
		List<String> tokens = call.tokens();
		String name = tokens.get(0);
		String array = tokens.size() > 1 && tokens.get(1).equals("[") ? "[]" : "";
		if (isType(name) || struct(typed(name, call.start())) != null) {
			return typed(name + array, call.start());
		}
		Declared seen = scopes.seen(name, call.start());
		if (seen != null && !seen.function()) {
			return null;
		}
		List<Declared> heads = scopes.heads(name, call.start());
		for (Symbol symbol : outside.find(name)) {
			if (symbol.kind() == Kind.FUNCTION) {
				List<String> parameters = new ArrayList<>();
				for (Symbol part : symbol.parts()) {
					parameters.add(part.type());
				}
				heads.add(new Declared(name, -1, -1, true, symbol.type(),
						parameters));
			}
		}
		return returns(name, heads, arguments(call));
	}

	// What the heads that take arguments of these types return, as far
	// as they are known, if they all return the same; if none takes
	// them, what the function of the language named name returns, else
	// what every head returns.
	private static Typed returns(String name, List<Declared> heads,
			List<String> arguments) {
		Declared taken = null;
		for (int pass = 0; pass < 2 && taken == null; ++pass) {
			String builtin = pass == 1 ? GlslTypes.builtin(name, arguments) : null;
			if (builtin != null) {
				return typed(builtin, -1);
			}
			for (Declared head : heads) {
				List<String> parameters = head.parameters();
				if (pass == 0 && (parameters.size() != arguments.size() ||
						!GlslTypes.accepts(parameters, arguments))) {
					continue;
				} else if (head.type() == null || (taken != null &&
						!head.type().equals(taken.type()))) {
					return null;
				}
				taken = taken != null ? taken : head;
			}
		}
		return taken == null ? null : typed(taken.type(), taken.from() - 1);
	}

	// The field of a struct, the components of a vector, or the length
	// of an array that member selects of value. A field's type is
	// written in its struct.
	private Typed member(Typed value, Expression member) {
		List<String> tokens = member.tokens();
		if (tokens.size() != 2) {
			return tokens.size() > 1 && tokens.get(1).equals("length")
					? typed("int", -1) : null;
		}
		Map<String, String> fields = struct(value);
		if (fields == null) {
			return value == null ? null
					: typed(GlslTypes.swizzle(value.type, tokens.get(1)), -1);
		}
		Declared struct = scopes.seen(value.type, value.at);
		return typed(fields.get(tokens.get(1)),
				struct != null ? struct.from() : value.at);
	}

	// The fields of the struct or block value names, by name in their
	// order, with their types; null for another type. What the text
	// does not declare where the name is written, the files around it
	// may.
	private Map<String, String> struct(Typed value) {
		if (value == null || isType(value.type)) {
			return null;
		}
		Map<String, String> fields = scopes.fields(value.type, value.at);
		if (fields != null) {
			return fields;
		}
		for (Symbol symbol : outside.find(value.type)) {
			if (symbol.kind() == Kind.TYPE) {
				fields = new LinkedHashMap<>();
				for (Symbol field : symbol.parts()) {
					fields.put(field.name(), field.type());
				}
				return fields;
			}
		}
		return null;
	}
	// Whether word is a type of the language.
	private static boolean isType(String word) {
		Style style = GlslWords.style(word, 0, word.length());
		return style == Style.PRIMITIVE || style == Style.TYPE_VECTOR ||
				style == Style.TYPE_MATRIX || style == Style.TYPE_SAMPLER ||
				style == Style.TYPE;
	}

	// The type of a variable of the language a fragment shader has.
	private static String builtinVariable(String name) {
		switch (name) {
			case "gl_FragCoord":
			case "gl_FragColor":
				return "vec4";
			case "gl_PointCoord":
				return "vec2";
			case "gl_FragDepth":
				return "float";
			case "gl_FrontFacing":
				return "bool";
			default:
				return null;
		}
	}
}
