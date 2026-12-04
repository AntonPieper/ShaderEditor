package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

	GlslTyper(GlslCompletion.Scopes scopes, Knowledge.Scope outside) {
		this.scopes = scopes;
		this.outside = outside;
	}

	/** The type of value, or null. */
	String type(Expression value) {
		if (value == null) {
			return null;
		}
		List<Expression> parts = value.parts();
		String word = value.tokens().isEmpty() ? "" : value.tokens().get(0);
		switch (value.kind()) {
			case Nodes.NAME:
				return variable(word, value.start());
			case Nodes.LITERAL:
				return word.equals("true") || word.equals("false") ? "bool"
						: GlslTypes.literal(word);
			case Nodes.CALL:
				return call(value);
			case Nodes.MEMBER:
				return member(type(parts.get(0)), value);
			case Nodes.INDEX:
				return GlslTypes.element(type(parts.get(0)));
			case Nodes.UNARY:
				return word.equals("!") ? "bool" : type(parts.get(0));
			case Nodes.BINARY:
				String a = type(parts.get(0));
				String b = type(parts.get(parts.size() - 1));
				return word.length() == 1 && "+-*/%&|^".indexOf(word.charAt(0)) >= 0
						? GlslTypes.arithmetic(a, word.charAt(0), b)
						: word.equals(",") ? b
						: word.equals("<<") || word.equals(">>") ? a : "bool";
			case Nodes.TERNARY:
				// The arms have one type, if it is told.
				String yes = parts.size() > 1 ? type(parts.get(1)) : null;
				return yes != null || parts.size() < 3 ? yes : type(parts.get(2));
			case Nodes.PARENTHESES:
			case Nodes.ASSIGNMENT:
			case Nodes.CONSTANT:
				return parts.isEmpty() ? null : type(parts.get(0));
			default:
				return null;
		}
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
	 * The names of the members of what has type at offset, a struct's
	 * fields in their order or a vector's components; null for none.
	 */
	List<String> members(String type, int offset) {
		Map<String, String> fields = struct(type, offset);
		List<String> members = fields != null ? new ArrayList<>(fields.keySet())
				: GlslTypes.swizzles(type);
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

	// The type of the variable name as it is seen at offset.
	private String variable(String name, int offset) {
		GlslCompletion.Scopes.Declared seen = scopes.seen(name, offset);
		if (seen != null) {
			return seen.function() ? null : seen.type();
		}
		for (Symbol symbol : outside.find(name)) {
			if (symbol.kind() != Kind.FUNCTION && symbol.kind() != Kind.TYPE &&
					symbol.kind() != Kind.MACRO) {
				return symbol.type();
			}
		}
		return builtinVariable(name);
	}

	// What call constructs or returns.
	private String call(Expression call) {
		List<String> tokens = call.tokens();
		String name = tokens.get(0);
		String array = tokens.size() > 1 && tokens.get(1).equals("[") ? "[]" : "";
		if (isType(name) || struct(name, call.start()) != null) {
			return name + array;
		}
		List<String> returns = scopes.returns(name, call.start());
		if (!returns.isEmpty()) {
			// What all the heads return; else the arguments would say
			// which of them is called.
			return new HashSet<>(returns).size() == 1 ? returns.get(0) : null;
		}
		List<String> arguments = arguments(call);
		List<Symbol> forms = new ArrayList<>();
		for (Symbol symbol : outside.find(name)) {
			if (symbol.kind() == Kind.FUNCTION) {
				forms.add(symbol);
			}
		}
		return forms.isEmpty() ? GlslTypes.builtin(name, arguments)
				: returns(forms, arguments);
	}

	// What the forms of a function declared outside return that take
	// arguments of these types, as far as they are known, if they all
	// return the same; if none takes them, what every form returns.
	private static String returns(List<Symbol> forms, List<String> arguments) {
		String type = null;
		boolean taken = false;
		for (int pass = 0; pass < 2 && !taken; ++pass) {
			for (Symbol form : forms) {
				List<String> parameters = new ArrayList<>();
				for (Symbol part : form.parts()) {
					parameters.add(part.type());
				}
				if (pass == 0 && (parameters.size() != arguments.size() ||
						!GlslTypes.accepts(parameters, arguments))) {
					continue;
				} else if (form.type() == null || (taken &&
						!form.type().equals(type))) {
					return null;
				}
				type = form.type();
				taken = true;
			}
		}
		return type;
	}

	// The field of a struct, the components of a vector, or the length
	// of an array that member selects of a value of type.
	private String member(String type, Expression member) {
		List<String> tokens = member.tokens();
		if (tokens.size() != 2) {
			return tokens.size() > 1 && tokens.get(1).equals("length")
					? "int" : null;
		}
		Map<String, String> fields = struct(type, member.start());
		return fields != null ? fields.get(tokens.get(1))
				: GlslTypes.swizzle(type, tokens.get(1));
	}

	// The fields of the struct or block named type at offset, by name in
	// their order, with their types; null for another type.
	private Map<String, String> struct(String type, int offset) {
		if (type == null || isType(type)) {
			return null;
		}
		Map<String, String> fields = scopes.fields(type, offset);
		if (fields != null || scopes.declares(type)) {
			return fields;
		}
		for (Symbol symbol : outside.find(type)) {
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
