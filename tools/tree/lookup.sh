#!/bin/sh
# Look up against Go to definition (LookUpOracle): at every name of the
# files of the examples' programs, whether the declaration Look up shows
# is the place Go to definition goes to. Needs the Android SDK in
# ANDROID_HOME and a JDK 17. Prints the totals with examples.
set -e
cd "$(dirname "$0")/../.."
./gradlew -q :app:compileDebugUnitTestJavaWithJavac
cd app
jar() {
	find "$HOME/.gradle/caches/modules-2" -name "$1" | head -1
}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
build=build/intermediates
java -cp "$build/javac/debug/compileDebugJavaWithJavac/classes:\
$build/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes:\
src/test/resources:$(jar 'junit-4.13*.jar'):$(jar 'hamcrest-core-1.3.jar'):\
$(jar 'json-2018*.jar'):$(ls -d "$sdk"/platforms/android-*/android.jar | tail -1):\
$build/compile_and_runtime_r_class_jar/debug/processDebugResources/R.jar" \
	de.markusfisch.android.shadereditor.project.LookUpOracle "$@"
