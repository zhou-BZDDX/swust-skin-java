#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
HOST_JAR="../../target/swust-skin.jar"
if [ ! -f "$HOST_JAR" ]; then
  echo "未找到 target/swust-skin.jar，请先构建宿主：mvn -DskipTests package" >&2
  exit 1
fi
OUT="../../plugins/material"
mkdir -p "$OUT"
rm -rf "$OUT/cn" "$OUT/assets"
javac --release 21 -encoding UTF-8 -cp "$HOST_JAR" -d "$OUT" $(find src -name '*.java')
cp plugin.json "$OUT/plugin.json"
cp client.mjs "$OUT/client.mjs"
cp -r assets "$OUT/assets"
rm -f material.jar
(cd "$OUT" && jar --create --file "$OLDPWD/material.jar" plugin.json client.mjs assets cn)
echo "已构建插件：plugins/material 与 plugin-src/material/material.jar"
