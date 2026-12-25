package de.markusfisch.android.shadereditor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Android 6 and before read the pairs that follow the first of a moveTo as
// further moves, not as lines, so that half of a sign is not drawn.
public class VectorPathsTest {
	private static final Pattern MOVE =
			Pattern.compile("[Mm]([^A-DF-Za-df-z\"]*)");
	private static final Pattern NUMBER = Pattern.compile(
			"[-+]?(?:\\d*\\.\\d+|\\d+\\.?)(?:[eE][-+]?\\d+)?");
	private static final Pattern START = Pattern.compile(
			"pathData=\"[Mm][-+.\\d]+?[\\s,]*-");
	private static final Pattern PATH = Pattern.compile("pathData=\"([^\"]*)\"");

	@Test
	public void everyLineAfterAMoveIsWritten() throws IOException {
		List<String> faults = new ArrayList<>();
		int paths = 0;
		for (File folder : new File("src/main/res").listFiles()) {
			if (!folder.getName().startsWith("drawable") &&
					!folder.getName().startsWith("mipmap")) {
				continue;
			}
			for (File file : folder.listFiles((dir, name) ->
					name.endsWith(".xml"))) {
				Matcher path = PATH.matcher(new String(Files.readAllBytes(
						file.toPath()), StandardCharsets.UTF_8));
				while (path.find()) {
					++paths;
					Matcher move = MOVE.matcher(path.group(1));
					while (move.find()) {
						Matcher number = NUMBER.matcher(move.group(1));
						int count = 0;
						while (number.find()) {
							++count;
						}
						if (count > 2) {
							faults.add(file.getName() + ": " + move.group());
						}
					}
				}
			}
		}
		assertTrue(paths > 0);
		assertEquals("", String.join("\n", faults));
	}

	// Material's signs lie above the zero line and need a group that moves
	// them into sight; without it nothing of them is drawn.
	@Test
	public void noSignStartsAboveItsPicture() throws IOException {
		List<String> faults = new ArrayList<>();
		for (File file : new File("src/main/res/drawable").listFiles(
				(dir, name) -> name.startsWith("ic_"))) {
			String xml = new String(Files.readAllBytes(file.toPath()),
					StandardCharsets.UTF_8);
			if (START.matcher(xml).find() && !xml.contains("translateY")) {
				faults.add(file.getName());
			}
		}
		assertEquals("", String.join("\n", faults));
	}
}
