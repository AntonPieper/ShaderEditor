#!/bin/sh
# Asks Mesa's offline compiler whether the syntax tree is right about
# where GLSL needs a constant (tuning): numbers of the cases of
# MeaningOracle and of the files or folders given, each replaced by a
# uniform. Needs glsl_compiler (brew install mesa), the Android SDK in
# ANDROID_HOME and a JDK 17. Prints examples where the two differ and
# the totals.
#
# DEFINE=NAME defines NAME in each file given (libretro: FRAGMENT);
# SAMPLE=n judges n numbers (3,000).
set -e
cd "$(dirname "$0")/../.."
./gradlew -q :app:compileDebugUnitTestJavaWithJavac
cd app
jar() {
	find "$HOME/.gradle/caches/modules-2" -name "$1" | head -1
}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
build=build/intermediates
java ${DEFINE:+-Ddefine=$DEFINE} ${SAMPLE:+-Dsample=$SAMPLE} -cp "$build/javac/debug/compileDebugJavaWithJavac/classes:\
$build/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes:\
src/test/resources:$(jar 'junit-4.13*.jar'):$(jar 'hamcrest-core-1.3.jar'):\
$(jar 'json-2018*.jar'):$(ls -d "$sdk"/platforms/android-*/android.jar | tail -1):\
$build/compile_and_runtime_r_class_jar/debug/processDebugResources/R.jar" \
	de.markusfisch.android.shadereditor.tree.ConstantOracle "$@"
