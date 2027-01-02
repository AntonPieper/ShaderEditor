#!/bin/sh
# Damages the repository's shaders in one place at a time and counts how
# often the hint under the first error is right, silent or wrong, with
# Mesa's offline compiler as the driver (HintOracle). Needs glsl_compiler
# (brew install mesa), the Android SDK in ANDROID_HOME and a JDK 17.
#
# Further arguments are folders of projects to damage as well; EACH=n
# takes n places of a kind per text, SHOW=n shows n cases of a kind.
set -e
cd "$(dirname "$0")/../.."
./gradlew -q :app:compileDebugUnitTestJavaWithJavac
cd app
jar() {
	find "$HOME/.gradle/caches/modules-2" -name "$1" | head -1
}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
build=build/intermediates
java -Deach=${EACH:-60} -Dshow=${SHOW:-12} -cp "$build/javac/debug/compileDebugJavaWithJavac/classes:\
$build/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes:\
src/test/resources:$(jar 'junit-4.13*.jar'):$(jar 'hamcrest-core-1.3.jar'):\
$(jar 'json-2018*.jar'):$(jar 'annotation-jvm-*.jar'):$(ls -d "$sdk"/platforms/android-*/android.jar | tail -1):\
$build/compile_and_runtime_r_class_jar/debug/processDebugResources/R.jar" \
	de.markusfisch.android.shadereditor.widget.HintOracle "$@"
