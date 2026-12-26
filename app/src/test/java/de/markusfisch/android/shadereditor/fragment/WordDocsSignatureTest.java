package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import android.view.View;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.widget.SignatureView;

/** The call strip's parameters. */
@RunWith(RobolectricTestRunner.class)
public class WordDocsSignatureTest {
	@Test
	public void ownFormsOfABuiltInStandBesideItsForms() {
		WordDocs docs = docs("float length(float a, float b) { return a; }\n" +
				"float abs(float own) { return own; }\n");

		assertEquals(List.of("a", "b"), names(docs, "length", 0, "float"));
		// The built-in's, for what one's own does not take.
		assertEquals(List.of("x"), names(docs, "length", 0, "vec2"));
		// One that is redefined is one's own.
		assertEquals(List.of("own"), names(docs, "abs", 0, "float"));
		assertEquals(List.of("x"), names(docs, "abs", 0, "vec3"));
	}

	@Test
	public void aNameOnlyALaterVersionHasOrAVariableHasIsTheFilesAlone() {
		WordDocs docs = docs("float round(float own) { return own; }\n" +
				"float length;\n");

		assertEquals(List.of("own"), names(docs, "round", 0, "vec2"));
		assertEquals(null, names(docs, "length", 0, "vec2"));
	}

	private static List<String> names(WordDocs docs, String name, int argument,
			String type) {
		// The first ask of a built-in reads the docs.
		if (docs.signature("mix", 0, List.of(), Map.of()) == null) {
			Screens.until("the docs",
					() -> docs.signature("mix", 0, List.of(), Map.of()) != null);
		}
		SignatureView.Signature read =
				docs.signature(name, argument, List.of(type), Map.of());
		return read == null ? null : read.parameters();
	}

	private static WordDocs docs(String text) {
		Knowledge known = GlslKnowledge.of(text);
		return new WordDocs(new View(RuntimeEnvironment.getApplication()),
				new WordDocs.Host() {
					@NonNull
					@Override
					public Knowledge declared() {
						return known;
					}

					@NonNull
					@Override
					public Knowledge.Scope scope() {
						return Knowledge.Scope.NONE;
					}

					@Override
					public int offset() {
						return text.length();
					}

					@Override
					public List<Knowledge.Symbol> field(@NonNull String word) {
						return null;
					}

					@Override
					public int at(@NonNull String word) {
						return -1;
					}

					@Override
					public Runnable value(int offset) {
						return null;
					}

					@Override
					public void definition(@NonNull String word, int offset) {
					}

					@Override
					public void onDocsRead() {
					}

					@Override
					public void addUniforms(@NonNull List<String> statements) {
					}

					@Override
					public void uses(@NonNull String word, String file, int at,
							boolean keyboard, boolean rename) {
					}
				}, false);
	}
}
