package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;

/** The number the examples' row says: shaders, in whatever folders. */
public class ExampleCountTest {
	@Test
	public void theExamplesInTheirSixFoldersAreCounted() {
		File assets = ExamplesTest.folder().getParentFile();
		AssetProjectFiles examples = new AssetProjectFiles(
				new AssetProjectFiles.Assets() {
					@Override
					public InputStream open(String path) throws IOException {
						return new FileInputStream(new File(assets, path));
					}

					@Override
					public String[] list(String path) {
						String[] names = new File(assets, path).list();
						return names != null ? names : new String[0];
					}
				}, "examples");
		assertEquals(ExamplesTest.shaders().size(),
				StorageRoot.shaders(examples, null));
		assertEquals(32, StorageRoot.shaders(examples, null));
	}
}
