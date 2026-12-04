#!/bin/sh
# Word completion against the text (CompletionOracle): at uses of names
# in the cases of MeaningOracle and in the files or folders given, cut
# to two letters, whether the name is offered, and which names the
# reader before the tree offered there that the tree does not. Needs
# the Android SDK in ANDROID_HOME and a JDK 17. Prints the totals with
# examples.
#
# DEFINE=NAME defines NAME in each file given (libretro: FRAGMENT).
set -e
cd "$(dirname "$0")/../.."
./gradlew -q :app:compileDebugUnitTestJavaWithJavac
cd app
jar() {
	find "$HOME/.gradle/caches/modules-2" -name "$1" | head -1
}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
build=build/intermediates
java ${DEFINE:+-Ddefine=$DEFINE} ${PLACES:+-Dplaces=1} -cp "$build/javac/debug/compileDebugJavaWithJavac/classes:\
$build/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes:\
src/test/resources:$(jar 'junit-4.13*.jar'):$(jar 'hamcrest-core-1.3.jar'):\
$(jar 'json-2018*.jar'):$(ls -d "$sdk"/platforms/android-*/android.jar | tail -1):\
$build/compile_and_runtime_r_class_jar/debug/processDebugResources/R.jar" \
	de.markusfisch.android.shadereditor.tree.CompletionOracle "$@"
