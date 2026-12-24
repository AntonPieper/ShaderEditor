package de.markusfisch.android.shadereditor.syntax;

import java.util.Collections;
import java.util.List;

/**
 * What a language knows about one version of one text, in words no
 * language owns. It never changes, so it may be asked on any thread. Its
 * offsets are UTF-16 offsets into that text.
 */
public interface Knowledge {
	enum Kind {
		FUNCTION,
		VARIABLE,
		UNIFORM,
		CONSTANT,
		MACRO,
		TYPE,
		PARAMETER,
		FIELD,
		/** A file whose text is part of this one. */
		INCLUDE
	}

	/**
	 * A declaration, a parameter or field of one, or a file the text
	 * names. detail is never null. file is null for a symbol of this text;
	 * start and end are offsets in the text it was read from, which for a
	 * symbol of another file is not its file. A parameter without a name
	 * has an empty one. type is without qualifiers, for a function what it
	 * returns, or null.
	 */
	record Symbol(String name, Kind kind, String detail,
			String documentation, String file, int start, int end, int from,
			int to, List<Symbol> parts, String type) {
		/** Return this symbol as one of file. */
		public Symbol in(String file) {
			return new Symbol(name, kind, detail, documentation, file, start,
					end, from, to, parts, type);
		}
	}

	/**
	 * What is declared outside of a text and known in it, as the files
	 * around it tell at the moment it is asked: as they were when they
	 * were last read ({@link #read}).
	 */
	interface Scope {
		/** Nothing is declared outside. */
		Scope NONE = new Scope() {
			@Override
			public List<String> names() {
				return Collections.emptyList();
			}

			@Override
			public List<Symbol> find(CharSequence word) {
				return Collections.emptyList();
			}

			@Override
			public int line(Symbol symbol) {
				return -1;
			}
		};

		/**
		 * Return the names declared outside, each once; the same list
		 * for as long as they stay the same.
		 */
		List<String> names();

		/**
		 * The GLSL ES version the text is in where it says none: that
		 * of the shader that includes it, else 100.
		 */
		default int version() {
			return 100;
		}

		/** The stage the text is written for, as the files around say. */
		default ShaderStage stage() {
			return ShaderStage.BOTH;
		}

		/**
		 * Return what word refers to outside of the text, as
		 * {@link Knowledge#at} does inside: a function with every form,
		 * else one symbol, or nothing; each with its file.
		 */
		List<Symbol> find(CharSequence word);

		/**
		 * Return the line, from 0, the name of symbol stands in in its
		 * file, for a symbol find or declarations gave; -1 if it cannot
		 * be told.
		 */
		int line(Symbol symbol);

		/**
		 * Return every declaration outside, each with its file, by
		 * file; none by default.
		 */
		default List<Symbol> declarations() {
			return Collections.emptyList();
		}

		/**
		 * Return what the text itself declares outside of functions, and
		 * its macros, as the programs that compile it compile it with
		 * what the files around it define: by its lines, each with its
		 * file; null where they cannot tell, and by default.
		 */
		default List<Symbol> compiled() {
			return null;
		}

		/**
		 * Read the files around the text again as they are now, off the
		 * main thread; heard runs on the main thread once the answers
		 * are of them. Asked after each reading of the text itself.
		 */
		default void read(Runnable heard) {
		}

		/**
		 * Ask for the 0-based lines of the text that are not compiled on
		 * a context of this language (CompiledSource.language), from the
		 * files as they are now; heard gets them on the main thread, none
		 * where it cannot tell, unless a later ask replaced this one. Return false when there is no
		 * one to ask.
		 */
		default boolean off(int language, Lines heard) {
			return false;
		}

		/**
		 * The text is not shown anymore: whoever asked to read hears
		 * nothing more, and nothing here holds them.
		 */
		default void close() {
		}
	}

	/** What hears the lines of a text. */
	interface Lines {
		void heard(List<Integer> lines);
	}

	Knowledge NONE = new Knowledge() {
		@Override
		public List<Symbol> symbols() {
			return Collections.emptyList();
		}

		@Override
		public List<Symbol> at(int offset, CharSequence word) {
			return Collections.emptyList();
		}

		@Override
		public List<Symbol> links() {
			return Collections.emptyList();
		}
	};

	// The outline.
	List<Symbol> symbols();

	/**
	 * What word refers to: a function with every form, else one symbol,
	 * or nothing. The offset says from where, so that a local hides what
	 * is declared outside; -1 asks by the name alone.
	 */
	List<Symbol> at(int offset, CharSequence word);

	/**
	 * Return the files the text includes, in its order, each with the
	 * path as written for a name and where the path stands.
	 */
	List<Symbol> links();
}
