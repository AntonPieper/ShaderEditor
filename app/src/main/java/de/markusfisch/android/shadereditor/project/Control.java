package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * One thing a shader's author lets others turn: a constant, the speed of
 * {@code time}, or the picture an input reads, marked by a {@code #pragma se control} line (SPEC 3.3).
 * The text keeps the author's value; what somebody chose is handed to the
 * build beside it.
 *
 * @param file      the file that declares it; with constant its identity,
 *                  so one include read by two passes is one control
 * @param pragma    line of the {@code #pragma}, from 1
 * @param line      of the declaration, from 1; of a picture, of its input
 * @param constant  its name, {@code time}, or the sampler of a picture
 * @param name      the one written, or made from the constant ({@code
 *                  GLOW_SIZE} is "Glow size"); "Speed" for time
 * @param min       the range of a number or a speed; 0 to the last choice
 *                  for a choice, 0 to 1 for a colour
 * @param choices   the words of a choice, else empty
 * @param author    the value in the text: one number, three for a colour,
 *                  none for a picture
 * @param statement where the declaration stands in its line, null for
 *                  time and a picture; else the line holds nothing else
 * @param value     where its value stands in it, the path in its quotes for
 *                  a picture, null for time
 */
public record Control(
		ProjectPath file,
		int pragma,
		int line,
		String constant,
		String name,
		Kind kind,
		double min,
		double max,
		List<String> choices,
		Value author,
		Span statement,
		Span value) {
	public enum Kind {FLOAT, INT, CHOICE, COLOUR, SPEED, PICTURE}

	/** Characters of the line from start up to, not with, end. */
	public record Span(int start, int end) {
	}

	/** What a control is told by: the same in every pass that reads it. */
	public record Key(ProjectPath file, String constant) {
	}

	/**
	 * What a control is set to: numbers, as many as its kind has, or the
	 * path of a picture as the line of its input names it. photo is the file
	 * of the app's own that stands there, null where it is the author's;
	 * it makes no other value.
	 */
	public record Value(List<Double> parts, String path, File photo) {
		public static Value of(double... numbers) {
			List<Double> parts = new ArrayList<>();
			for (double number : numbers) {
				parts.add(number);
			}
			return new Value(List.copyOf(parts), null, null);
		}

		static Value picture(String path) {
			return new Value(List.of(), path, null);
		}

		/** A photo, which a copy has beside the file that names it. */
		static Value of(File photo) {
			return new Value(List.of(), AppTextures.FOLDER + "/" +
					photo.getName(), photo);
		}

		/** What is in the file of photo. Off the main thread. */
		public ProjectFiles.Read read() {
			return new DirectoryProjectFiles(photo.getParentFile()).read(
					ProjectPath.of(photo.getName()));
		}

		public double number() {
			return parts.get(0);
		}

		public double[] numbers() {
			double[] numbers = new double[parts.size()];
			for (int i = 0; i < numbers.length; ++i) {
				numbers[i] = parts.get(i);
			}
			return numbers;
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Value value &&
					parts.equals(value.parts) &&
					Objects.equals(path, value.path);
		}

		@Override
		public int hashCode() {
			return Objects.hash(parts, path);
		}
	}

	public static final String TIME = "time";
	/** The most characters of a name and of a choice. */
	public static final int MAX_NAME = 40;

	public Control {
		choices = List.copyOf(choices);
	}

	public Key key() {
		return new Key(file, constant);
	}

	/** This with another value to go back to than the text's. */
	public Control withAuthor(double value) {
		return new Control(file, pragma, line, constant, name, kind, min, max,
				choices, Value.of(value), statement, this.value);
	}

	/**
	 * Return value as this can take it: the author's where it is null, of
	 * the wrong length or not a number, else every part in the range (a
	 * whole number for an int or a choice).
	 */
	public Value safe(Value value) {
		if (value == null || value.parts.size() != author.parts.size() ||
				(value.path == null) != (author.path == null)) {
			return author;
		} else if (kind == Kind.PICTURE) {
			return value;
		}
		double[] safe = value.numbers();
		boolean whole = kind == Kind.INT || kind == Kind.CHOICE;
		for (int i = 0; i < safe.length; ++i) {
			if (Double.isNaN(safe[i])) {
				return author;
			}
			double part = whole ? Math.rint(safe[i]) : safe[i];
			safe[i] = Math.max(min, Math.min(max, part));
		}
		return Value.of(safe);
	}

	/**
	 * The text of a value as GLSL of both versions reads it at the place
	 * of the author's: a float with a point and every digit it has, never
	 * rounded to 0.0 nor written with a comma, an int whole. Of a photo its
	 * path in quotes.
	 */
	public String literal(Value chosen) {
		double[] value = chosen.numbers();
		switch (kind) {
			case PICTURE:
				return '"' + chosen.path + '"';
			case COLOUR:
				return "vec3(" + real(value[0]) + ", " + real(value[1]) +
						", " + real(value[2]) + ")";
			case INT:
			case CHOICE:
				return Long.toString((long) value[0]);
			default:
				return real(value[0]);
		}
	}

	/** Where the photo of value stands among the files. */
	public ProjectPath at(Value value) {
		String folder = file.getFolder();
		return ProjectPath.of((folder.isEmpty() ? "" : folder + "/") +
				value.path);
	}

	private static String real(double value) {
		String text = BigDecimal.valueOf(value).toPlainString();
		return text.indexOf('.') < 0 ? text + ".0" : text;
	}

	/**
	 * Return value, chosen for was, which is this control in another text,
	 * as it is for this: a choice by its word. Null where the text says
	 * otherwise since: another kind or author's value, or no such word.
	 */
	public Value from(Control was, Value value) {
		Value author = as(was, was.safe(null));
		return author != null && author.equals(safe(null))
				? as(was, was.safe(value))
				: null;
	}

	private Value as(Control was, Value value) {
		if (kind != was.kind || kind != Kind.CHOICE) {
			return kind == was.kind ? value : null;
		}
		int word = choices.indexOf(was.choices.get((int) value.number()));
		return word < 0 ? null : Value.of(word);
	}

	/** GLOW_SIZE as "Glow size": lower case, "_" a space. */
	static String nameOf(String constant) {
		String words = String.join(" ", constant.toLowerCase(Locale.ROOT)
				.split("_+")).strip();
		return words.isEmpty() ? constant
				: Character.toUpperCase(words.charAt(0)) + words.substring(1);
	}
}
