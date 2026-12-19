#!/bin/sh
# Plain-JVM tests for the pure-Java classes (no android.* imports). VERBOSE=1 prints every PASS.
set -e
cd "$(dirname "$0")/.."
SRC=app/src/main/java/com/pemudajawa/paintkids
rm -rf build/test && mkdir -p build/test
javac -encoding UTF-8 -d build/test $SRC/Synth.java $SRC/Ink.java $SRC/Stamps.java $SRC/HoldClear.java $SRC/Layout.java test/PaintKidsTest.java
java -cp build/test PaintKidsTest
