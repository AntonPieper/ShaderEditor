package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.project.Word;

public class UniformDef {
	interface Writer {
		void write(@NonNull FrameInputs in, @NonNull UniformOutput out);
	}

	interface SourceWriter<S extends UniformSource> {
		void write(@NonNull S source, @NonNull UniformOutput out);
	}

	private interface Body {
		void write(
				@NonNull FrameInputs in,
				@Nullable UniformSource source,
				@NonNull UniformOutput out);
	}

	@NonNull
	private final String name;
	@NonNull
	private final GlslType type;
	private final int arrayLength;
	@StringRes
	private final int description;
	@Nullable
	private final UniformSource.Key<?> source;
	// Null for a declaration only, which the engine never writes.
	@Nullable
	private final Body body;
	// The same builtin declared with another type, written its own way.
	@Nullable
	private final UniformDef alternative;
	@NonNull
	private final Change change;
	// The components that change as partly says, or null for all.
	@Nullable
	private final String components;
	@NonNull
	private final Change partly;

	UniformDef(
			@NonNull String name,
			@NonNull GlslType type,
			int arrayLength,
			@StringRes int description,
			@NonNull Writer writer) {
		this(name, type, arrayLength, description, null,
				(in, source, out) -> writer.write(in, out));
	}

	<S extends UniformSource> UniformDef(
			@NonNull String name,
			@NonNull GlslType type,
			int arrayLength,
			@StringRes int description,
			@NonNull UniformSource.Key<S> source,
			@NonNull SourceWriter<S> writer) {
		this(name, type, arrayLength, description, source,
				(in, s, out) -> writer.write(source.cast(s), out));
	}

	// A uniform that a line asks for, under the author's name.
	static <S extends UniformSource> UniformDef asked(
			@NonNull String name,
			@NonNull GlslType type,
			int arrayLength,
			@Nullable UniformSource.Key<S> source,
			@NonNull AskedWriter<? super S> writer,
			@NonNull Change change) {
		return new UniformDef(name, type, arrayLength, 0, source,
				(Body) (in, s, out) -> writer.write(
						source != null ? source.cast(s) : null, in, out))
				.on(change);
	}

	// How a name of the engine's that the program declares otherwise is to be
	// declared: it fits nothing, so it is warned about and reads zero.
	static UniformDef unmet(@NonNull String name, @NonNull GlslType type,
			int arrayLength) {
		return new UniformDef(name, type, arrayLength, 0, null, (Body) null) {
			@Nullable
			@Override
			UniformDef fitting(@NonNull GlUniform uniform) {
				return null;
			}
		};
	}

	// A builtin of a source whose value depends on the pass that reads it.
	static <S extends UniformSource> UniformDef scaled(
			@NonNull String name,
			@NonNull GlslType type,
			@StringRes int description,
			@NonNull UniformSource.Key<S> source,
			@NonNull AskedWriter<? super S> writer) {
		return new UniformDef(name, type, 0, description, source,
				(Body) (in, s, out) -> writer.write(source.cast(s), in, out));
	}

	interface AskedWriter<S extends UniformSource> {
		void write(@Nullable S source, @NonNull FrameInputs in,
				@NonNull UniformOutput out);
	}

	UniformDef(
			@NonNull String name,
			@NonNull GlslType type,
			@StringRes int description,
			@Nullable UniformSource.Key<?> source) {
		this(name, type, 0, description, source, (Body) null);
	}

	private UniformDef(
			@NonNull String name,
			@NonNull GlslType type,
			int arrayLength,
			@StringRes int description,
			@Nullable UniformSource.Key<?> source,
			@Nullable Body body) {
		this(name, type, arrayLength, description, source, body, null,
				Change.ALWAYS, null, Change.ALWAYS);
	}

	private UniformDef(
			@NonNull String name,
			@NonNull GlslType type,
			int arrayLength,
			@StringRes int description,
			@Nullable UniformSource.Key<?> source,
			@Nullable Body body,
			@Nullable UniformDef alternative,
			@NonNull Change change,
			@Nullable String components,
			@NonNull Change partly) {
		this.name = name;
		this.type = type;
		this.arrayLength = arrayLength;
		this.description = description;
		this.source = source;
		this.body = body;
		this.alternative = alternative;
		this.change = change;
		this.components = components;
		this.partly = partly;
	}

	// This builtin, that also takes a declaration of type, which writer
	// writes. The table and the uniform list show only this type.
	@NonNull
	UniformDef orAs(@NonNull GlslType type, @NonNull Writer writer) {
		return new UniformDef(name, this.type, arrayLength, description,
				source, body, new UniformDef(name, type, arrayLength,
				description, source, (in, s, out) -> writer.write(in, out)),
				change, components, partly);
	}

	// This builtin, whose value changes only then; without it, always.
	@NonNull
	UniformDef on(@NonNull Change change) {
		return new UniformDef(name, type, arrayLength, description, source,
				body, alternative, change, null, change);
	}

	// This builtin, of which these components change only then.
	@NonNull
	UniformDef on(@NonNull Change change, @NonNull String components) {
		return new UniformDef(name, type, arrayLength, description, source,
				body, alternative, this.change, components, change);
	}

	// When it changes for a program of this code, whose comments are
	// blanked.
	@NonNull
	Change change(@NonNull String code) {
		return components != null && !usesMore(code) ? partly : change;
	}

	// Whether code says its name without "." and some of the components
	// behind it; the name in its declaration, behind its type, is no use.
	private boolean usesMore(@NonNull String code) {
		String type = this.type.getKeyword();
		for (int at = 0, end; (at = Word.find(code, name, at)) >= 0; at = end) {
			end = at + name.length();
			if (at > 0 && Word.isSpace(code.charAt(at - 1)) &&
					code.startsWith(type, at - 1 - type.length())) {
				continue;
			}
			int dot = Word.skipSpace(code, end);
			if (dot == code.length() || code.charAt(dot) != '.') {
				return true;
			}
			int from = Word.skipSpace(code, dot + 1);
			int to = Word.end(code, from);
			for (int i = from; i < to; ++i) {
				if (components.indexOf(code.charAt(i)) < 0) {
					return true;
				}
			}
			if (from == to) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	public String getName() {
		return name;
	}

	@NonNull
	public GlslType getType() {
		return type;
	}

	// The type as a shader is to write it: a whole number may have 16 bits
	// in a fragment shader, which a place in a large world and these
	// counts and times pass; the weather's two are beyond the 65504 of a
	// mediump float.
	@NonNull
	public String getTypeWords() {
		return (type == GlslType.IVEC2 || name.equals("weatherAge") ||
				name.equals("weatherVisibility") || name.equals("frame") ||
				name.equals("second") ||
				name.equals("soundPosition") || name.equals("soundRate") ||
				name.equals("utcOffset") ? "highp " : "") +
				type.getKeyword();
	}

	// Whether it is a whole number that passes 32767.
	boolean isLongNumber() {
		return type != GlslType.FLOAT && getTypeWords().startsWith("highp ");
	}

	@NonNull
	public String getDeclarator() {
		return arrayLength > 0 ? name + "[" + arrayLength + "]" : name;
	}

	@StringRes
	public int getDescription() {
		return description;
	}

	@Nullable
	UniformSource.Key<?> getSource() {
		return source;
	}

	boolean fits(@NonNull GlUniform uniform) {
		return fitting(uniform) != null;
	}

	// This, its alternative, or null when the declaration fits neither.
	@Nullable
	UniformDef fitting(@NonNull GlUniform uniform) {
		if (fitsType(uniform)) {
			return this;
		}
		return alternative != null && alternative.fitsType(uniform)
				? alternative
				: null;
	}

	// A builtin of one value takes only a declaration of one value.
	private boolean fitsType(@NonNull GlUniform uniform) {
		return type.accepts(uniform.type()) && (arrayLength > 0 || uniform.size() == 1);
	}

	boolean isDeclarationOnly() {
		return body == null;
	}

	void write(
			@NonNull FrameInputs in,
			@Nullable UniformSource source,
			@NonNull UniformOutput out) {
		if (body == null) {
			throw new IllegalStateException(name + " is a declaration only");
		}
		body.write(in, source, out);
	}

	boolean isTold() {
		return change == Change.TOLD;
	}

	// What write() gave Rest.Values, once more.
	void write(@NonNull int[] bits, @NonNull UniformOutput out) {
		if (bits.length == 0) {
			// Its source had nothing to say.
			return;
		}
		var f = new float[bits.length];
		for (int i = 0; i < f.length; ++i) {
			f[i] = Float.intBitsToFloat(bits[i]);
		}
		if (arrayLength > 0) {
			// Behind how many there are.
			var all = Arrays.copyOfRange(f, 1, f.length);
			if (type == GlslType.VEC4) {
				out.setVec4Array(all, bits[0]);
			} else {
				out.setVec3Array(all, bits[0]);
			}
			return;
		}
		switch (type) {
			case IVEC2 -> out.setIvec2(bits[0], bits[1]);
			case FLOAT -> out.setFloat(f[0]);
			case VEC2 -> out.setVec2(f[0], f[1]);
			case VEC3 -> out.setVec3(f[0], f[1], f[2]);
			case VEC4 -> out.setVec4(f[0], f[1], f[2], f[3]);
			case MAT2 -> out.setMat2(f);
			case MAT3 -> out.setMat3(f);
			default -> out.setInt(bits[0]);
		}
	}
}
