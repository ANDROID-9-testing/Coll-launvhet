#!/usr/bin/env bash
# Builds sunshine-mcef-1.12.2-<version>.jar for Minecraft 1.12.2 Forge.
#
# The sources deliberately reference only Forge, LWJGL2 and Java 8 APIs
# (no net.minecraft classes), so the jar needs no SRG reobfuscation step
# and can be compiled directly with javac --release 8. That keeps the
# build fast and reproducible in CI, unlike a full ForgeGradle 2.3
# decompile workspace.
set -euo pipefail
cd "$(dirname "$0")"

VERSION="${VERSION:-1.0.0}"
FORGE_VERSION="1.12.2-14.23.5.2860"
LWJGL_VERSION="2.9.4-nightly-20150209"

DEPS="build/deps"
CLASSES="build/classes"
LIBS="build/libs"
mkdir -p "$DEPS" "$CLASSES" "$LIBS"
rm -rf "$CLASSES"
mkdir -p "$CLASSES"

FORGE_JAR="$DEPS/forge-$FORGE_VERSION-universal.jar"
LWJGL_JAR="$DEPS/lwjgl-$LWJGL_VERSION.jar"
LWJGL_UTIL_JAR="$DEPS/lwjgl_util-$LWJGL_VERSION.jar"

if [ ! -f "$FORGE_JAR" ]; then
  curl -fL -o "$FORGE_JAR" \
    "https://maven.minecraftforge.net/net/minecraftforge/forge/$FORGE_VERSION/forge-$FORGE_VERSION-universal.jar"
fi
if [ ! -f "$LWJGL_JAR" ]; then
  curl -fL -o "$LWJGL_JAR" \
    "https://libraries.minecraft.net/org/lwjgl/lwjgl/lwjgl/$LWJGL_VERSION/lwjgl-$LWJGL_VERSION.jar"
fi
if [ ! -f "$LWJGL_UTIL_JAR" ]; then
  curl -fL -o "$LWJGL_UTIL_JAR" \
    "https://libraries.minecraft.net/org/lwjgl/lwjgl/lwjgl_util/$LWJGL_VERSION/lwjgl_util-$LWJGL_VERSION.jar"
fi

find src/main/java -name '*.java' | sort > build/sources.txt
javac --release 8 -encoding UTF-8 \
  -cp "$FORGE_JAR:$LWJGL_JAR:$LWJGL_UTIL_JAR" \
  -d "$CLASSES" @build/sources.txt

cp src/main/resources/mcmod.info "$CLASSES/mcmod.info"

OUT="$LIBS/sunshine-mcef-1.12.2-$VERSION.jar"
rm -f "$OUT"
jar --create --file "$OUT" -C "$CLASSES" .
ls -lh "$OUT"
unzip -l "$OUT" | head -40
