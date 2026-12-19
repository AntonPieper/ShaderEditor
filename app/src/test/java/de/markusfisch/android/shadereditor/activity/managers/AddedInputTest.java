package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import de.markusfisch.android.shadereditor.project.ProjectPath;

public class AddedInputTest {
	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static AddedInput blur() {
		return new AddedInput(path("blur.frag"), () -> {
		});
	}

	@Test
	public void addsWhereTheAskedFileIsShown() {
		assertEquals(AddedInput.Step.ADD, blur().at(path("blur.frag")));
	}

	@Test
	public void showsTheAskedFileWhenAnotherIsShown() {
		assertEquals(AddedInput.Step.OPEN, blur().at(path("main.frag")));
	}

	@Test
	public void waitsWhileNothingIsShown() {
		AddedInput input = blur();
		assertEquals(AddedInput.Step.HOLD, input.at(null));
		assertEquals(AddedInput.Step.HOLD, input.at(null));
		// The restored file comes back first, then the asked one.
		assertEquals(AddedInput.Step.OPEN, input.at(path("main.frag")));
		assertEquals(AddedInput.Step.ADD, input.at(path("blur.frag")));
	}

	@Test
	public void givesUpWhenTheAskedFileDoesNotComeAfterItWasAskedFor() {
		AddedInput input = blur();
		assertEquals(AddedInput.Step.OPEN, input.at(path("main.frag")));
		assertEquals(AddedInput.Step.DROP, input.at(path("main.frag")));
	}

	@Test
	public void aFileOfAnotherFolderIsAnotherFile() {
		AddedInput input = new AddedInput(path("a/blur.frag"), () -> {
		});
		assertEquals(AddedInput.Step.OPEN, input.at(path("b/blur.frag")));
	}
}
