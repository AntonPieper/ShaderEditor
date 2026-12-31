package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.ProjectPath;

public class AddedInputTest {
	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static AddedInput blur() {
		return new AddedInput("a", path("blur.frag"), () -> {
		});
	}

	@Test
	public void addsWhereTheAskedFileIsShown() {
		assertEquals(AddedInput.Step.ADD, blur().at("a", path("blur.frag")));
	}

	@Test
	public void showsTheAskedFileWhenAnotherIsShown() {
		assertEquals(AddedInput.Step.OPEN, blur().at("a", path("main.frag")));
	}

	@Test
	public void waitsWhileNothingIsShown() {
		AddedInput input = blur();
		assertEquals(AddedInput.Step.HOLD, input.at("a", null));
		assertEquals(AddedInput.Step.HOLD, input.at("a", null));
		// The restored file comes back first, then the asked one.
		assertEquals(AddedInput.Step.OPEN, input.at("a", path("main.frag")));
		assertEquals(AddedInput.Step.ADD, input.at("a", path("blur.frag")));
	}

	@Test
	public void givesUpWhenTheAskedFileDoesNotComeAfterItWasAskedFor() {
		AddedInput input = blur();
		assertEquals(AddedInput.Step.OPEN, input.at("a", path("main.frag")));
		assertEquals(AddedInput.Step.DROP, input.at("a", path("main.frag")));
	}

	@Test
	public void aFileOfAnotherFolderIsAnotherFile() {
		AddedInput input = new AddedInput("a", path("a/blur.frag"), () -> {
		});
		assertEquals(AddedInput.Step.OPEN, input.at("a", path("b/blur.frag")));
	}

	@Test
	public void theSamePathInAnotherFolderIsAnotherFile() {
		AddedInput input = blur();
		assertEquals(AddedInput.Step.OPEN, input.at("b", path("blur.frag")));
		assertEquals(AddedInput.Step.DROP, input.at("b", path("blur.frag")));
		assertEquals(AddedInput.Step.ADD, blur().at("a", path("blur.frag")));
		assertEquals(AddedInput.Step.ADD, new AddedInput(null,
				path("blur.frag"), () -> {
				}).at("b", path("blur.frag")));
	}
}
