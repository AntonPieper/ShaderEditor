package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

public class ErrorAdapterTest {
	// A row is more than its error: the same error whose fix became
	// known is the same item with other content, drawn again in place.
	@Test
	public void equalErrorsWithOtherFixesAreTheSameItemWithOtherContent() {
		ProjectDiagnostic error = ProjectDiagnostic.error("syntax error");
		ErrorAdapter.Row bare = new ErrorAdapter.Row(error, List.of());
		ErrorAdapter.Row mendable = new ErrorAdapter.Row(error,
				List.of("Insert ';'"));
		assertTrue(ErrorAdapter.DIFF_CALLBACK.areItemsTheSame(bare, mendable));
		assertFalse(ErrorAdapter.DIFF_CALLBACK.areContentsTheSame(bare,
				mendable));
		assertNotNull(ErrorAdapter.DIFF_CALLBACK.getChangePayload(bare,
				mendable));
		assertTrue(ErrorAdapter.DIFF_CALLBACK.areContentsTheSame(mendable,
				new ErrorAdapter.Row(error, List.of("Insert ';'"))));
	}
}
