package de.markusfisch.android.shadereditor.opengl;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// Small states for tests of what keeps them, each told by its number.
public final class States {
	private States() {
	}

	public static ShaderState of(int number) {
		return new ShaderState(null, null, List.of(new ShaderState.Past(
				ProjectPath.of("."), new RenderPlan.Size(1, 1),
				List.of(Format.R8), 1, new byte[][]{{(byte) number}}, null)),
				Map.of(), new EngineInputs.Clock(0f, 1, 0, 0f, 1f, 0f, 0f, 0),
				0, null);
	}

	// What it is written as, to compare.
	public static String bytes(int number) throws Exception {
		return bytes(of(number));
	}

	public static String bytes(ShaderState state) throws Exception {
		var out = new ByteArrayOutputStream();
		ShaderStateFile.write(state, "", out);
		return Arrays.toString(ShaderStateFile.read(new ByteArrayInputStream(
				out.toByteArray())).pasts().get(0).completed()[0]);
	}
}
