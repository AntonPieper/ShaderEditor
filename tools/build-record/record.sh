#!/bin/sh
# Writes what the build makes, one line per build, "name sha", as
# BuildRecordTest compares it. With no arguments it writes the record of
# the repository's texts, app/src/test/resources/build-record/record.txt.
#
#   tools/build-record/record.sh OUT FILE|@LIST...
#
# writes the record of shader files instead (@LIST: a file of paths, one
# per line) to OUT. DEFINE=NAME defines NAME in each of them (the libretro
# corpus: DEFINE=FRAGMENT). DUMP=dir also writes every output in full
# under dir, to diff two runs. Needs the Android SDK in ANDROID_HOME and
# a JDK 17. Prints the totals.
set -e
root=$(cd "$(dirname "$0")/../.." && pwd)
app=$root/app
[ -z "$DUMP" ] || mkdir -p "$DUMP"
(cd "$root" && ./gradlew -q :app:compileDebugUnitTestJavaWithJavac)
# The repository's texts are found from app; files given, from here.
[ $# -gt 0 ] || { cd "$app"; set -- src/test/resources/build-record/record.txt; }
jar() {
	find "$HOME/.gradle/caches/modules-2" -name "$1" | head -1
}
sdk=${ANDROID_HOME:-$HOME/Library/Android/sdk}
build=$app/build/intermediates
java ${DEFINE:+-Ddefine=$DEFINE} ${DUMP:+-Ddump=$DUMP} -cp "$build/javac/debug/compileDebugJavaWithJavac/classes:\
$build/javac/debugUnitTest/compileDebugUnitTestJavaWithJavac/classes:\
$app/src/test/resources:$(jar 'junit-4.13*.jar'):$(jar 'hamcrest-core-1.3.jar'):\
$(jar 'json-2018*.jar'):$(ls -d "$sdk"/platforms/android-*/android.jar | tail -1):\
$build/compile_and_runtime_r_class_jar/debug/processDebugResources/R.jar" \
	de.markusfisch.android.shadereditor.opengl.BuildRecordTest "$@"
