package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Set;

import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

public class ImageSheetsTest {
	private static final String KEY = "folder";
	private static final Item.Place IMAGE =
			Item.Place.file(KEY, "photo.png");
	private static final Item.Place MINE = Item.Place.file(KEY, "mine.frag");
	private static final Item.Place OTHER = Item.Place.file(KEY, "b.frag");

	// "mine.frag, which runs, uses this file." under the title and
	// "mine.frag reads this picture already." in the box say one thing.
	@Test
	public void theBoxAndTheTitleSayItOnceForTheSameFile() {
		assertFalse(ImageSheets.namesRunning(MINE, Set.of(IMAGE), IMAGE,
				InsertTexture.Offer.READS_ALREADY, target("mine.frag")));
	}

	@Test
	public void theTitleSaysItWhenTheBoxSaysSomethingElse() {
		assertTrue(ImageSheets.namesRunning(MINE, Set.of(IMAGE), IMAGE,
				InsertTexture.Offer.OFFERED, target("mine.frag")));
		assertTrue(ImageSheets.namesRunning(MINE, Set.of(IMAGE), IMAGE,
				InsertTexture.Offer.NO_SHADER_HERE, null));
	}

	// Another file is edited than the one that runs: two files, two facts.
	@Test
	public void bothStandWhenTheyNameDifferentFiles() {
		assertTrue(ImageSheets.namesRunning(MINE, Set.of(IMAGE), IMAGE,
				InsertTexture.Offer.READS_ALREADY, target("b.frag")));
	}

	@Test
	public void nothingIsSaidOfAShaderThatDoesNotUseIt() {
		assertFalse(ImageSheets.namesRunning(MINE, Set.of(), IMAGE,
				InsertTexture.Offer.OFFERED, target("mine.frag")));
		assertFalse(ImageSheets.namesRunning(null, Set.of(IMAGE), IMAGE,
				InsertTexture.Offer.OFFERED, target("mine.frag")));
		assertFalse(ImageSheets.namesRunning(OTHER, Set.of(), IMAGE,
				InsertTexture.Offer.OFFERED, target("mine.frag")));
	}

	@Test
	public void theRunningFileItselfIsNamed() {
		assertTrue(ImageSheets.namesRunning(MINE, Set.of(), MINE,
				InsertTexture.Offer.OFFERED, target("mine.frag")));
	}

	private static InsertTexture.Target target(String name) {
		return new InsertTexture.Target(ProjectPath.parse(name).value(),
				Text.of(""),
				ShaderLanguage.GLSL, true, false);
	}
}
