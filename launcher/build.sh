#!/usr/bin/env bash
# Builds OpenAugi-Launcher.exe and OpenAugi-Setup.exe (.NET Framework 4.8, WinForms) with Mono's Roslyn compiler.
# The setup embeds the launcher, so both always ship from the same sources. Output: launcher/dist/.
set -euo pipefail
cd "$(dirname "$0")"

REF="${NETFX_REFERENCE_DIR:-/usr/lib/mono/4.8-api}"
CSC="${CSC:-csc}"
OUT=dist
mkdir -p "$OUT"

refs=()
for assembly in mscorlib System System.Core System.Drawing System.Windows.Forms System.Net.Http \
    System.Web.Extensions System.IO.Compression System.IO.Compression.FileSystem; do
  refs+=("-r:$REF/$assembly.dll")
done

common=(-nologo -noconfig -nostdlib -deterministic -optimize+ -langversion:7.3 -codepage:65001 -warnaserror+
  -target:winexe -platform:anycpu -win32manifest:app.manifest -win32icon:assets/openaugi.ico
  "-resource:assets/logo-64.png,OpenAugi.logo.png" "-pathmap:$PWD=launcher" "${refs[@]}")

"$CSC" "${common[@]}" -out:"$OUT/OpenAugi-Launcher.exe" src/Shared/*.cs src/Launcher/*.cs
"$CSC" "${common[@]}" "-resource:$OUT/OpenAugi-Launcher.exe,OpenAugi.Launcher.exe" \
  -out:"$OUT/OpenAugi-Setup.exe" src/Shared/*.cs src/Setup/*.cs

sha256sum "$OUT/OpenAugi-Launcher.exe" "$OUT/OpenAugi-Setup.exe"
