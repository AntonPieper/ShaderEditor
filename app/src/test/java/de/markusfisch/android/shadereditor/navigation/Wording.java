package de.markusfisch.android.shadereditor.navigation;

import java.util.Locale;
import java.util.TimeZone;

/** The words of a listing as the tests read them: each in plain English. */
public class Wording implements FolderListing.Words {
	/** Time zero, in UTC. */
	public static final Wording AT_ZERO = new Wording(0,
			TimeZone.getTimeZone("UTC"));

	private final long now;
	private final TimeZone zone;

	public Wording(long now, TimeZone zone) {
		this.now = now;
		this.zone = zone;
	}

	public long now() {
		return now;
	}

	public TimeZone zone() {
		return zone;
	}

	public Locale locale() {
		return Locale.US;
	}

	public String recent() {
		return "Recent";
	}

	public String allLink(int count) {
		return "All " + count;
	}

	public String today() {
		return "Today";
	}

	public String thisWeek() {
		return "This week";
	}

	public String lastWeek() {
		return "Last week";
	}

	public String undated() {
		return "No date";
	}

	public String in(String folder) {
		return "in " + folder;
	}

	public String datePattern() {
		return "MMM d";
	}

	public String myFolders() {
		return "My folders";
	}

	public String inNoFolder() {
		return "Not in a folder";
	}

	public String myShaders() {
		return "My shaders";
	}

	public String folders() {
		return "Folders";
	}

	public String shaders() {
		return "Shaders";
	}

	@Override
	public String explore() {
		return "Explore";
	}

	@Override
	public String holdsShaders(int count) {
		return count + " shaders";
	}

	public String library() {
		return "Library";
	}

	@Override
	public String holdsFiles(int count) {
		return count + " files";
	}

	public String holdsNothing() {
		return "Empty";
	}

	public String mainShader() {
		return "Main shader";
	}

	public String allFiles() {
		return "All files";
	}

	public String otherFiles() {
		return "Other files";
	}

	public String readmeOrders() {
		return "Orders this list";
	}

	@Override
	public String noMainShader() {
		return "No main shader";
	}

	public String showMore() {
		return "Show more";
	}

	public String shownOf() {
		return "%1$d of %2$d";
	}

	public String cannotOpen(long bytes) {
		return "Cannot be opened here";
	}

	public String runs(String entry) {
		return "Runs " + entry;
	}

	public String defaultShader() {
		return "Default shader";
	}

	public String defaultShaderLine() {
		return "Tap to run it";
	}

	public String notInFolder() {
		return "Not in this folder";
	}

	public String changed(long time) {
		return "date";
	}
}
