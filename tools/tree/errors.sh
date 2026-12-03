#!/bin/sh
# Asks Mesa's offline compiler where broken texts fail and compares that
# with where the syntax tree places the error (ErrorOracle): the texts
# are the recorded cases of MeaningOracle that Mesa compiles, broken as
# the study of the tree broke them, and each without one ';' at a time
# for the semicolon fix. Needs glsl_compiler (brew install mesa), the
# Android SDK in ANDROID_HOME and a JDK 17. Prints the counts.
#
# Further arguments are files or folders of shaders to break as well;
# DEFINE=NAME defines NAME in each (libretro: FRAGMENT).
set -e
cd "$(dirname "$0")/../.."
./gradlew -q :app:compileDebugUnitTestJavaWithJavac
cd app
jar() {
	find "$HOME/.gradle/caches/modules-2" -name "$1" | head -1
}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
build=build/intermediates
java ${DEFINE:+-Ddefine=$DEFINE} -cp "$build/javac/debug/compileDebugJavaWithJavac/classes:\
$build/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes:\
src/test/resources:$(jar 'junit-4.13*.jar'):$(jar 'hamcrest-core-1.3.jar'):\
$(jar 'json-2018*.jar'):$(ls -d "$sdk"/platforms/android-*/android.jar | tail -1):\
$build/compile_and_runtime_r_class_jar/debug/processDebugResources/R.jar" \
	de.markusfisch.android.shadereditor.tree.ErrorOracle "$@"
