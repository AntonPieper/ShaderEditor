package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;

// A build of many small passes: they have no limit of their own, only the
// files of a build and the runs of a frame do.
public class ManyPassesTest {
	// main.frag reads p1.frag, which reads p2.frag, and so on to
	// p<count>.frag; each has the given target.
	@NonNull
	private static Preparation chain(int count, @NonNull String target) {
		var files = new ArrayList<String>();
		for (int i = 0; i <= count; ++i) {
			files.add(i == 0 ? "main.frag" : "p" + i + ".frag");
			files.add(lines(
					target,
					i < count ? "#pragma se input \"p" + (i + 1) + ".frag\""
							: "",
					i < count ? "uniform sampler2D before;" : "",
					"void main() {",
					"	gl_FragColor = " + (i < count
							? "texture2D(before, vec2(.5));"
							: "vec4(1.0);"),
					"}"));
		}
		return prepare(files.toArray(new String[0]));
	}

	@Test
	public void sixtyPassesReadEachOtherInOrder() {
		var engine = new FakeEngine(chain(59, ""), 3);
		engine.resize(8, 4);
		engine.draw(0);

		assertEquals(List.of(), engine.diagnostics);
		assertEquals(60, engine.runtime.running().rows().size());
		// Each draws once and reads what the one before it drew.
		for (int i = 0; i < 59; ++i) {
			var reader = i == 0 ? "main.frag" : "p" + i + ".frag";
			var producer = engine.draws("p" + (i + 1) + ".frag");
			assertEquals(1, producer.size());
			assertEquals(producer.get(0).target(), (int) engine.draws(reader)
					.get(0).units().get(engine.unit(reader, "before")));
		}
	}

	// The deepest graph the files of a build allow.
	@Test
	public void aChainAsLongAsTheFilesAllowBuilds() {
		assertEquals(255, chain(254, "").plan().passes().size());
	}

	@Test
	public void moreRunsThanAFrameDrawsSaysSo() {
		var preparation = chain(59, "#pragma se target steps=5");

		assertNull(preparation.plan());
		assertTrue(preparation.diagnostics().toString(), preparation
				.diagnostics().get(0).message().contains(
						"would run more than 256 times a frame"));
	}

	@Test
	public void moreFilesThanABuildReadsSaysSo() {
		var preparation = chain(256, "");

		assertNull(preparation.plan());
		var first = preparation.diagnostics().get(0);
		assertEquals(path("p254.frag"), first.file());
		assertTrue(first.message(), first.message().contains(
				"reads more than the limit of 256 files"));
	}
}
