package de.markusfisch.android.shadereditor.project;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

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
		List<Double> author,
		Span statement,
		Span value) {
	public enum Kind {FLOAT, INT, CHOICE, COLOUR, SPEED, PICTURE}

	/** Characters of the line from start up to, not with, end. */
	public record Span(int start, int end) {
	}

	/** What a control is told by: the same in every pass that reads it. */
	public record Key(ProjectPath file, String constant) {
	}

	public static final String TIME = "time";
	/** The most characters of a name and of a choice. */
	public static final int MAX_NAME = 40;

	public Control {
		choices = List.copyOf(choices);
		author = List.copyOf(author);
	}

	public Key key() {
		return new Key(file, constant);
	}

	/** This with another value to go back to than the text's. */
	public Control withAuthor(double value) {
		return new Control(file, pragma, line, constant, name, kind, min, max,
				choices, List.of(value), statement, this.value);
	}

	/**
	 * Return value as this can take it: the author's where it is null, of
	 * the wrong length or not a number, else every part in the range (a
	 * whole number for an int or a choice).
	 */
	public double[] safe(double[] value) {
		double[] author = new double[this.author.size()];
		for (int i = 0; i < author.length; ++i) {
			author[i] = this.author.get(i);
		}
		if (value == null || value.length != author.length) {
			return author;
		}
		double[] safe = new double[author.length];
		boolean whole = kind == Kind.INT || kind == Kind.CHOICE;
		for (int i = 0; i < safe.length; ++i) {
			if (Double.isNaN(value[i])) {
				return author;
			}
			double part = whole ? Math.rint(value[i]) : value[i];
			safe[i] = Math.max(min, Math.min(max, part));
		}
		return safe;
	}

	/**
	 * The text of a value as GLSL of both versions reads it at the place
	 * of the author's: a float with a point and every digit it has, never
	 * rounded to 0.0 nor written with a comma, an int whole.
	 */
	public String literal(double[] value) {
		switch (kind) {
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

	private static String real(double value) {
		String text = BigDecimal.valueOf(value).toPlainString();
		return text.indexOf('.') < 0 ? text + ".0" : text;
	}

	/**
	 * Return value, chosen for was, which is this control in another text,
	 * as it is for this: a choice by its word. Null where the text says
	 * otherwise since: another kind or author's value, or no such word.
	 */
	public double[] from(Control was, double[] value) {
		double[] author = as(was, was.safe(null));
		return author != null && Arrays.equals(author, safe(null))
				? as(was, was.safe(value))
				: null;
	}

	private double[] as(Control was, double[] value) {
		if (kind != was.kind || kind != Kind.CHOICE) {
			return kind == was.kind ? value : null;
		}
		int word = choices.indexOf(was.choices.get((int) value[0]));
		return word < 0 ? null : new double[]{word};
	}

	/** GLOW_SIZE as "Glow size": lower case, "_" a space. */
	static String nameOf(String constant) {
		String words = String.join(" ", constant.toLowerCase(Locale.ROOT)
				.split("_+")).strip();
		return words.isEmpty() ? constant
				: Character.toUpperCase(words.charAt(0)) + words.substring(1);
	}
}
