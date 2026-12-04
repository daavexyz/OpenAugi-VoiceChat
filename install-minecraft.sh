#!/usr/bin/env bash
set -euo pipefail

REPO="daavexyz/OpenAugi-VoiceChat"
VERSION_ID="OpenAugi-1.8.9-VoiceChat"
PROFILE_NAME="OpenAugi 1.8.9 VoiceChat"
JAR_URL="https://github.com/$REPO/releases/latest/download/OpenAugustus.jar"
JSON_URL="https://github.com/$REPO/releases/latest/download/OpenAugustus.json"

fail() {
    printf 'Fehler: %s\n' "$*" >&2
    exit 1
}

info() {
    printf '==> %s\n' "$*" >&2
}

usage() {
    cat <<'EOF'
Benutzung: install-minecraft.sh [--jar PFAD] [--json PFAD] [--mc-dir PFAD]

Installiert OpenAugi 1.8.9 VoiceChat als Version & Profil im offiziellen Minecraft Launcher (.minecraft).

Optionen:
  --jar PFAD     Lokale OpenAugustus.jar verwenden statt Download vom Release
  --json PFAD    Lokale OpenAugustus.json verwenden statt Download vom Release
  --mc-dir PFAD  .minecraft-Verzeichnis überschreiben (Standard: ~/.minecraft)
  -h, --help     Hilfe anzeigen
EOF
}

JAR_PATH=""
JSON_PATH=""
MC_DIR="${MC_DIR:-$HOME/.minecraft}"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --jar)
            [[ $# -ge 2 ]] || fail "--jar benötigt einen Pfad."
            JAR_PATH="$2"
            shift 2
            ;;
        --json)
            [[ $# -ge 2 ]] || fail "--json benötigt einen Pfad."
            JSON_PATH="$2"
            shift 2
            ;;
        --mc-dir)
            [[ $# -ge 2 ]] || fail "--mc-dir benötigt einen Pfad."
            MC_DIR="$2"
            shift 2
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            fail "Unbekannte Option: $1"
            ;;
    esac
done

command -v python3 >/dev/null 2>&1 || fail "python3 wird benötigt."
command -v curl >/dev/null 2>&1 || fail "curl wird benötigt."

java_major_version() {
    local java_bin="$1"
    local out
    out="$("$java_bin" -version 2>&1 || true)"
    if [[ "$out" =~ version\ \"1\.8\. ]]; then
        printf '8\n'
    elif [[ "$out" =~ version\ \"([0-9]+) ]]; then
        printf '%s\n' "${BASH_REMATCH[1]}"
    else
        printf '0\n'
    fi
}

find_java() {
    local target_major="$1"
    local env_override="${2:-}"
    local candidate

    if [[ -n "$env_override" ]]; then
        if [[ -x "$env_override" && ! -d "$env_override" ]]; then
            [[ "$(java_major_version "$env_override")" == "$target_major" ]] && { printf '%s\n' "$env_override"; return 0; }
        elif [[ -x "$env_override/bin/java" ]]; then
            [[ "$(java_major_version "$env_override/bin/java")" == "$target_major" ]] && { printf '%s\n' "$env_override/bin/java"; return 0; }
        fi
    fi

    for candidate in \
        "$MC_DIR/openaugi-jdk${target_major}/bin/java" \
        /usr/lib/jvm/*/bin/java \
        /usr/lib/jvm/*/jre/bin/java \
        "$(command -v java 2>/dev/null || true)"; do
        [[ -n "$candidate" && -x "$candidate" ]] || continue
        if [[ "$(java_major_version "$candidate")" == "$target_major" ]]; then
            readlink -f "$candidate"
            return 0
        fi
    done
    return 1
}

install_temurin_jdk8() {
    local target_dir="$1"
    local arch url checksum tmp_dir

    case "$(uname -m)" in
        x86_64) arch="x64" ;;
        aarch64) arch="aarch64" ;;
        *) fail "Nicht unterstützte CPU-Architektur für automatischen JDK-8-Download: $(uname -m)" ;;
    esac

    info "Lade Temurin JDK 8 nach $target_dir ..."
    tmp_dir="$(mktemp -d)"
    trap 'rm -rf -- "$tmp_dir"' RETURN

    curl -fsSL --retry 2 -o "$tmp_dir/package.json" \
        "https://api.adoptium.net/v3/assets/latest/8/hotspot?architecture=${arch}&image_type=jdk&os=linux&vendor=eclipse"

    read -r url checksum < <(python3 - "$tmp_dir/package.json" <<'PY'
import json
import re
import sys

with open(sys.argv[1]) as f:
    pkg = json.load(f)[0]["binary"]["package"]
assert pkg["link"].startswith("https://github.com/adoptium/"), pkg["link"]
assert re.fullmatch(r"[a-fA-F0-9]{64}", pkg["checksum"])
print(pkg["link"], pkg["checksum"])
PY
    )

    curl -fSL --retry 2 -o "$tmp_dir/jdk.tar.gz" "$url"
    (cd -- "$tmp_dir" && printf '%s  jdk.tar.gz\n' "$checksum" | sha256sum --check --status)
    mkdir -p "$tmp_dir/unpacked"
    tar -xzf "$tmp_dir/jdk.tar.gz" --strip-components=1 -C "$tmp_dir/unpacked"
    [[ "$(java_major_version "$tmp_dir/unpacked/bin/java")" == "8" ]] || fail "Heruntergeladenes JDK hat nicht Version 8."

    rm -rf -- "$target_dir"
    mv -- "$tmp_dir/unpacked" "$target_dir"
    rm -rf -- "$tmp_dir"
    trap - RETURN
    printf '%s\n' "$target_dir/bin/java"
}

mkdir -p "$MC_DIR/versions"
info "Minecraft-Verzeichnis: $MC_DIR"

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
TMP_JAR=""
TMP_JSON=""
cleanup_tmp() {
    if [[ -n "$TMP_JAR" && -f "$TMP_JAR" ]]; then
        rm -f -- "$TMP_JAR"
    fi
    if [[ -n "$TMP_JSON" && -f "$TMP_JSON" ]]; then
        rm -f -- "$TMP_JSON"
    fi
}
trap cleanup_tmp EXIT

if [[ -z "$JAR_PATH" ]]; then
    if [[ -f "$SCRIPT_DIR/OpenAugustus.jar" ]]; then
        JAR_PATH="$SCRIPT_DIR/OpenAugustus.jar"
        info "Verwende lokale JAR: $JAR_PATH"
    else
        TMP_JAR="$(mktemp --suffix=.jar)"
        info "Lade OpenAugustus.jar vom GitHub Release ..."
        curl -fSL --retry 2 -o "$TMP_JAR" "$JAR_URL"
        JAR_PATH="$TMP_JAR"
    fi
fi

if [[ -z "$JSON_PATH" ]]; then
    if [[ -f "$SCRIPT_DIR/OpenAugustus.json" ]]; then
        JSON_PATH="$SCRIPT_DIR/OpenAugustus.json"
        info "Verwende lokale JSON: $JSON_PATH"
    else
        TMP_JSON="$(mktemp --suffix=.json)"
        info "Lade OpenAugustus.json vom GitHub Release ..."
        curl -fSL --retry 2 -o "$TMP_JSON" "$JSON_URL"
        JSON_PATH="$TMP_JSON"
    fi
fi

[[ -f "$JAR_PATH" ]] || fail "JAR-Datei nicht gefunden: $JAR_PATH"
[[ -f "$JSON_PATH" ]] || fail "JSON-Datei nicht gefunden: $JSON_PATH"

if ! JAVA8_BIN="$(find_java 8 "${OPENAUGI_JDK8:-}")"; then
    JAVA8_BIN="$(install_temurin_jdk8 "$MC_DIR/openaugi-jdk8")"
fi
info "Java 8: $JAVA8_BIN"

info "Installiere Version '$VERSION_ID' und Profil '$PROFILE_NAME' ..."
python3 - "$MC_DIR" "$VERSION_ID" "$PROFILE_NAME" "$JAR_PATH" "$JSON_PATH" "$JAVA8_BIN" <<'PY'
import datetime
import json
from pathlib import Path
import shutil
import sys
from zipfile import ZipFile

mc_dir = Path(sys.argv[1]).resolve()
version_id = sys.argv[2]
profile_name = sys.argv[3]
jar_path = Path(sys.argv[4]).resolve(strict=True)
json_path = Path(sys.argv[5]).resolve(strict=True)
java8 = Path(sys.argv[6]).resolve(strict=True)

with ZipFile(jar_path) as jar:
    for member in (
        "net/minecraft/client/main/Main.class",
        "net/augustus/voicechat/LabyVoiceSession.class",
        "openaugi-laby-voice-bridge.jar",
        "de/maxhenkel/voicechat/concentus/OpusEncoder.class",
    ):
        jar.getinfo(member)

version_dir = mc_dir / "versions" / version_id
version_dir.mkdir(parents=True, exist_ok=True)

shutil.copyfile(jar_path, version_dir / f"{version_id}.jar")

version_json = json.loads(json_path.read_text(encoding="utf-8"))
version_json["id"] = version_id
(version_dir / f"{version_id}.json").write_text(
    json.dumps(version_json, indent=2) + "\n", encoding="utf-8"
)

profiles_file = mc_dir / "launcher_profiles.json"
if profiles_file.is_file():
    data = json.loads(profiles_file.read_text(encoding="utf-8"))
else:
    data = {"profiles": {}, "settings": {}, "version": 3}

profiles = data.setdefault("profiles", {})
now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")
profile_key = "openaugi_1_8_9_voicechat"
existing = profiles.get(profile_key, {})

profiles[profile_key] = {
    "created": existing.get("created", now),
    "icon": existing.get("icon", "Enchanting_Table"),
    "javaDir": str(java8),
    "lastUsed": now,
    "lastVersionId": version_id,
    "name": profile_name,
    "type": "custom",
}

profiles_file.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
print(f"Version installiert: {version_dir}")
print(f"Launcher-Profil aktualisiert: {profiles_file} ({profile_name})")
PY

if PATH_JAVA="$(command -v java 2>/dev/null || true)" && [[ -n "$PATH_JAVA" ]] && [[ "$(java_major_version "$PATH_JAVA")" == "25" ]]; then
    info "Java 25 im PATH gefunden ($PATH_JAVA) – LabyMod VoiceChat ist direkt einsatzbereit."
elif [[ -n "${OPENAUGI_JAVA25:-}" ]]; then
    info "OPENAUGI_JAVA25 ist gesetzt ($OPENAUGI_JAVA25)."
else
    info "Hinweis für LabyMod VoiceChat: Falls 'java' im PATH nicht Java 25 ist, starte den Minecraft Launcher mit OPENAUGI_JAVA25=/pfad/zu/jdk25/bin/java (oder installiere Java 25 als Standard-java)."
fi

info "Fertig! Minecraft Launcher neu starten und Profil '$PROFILE_NAME' auswählen."
