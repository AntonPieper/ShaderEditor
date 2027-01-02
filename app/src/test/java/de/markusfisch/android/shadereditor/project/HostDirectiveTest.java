package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Command;
import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Input;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.Target;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;

public class HostDirectiveTest {
	private static final SourceLocation AT = new SourceLocation(
			path("shaders/main.frag"), 3, null);

	@Test
	public void parsesInputWithoutOptions() {
		Input input = input("\"assets/noise.png\"");
		assertEquals(path("shaders/assets/noise.png"), input.source());
		assertEquals(path("shaders/main.frag"), input.file());
		assertEquals(3, input.line());
		assertNull(input.uniform());
		assertNull(input.texture());
		assertNull(input.frame());
		assertNull(input.min());
		assertNull(input.mag());
		assertNull(input.mipmap());
		assertNull(input.wrapS());
		assertNull(input.wrapT());
	}

	@Test
	public void parsesFrameValues() {
		assertEquals(Frame.CURRENT, input("\"pass.glsl\" frame=current").frame());
		assertEquals(Frame.PREVIOUS,
				input("\"pass.glsl\" frame=previous").frame());
	}

	@Test
	public void parsesTheNameOfAnOutVariable() {
		assertEquals("ink", input("\"pass.glsl\" output=ink").output());
		assertNull(input("\"pass.glsl\"").output());
		assertEquals(1, parse("se input \"pass.glsl\" output=2x")
				.diagnostics().size());
		assertEquals(1, parse("se pass output=ink").diagnostics().size());
	}

	@Test
	public void parsesFilterValues() {
		Input nearest = input("\"a.png\" filter=nearest");
		assertEquals(Filter.NEAREST, nearest.min());
		assertEquals(Filter.NEAREST, nearest.mag());
		assertEquals(Filter.LINEAR, input("\"a.png\" filter=linear").mag());
	}

	@Test
	public void parsesMinAndMagSeparately() {
		Input input = input("\"a.png\" min=linear mag=nearest");
		assertEquals(Filter.LINEAR, input.min());
		assertEquals(Filter.NEAREST, input.mag());
		Input onlyMag = input("\"a.png\" mag=linear");
		assertNull(onlyMag.min());
		assertEquals(Filter.LINEAR, onlyMag.mag());
	}

	@Test
	public void parsesMipmapValues() {
		assertEquals(Mipmap.NONE, input("\"a.png\" mipmap=none").mipmap());
		assertEquals(Mipmap.NEAREST,
				input("\"a.jpg\" mipmap=nearest").mipmap());
		assertEquals(Mipmap.LINEAR,
				input("\"a.JPEG\" mipmap=linear").mipmap());
	}

	@Test
	public void parsesWrapWithOneOrTwoValues() {
		Input one = input("\"a.png\" wrap=repeat");
		assertEquals(Wrap.REPEAT, one.wrapS());
		assertEquals(Wrap.REPEAT, one.wrapT());
		Input two = input("\"a.png\" wrap=clamp,mirror");
		assertEquals(Wrap.CLAMP, two.wrapS());
		assertEquals(Wrap.MIRROR, two.wrapT());
	}

	@Test
	public void parsesSourcelessInputAndPathWithSpaces() {
		assertNull(input("filter=linear").source());
		assertEquals(path("my assets/a b.png"),
				input("\"../my assets/a b.png\"").source());
	}

	// A word without quotes is what the engine makes; in quotes it is a file.
	@Test
	public void parsesTheMicrophoneWordAndItsSampling() {
		// The name alone does this much.
		assertEquals(HostDirective.Form.SHADERTOY,
				input("microphoneSamples form=shadertoy").form());
		assertEquals(HostDirective.Form.SHADERTOY,
				input("playbackSamples form=shadertoy filter=linear").form());
		assertNull(input("microphoneSamples filter=linear").form());
		assertError("form= only applies to samples",
				"se input \"a.png\" form=shadertoy");
		assertError("form= only applies to samples",
				"se input self form=shadertoy");
		assertError("shadertoy", "se input microphoneSamples form=toy");
		assertError("needs no line", "se input microphoneSamples");
		Input sampled = input("microphoneSamples filter=linear wrap=repeat");
		assertEquals("microphoneSamples", sampled.word());
		assertEquals(Filter.LINEAR, sampled.min());
		assertEquals(Wrap.REPEAT, sampled.wrapT());
		Input file = input("\"microphone\"");
		assertNull(file.word());
		assertEquals(path("shaders/microphone"), file.source());
	}

	@Test
	public void theMicrophoneRefusesWhatHasNoMeaningForItAndNamesTheFix() {
		assertError("frame= does not apply to the microphoneSamples",
				"se input microphoneSamples frame=previous");
		assertError("mipmap= does not apply to the microphoneSamples",
				"se input microphoneSamples mipmap=linear");
		// Whatever the value: not the error of any input.
		assertError("frame= does not apply to the microphoneSamples",
				"se input microphoneSamples frame=1");
		assertError("mipmap= does not apply to the microphoneSamples",
				"se input microphoneSamples mipmap=true");
		assertEquals("soundSamples", input("soundSamples filter=linear").word());
		assertError("frame= does not apply to the soundSamples",
				"se input soundSamples frame=previous");
		assertError("Unknown source mic", "se input mic filter=linear");
		assertError("write a file in quotes", "se input noise");
	}

	@Test
	public void parsesEveryTargetProperty() {
		Target scaled = target("scale=0.5 present=linear");
		assertEquals(0.5, scaled.scale().x(), 0);
		assertNull(scaled.width());
		assertEquals(Filter.LINEAR, scaled.present());
		Target sized = target("size=320x200 present=nearest");
		assertNull(sized.scale());
		assertEquals(320, (int) sized.width());
		assertEquals(200, (int) sized.height());
		assertEquals(0.25, target("scale=.25").scale().x(), 0);
		assertEquals(1.0, target("scale=1").scale().x(), 0);
		var output = parse("se output format=rgba16f initial=\"start.png\"")
				.output();
		assertEquals(Format.RGBA16F, output.format());
		assertEquals(path("shaders/start.png"), output.initial());
	}

	@Test
	public void parsesWhichWayUp() {
		assertEquals(HostDirective.Orientation.PORTRAIT,
				target("orientation=portrait").orientation());
		assertEquals(HostDirective.Orientation.LANDSCAPE,
				target("size=64x64 orientation=landscape").orientation());
		assertNull(target("scale=1").orientation());
		for (String wrong : new String[]{"sideways", "Portrait", ""}) {
			assertError("orientation", "se pass orientation=" + wrong);
		}
	}

	@Test
	public void recognizesOnlyTheSeNamespace() {
		assertTrue(HostDirective.isHostPragma("se input \"a.png\""));
		assertTrue(HostDirective.isHostPragma("se"));
		assertFalse(HostDirective.isHostPragma("sequence"));
		assertFalse(HostDirective.isHostPragma("seinput"));
		assertNull(HostDirective.checkSpelling("sequence", AT));
		assertNull(HostDirective.checkSpelling("se_inputs", AT));
	}

	@Test
	public void rejectsMisspelledNamespace() {
		for (String command : List.of("input", "pass")) {
			for (String separator : List.of(".", "::", "_")) {
				ProjectDiagnostic error = HostDirective.checkSpelling(
						"se" + separator + command + " x", AT);
				assertTrue(error.message().contains("#pragma se " + command));
				assertEquals(3, error.line());
			}
		}
	}

	@Test
	public void rejectsUnknownCommands() {
		assertError("Unknown command se bind", "se bind tex");
		assertError("Unknown command se sampler", "se sampler tex");
		assertError("needs a command", "se");
		assertNull(parse("se bind tex").command());
	}

	@Test
	public void rejectsUnknownAndRepeatedKeys() {
		assertError("Unknown key 'name'", "se pass name=foo scale=1");
		assertError("Unknown key 'uniform'", "se input \"a.png\" uniform=tex");
		assertError("Unknown key 'Filter'", "se input \"a.png\" Filter=linear");
		assertError("Repeated key wrap",
				"se input \"a.png\" wrap=clamp wrap=repeat");
		assertError("Repeated key scale", "se pass scale=1 scale=1");
	}

	@Test
	public void rejectsMalformedValues() {
		assertError("filter=nearest|linear", "se input \"a.png\" filter=cubic");
		assertError("Invalid wrap", "se input \"a.png\" wrap=clamp,");
		assertError("Invalid wrap", "se input \"a.png\" wrap=clamp,clamp,clamp");
		assertError("format=r8|rg8|rgba8|r16f|rg16f|rgba16f|r32f|rg32f|rgba32f", "se output format=rgb8");
		assertError("Invalid scale", "se pass scale=1e-1");
		assertError("Invalid size", "se pass size=12");
		assertError("double quotes", "se output initial=start.png");
		assertError("closing quote", "se input \"a.png");
	}

	@Test
	public void rejectsTrailingTokens() {
		assertError("Unexpected 'extra'",
				"se input \"a.png\" filter=linear extra");
		assertError("before any option", "se input filter=linear \"a.png\"");
		assertError("Unexpected 'assets/a.png'", "se input assets/a.png");
	}

	@Test
	public void rejectsFilterWithMinOrMag() {
		assertError("filter sets min and mag",
				"se input \"a.png\" filter=linear min=nearest");
		assertError("filter sets min and mag",
				"se input \"a.png\" mag=nearest filter=linear");
	}

	@Test
	public void rejectsBareInput() {
		assertError("needs a path or an option", "se input");
	}

	@Test
	public void rejectsInvalidTargetSizes() {
		assertError("cannot be combined", "se pass scale=0.5 size=2x2");
		assertError("greater than 0", "se pass scale=0");
		assertError("at most 1", "se pass scale=1.5");
		assertError("positive", "se pass size=0x10");
		assertError("too large", "se pass size=99999999999x1");
		assertError("at least one property", "se pass");
	}

	@Test
	public void readsHowOftenAPassIsDrawn() {
		assertEquals(Integer.valueOf(1), target("fps=1").fps());
		assertEquals(Integer.valueOf(240), target("scale=0.5 fps=240").fps());
		assertNull(target("scale=0.5").fps());
		assertError("at least 1 and at most 240", "se pass fps=0");
		assertError("at least 1 and at most 240", "se pass fps=241");
		assertError("at most 240", "se pass fps=99999999999");
		for (String value : new String[]{"", "-1", "29.97", "30fps", "1e1"}) {
			assertError("write a whole number such as fps=30",
					"se pass fps=" + value);
		}
	}

	@Test
	public void readsHowManyTimesAPassRuns() {
		assertEquals(Integer.valueOf(1), target("steps=1").steps());
		assertEquals(Integer.valueOf(16), target("levels=16").levels());
		assertNull(target("levels=2").order());
		assertEquals(HostDirective.Order.UP,
				target("order=up levels=2 steps=3").order());
		assertError("at least 1 and at most 16", "se pass levels=0");
		assertError("at least 1 and at most 16", "se pass levels=17");
		assertError("write a whole number such as levels=7",
				"se pass levels=all");
		assertError("Invalid order=back, use order=down|up",
				"se pass levels=3 order=back");
		assertError("order= says how levels= are drawn, write both",
				"se pass order=up");
		assertEquals(Integer.valueOf(64), target("fps=5 steps=64").steps());
		assertNull(target("scale=0.5").steps());
		assertError("at least 1 and at most 64", "se pass steps=0");
		assertError("at least 1 and at most 64", "se pass steps=65");
		assertError("at most 64", "se pass steps=99999999999");
		for (String value : new String[]{"", "-1", "2.5", "8x", "1e1"}) {
			assertError("write a whole number such as steps=8",
					"se pass steps=" + value);
		}
	}

	@Test
	public void rejectsFrameOnAnEngineSampler() {
		assertError("frame= needs the pass it is of",
				"se input frame=current");
	}

	// What a file is, is not read out of its name: whether an option
	// fits is told once the file is read.
	@Test
	public void acceptsAnyFileNameAndLeavesItsOptionsToTheBuild() {
		assertEquals(List.of(), parse("se input \"a.gif\"").diagnostics());
		assertEquals(List.of(), parse("se output initial=\"a.txt\"")
				.diagnostics());
		assertEquals(List.of(), parse("se input \"a.png\" frame=previous")
				.diagnostics());
		assertEquals(List.of(), parse("se input \"pass.frag\" mipmap=linear")
				.diagnostics());
	}

	@Test
	public void rejectsPathOutsideRoot() {
		assertEquals(1, parse("se input \"../../a.png\"").diagnostics().size());
	}

	private static Input input(String arguments) {
		HostDirective directive = parse("se input " + arguments);
		assertEquals(List.of(), directive.diagnostics());
		assertEquals(Command.INPUT, directive.command());
		return directive.input();
	}

	private static Target target(String arguments) {
		HostDirective directive = parse("se pass " + arguments);
		assertEquals(List.of(), directive.diagnostics());
		assertEquals(Command.PASS, directive.command());
		return directive.target();
	}

	private static void assertError(String expected, String text) {
		HostDirective directive = parse(text);
		assertEquals(directive.diagnostics().toString(), 1,
				directive.diagnostics().size());
		ProjectDiagnostic error = directive.diagnostics().get(0);
		assertEquals(ProjectDiagnostic.Severity.ERROR, error.severity());
		assertTrue(error.message(), error.message().contains(expected));
		assertEquals(path("shaders/main.frag"), error.file());
		assertEquals(3, error.line());
		assertNull(directive.target());
	}

	private static HostDirective parse(String text) {
		return HostDirective.parse(" " + text, AT);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
