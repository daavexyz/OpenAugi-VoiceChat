#!/usr/bin/env bash
set -euo pipefail

REPO="daavexyz/OpenAugi-VoiceChat"
PROFILE_ID="OpenAugi-1.8.9-VoiceChat"
PROFILE_NAME="OpenAugi 1.8.9 VoiceChat"
RELEASE_URL="https://github.com/$REPO/releases/latest/download/OpenAugustus.jar"

fail() {
    printf 'Fehler: %s\n' "$*" >&2
    exit 1
}

info() {
    printf '==> %s\n' "$*" >&2
}

usage() {
    cat <<'EOF'
Benutzung: install-prism.sh [--jar PFAD] [--prism-root PFAD] [--update]

Optionen:
  --jar PFAD         Lokale OpenAugustus.jar verwenden statt Download vom Release
  --prism-root PFAD  PrismLauncher-Datenverzeichnis überschreiben
  --update           Bestehende OpenAugi-1.8.9-VoiceChat-Instanz aktualisieren (behält minecraft/)
  -h, --help         Hilfe anzeigen
EOF
}

JAR_PATH=""
PRISM_OVERRIDE=""
UPDATE_EXISTING=0

while [[ $# -gt 0 ]]; do
    case "$1" in
        --jar)
            [[ $# -ge 2 ]] || fail "--jar benötigt einen Pfad."
            JAR_PATH="$2"
            shift 2
            ;;
        --prism-root)
            [[ $# -ge 2 ]] || fail "--prism-root benötigt einen Pfad."
            PRISM_OVERRIDE="$2"
            shift 2
            ;;
        --update)
            UPDATE_EXISTING=1
            shift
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

detect_prism_root() {
    if [[ -n "$PRISM_OVERRIDE" ]]; then
        printf '%s\n' "$PRISM_OVERRIDE"
        return
    fi
    if [[ -n "${PRISM_ROOT:-}" ]]; then
        printf '%s\n' "$PRISM_ROOT"
        return
    fi
    local native="${XDG_DATA_HOME:-$HOME/.local/share}/PrismLauncher"
    local flatpak="$HOME/.var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher"
    if [[ -d "$native" ]]; then
        printf '%s\n' "$native"
    elif [[ -d "$flatpak" ]]; then
        printf '%s\n' "$flatpak"
    else
        fail "PrismLauncher nicht gefunden ($native oder $flatpak). Bitte Prism mindestens einmal starten oder --prism-root angeben."
    fi
}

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
    local prism_root="$2"
    local env_override="${3:-}"
    local candidate

    if [[ -n "$env_override" ]]; then
        if [[ -x "$env_override" && ! -d "$env_override" ]]; then
            [[ "$(java_major_version "$env_override")" == "$target_major" ]] && { printf '%s\n' "$env_override"; return 0; }
        elif [[ -x "$env_override/bin/java" ]]; then
            [[ "$(java_major_version "$env_override/bin/java")" == "$target_major" ]] && { printf '%s\n' "$env_override/bin/java"; return 0; }
        fi
    fi

    for candidate in \
        "$prism_root/openaugi-jdk${target_major}/bin/java" \
        "$prism_root/java/"*"/bin/java" \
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

install_temurin_jdk() {
    local major="$1"
    local target_dir="$2"
    local arch url checksum tmp_dir

    case "$(uname -m)" in
        x86_64) arch="x64" ;;
        aarch64) arch="aarch64" ;;
        *) fail "Nicht unterstützte CPU-Architektur für automatischen JDK-${major}-Download: $(uname -m)" ;;
    esac

    info "Lade Temurin JDK $major nach $target_dir ..."
    tmp_dir="$(mktemp -d)"
    trap 'rm -rf -- "$tmp_dir"' RETURN

    curl -fsSL --retry 2 -o "$tmp_dir/package.json" \
        "https://api.adoptium.net/v3/assets/latest/${major}/hotspot?architecture=${arch}&image_type=jdk&os=linux&vendor=eclipse"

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
    [[ "$(java_major_version "$tmp_dir/unpacked/bin/java")" == "$major" ]] || fail "Heruntergeladenes JDK hat nicht Version $major."

    rm -rf -- "$target_dir"
    mv -- "$tmp_dir/unpacked" "$target_dir"
    rm -rf -- "$tmp_dir"
    trap - RETURN
    printf '%s\n' "$target_dir/bin/java"
}

PRISM_DIR="$(detect_prism_root)"
info "PrismLauncher-Verzeichnis: $PRISM_DIR"

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
TMP_DOWNLOAD=""
cleanup_download() {
    if [[ -n "$TMP_DOWNLOAD" && -f "$TMP_DOWNLOAD" ]]; then
        rm -f -- "$TMP_DOWNLOAD"
    fi
}
trap cleanup_download EXIT

if [[ -z "$JAR_PATH" ]]; then
    if [[ -f "$SCRIPT_DIR/OpenAugustus.jar" ]]; then
        JAR_PATH="$SCRIPT_DIR/OpenAugustus.jar"
        info "Verwende lokale Datei: $JAR_PATH"
    else
        TMP_DOWNLOAD="$(mktemp --suffix=.jar)"
        info "Lade OpenAugustus.jar vom GitHub Release ..."
        curl -fSL --retry 2 -o "$TMP_DOWNLOAD" "$RELEASE_URL"
        JAR_PATH="$TMP_DOWNLOAD"
    fi
fi

[[ -f "$JAR_PATH" ]] || fail "JAR-Datei nicht gefunden: $JAR_PATH"

if ! JAVA8_BIN="$(find_java 8 "$PRISM_DIR" "${OPENAUGI_JDK8:-}")"; then
    JAVA8_BIN="$(install_temurin_jdk 8 "$PRISM_DIR/openaugi-jdk8")"
fi
info "Java 8: $JAVA8_BIN"

if ! JAVA25_BIN="$(find_java 25 "$PRISM_DIR" "${OPENAUGI_JAVA25:-}")"; then
    JAVA25_BIN="$(install_temurin_jdk 25 "$PRISM_DIR/openaugi-jdk25")"
fi
info "Java 25: $JAVA25_BIN"

info "Erstelle Prism-Instanz '$PROFILE_NAME' ..."
python3 - "$PRISM_DIR" "$PROFILE_ID" "$PROFILE_NAME" "$JAR_PATH" "$JAVA8_BIN" "$JAVA25_BIN" "$UPDATE_EXISTING" <<'PY'
import json
from pathlib import Path
import shutil
import sys
import tempfile
import urllib.request
from zipfile import ZipFile

prism_home = Path(sys.argv[1])
profile_id = sys.argv[2]
profile_name = sys.argv[3]
client_jar = Path(sys.argv[4]).resolve(strict=True)
java8 = Path(sys.argv[5]).resolve(strict=True)
java25 = Path(sys.argv[6]).resolve(strict=True)
update_existing = sys.argv[7] == "1"

instances = prism_home / "instances"
instances.mkdir(parents=True, exist_ok=True)
profile = instances / profile_id

if profile.exists() and not update_existing:
    raise SystemExit(
        f"Instanz existiert bereits: {profile}\n"
        "Nutze --update, um die Client-JAR zu aktualisieren, ohne deine Einstellungen/Welten zu löschen."
    )

with ZipFile(client_jar) as jar:
    for member in (
        "net/minecraft/client/main/Main.class",
        "net/augustus/voicechat/LabyVoiceSession.class",
        "openaugi-laby-voice-bridge.jar",
        "de/maxhenkel/voicechat/concentus/OpusEncoder.class",
    ):
        jar.getinfo(member)

meta_path = prism_home / "meta" / "net.minecraft" / "1.8.9.json"
if meta_path.is_file():
    minecraft = json.loads(meta_path.read_text())
else:
    req = urllib.request.Request(
        "https://meta.prismlauncher.org/v1/net.minecraft/1.8.9.json",
        headers={"User-Agent": "OpenAugi-VoiceChat-Installer/1.0"},
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        minecraft = json.loads(resp.read().decode("utf-8"))

minecraft["mainJar"] = {
    "name": "custom:customjar:1",
    "MMC-hint": "local",
    "MMC-displayname": "OpenAugi",
}
minecraft["libraries"] = []
minecraft.pop("logging", None)

pack = {
    "components": [
        {
            "cachedName": "LWJGL 2",
            "cachedVersion": "2.9.4-nightly-20150209",
            "cachedVolatile": True,
            "dependencyOnly": True,
            "uid": "org.lwjgl",
            "version": "2.9.4-nightly-20150209",
        },
        {
            "cachedName": "Minecraft",
            "cachedRequires": [
                {"suggests": "2.9.4-nightly-20150209", "uid": "org.lwjgl"}
            ],
            "cachedVersion": "1.8.9",
            "important": True,
            "uid": "net.minecraft",
            "version": "1.8.9",
        },
    ],
    "formatVersion": 1,
}

def ini_string(value: str) -> str:
    return '"' + value.replace("\\", "\\\\").replace('"', '\\"') + '"'

env = ini_string(json.dumps({"OPENAUGI_JAVA25": str(java25)}))
cfg = (
    "[General]\n"
    "ConfigVersion=1.3\n"
    "InstanceType=OneSix\n"
    f"name={profile_name}\n"
    "iconKey=default\n"
    "OverrideJavaLocation=true\n"
    "AutomaticJava=false\n"
    f"JavaPath={ini_string(str(java8))}\n"
    "OverrideJavaArgs=true\n"
    "JvmArgs=\n"
    "OverrideEnv=true\n"
    f"Env={env}\n"
)

if profile.exists() and update_existing:
    (profile / "patches").mkdir(parents=True, exist_ok=True)
    (profile / "libraries").mkdir(parents=True, exist_ok=True)
    (profile / "mmc-pack.json").write_text(json.dumps(pack, indent=2) + "\n")
    (profile / "patches" / "net.minecraft.json").write_text(json.dumps(minecraft, indent=2) + "\n")
    shutil.copyfile(client_jar, profile / "libraries" / "customjar-1.jar")
    (profile / "instance.cfg").write_text(cfg)
    print(f"Prism-Instanz aktualisiert: {profile}")
else:
    with tempfile.TemporaryDirectory(prefix="openaugi-prism-", dir=prism_home) as tmp:
        staging = Path(tmp) / profile_id
        (staging / "patches").mkdir(parents=True)
        (staging / "libraries").mkdir()
        (staging / "minecraft").mkdir()
        (staging / "mmc-pack.json").write_text(json.dumps(pack, indent=2) + "\n")
        (staging / "patches" / "net.minecraft.json").write_text(json.dumps(minecraft, indent=2) + "\n")
        shutil.copyfile(client_jar, staging / "libraries" / "customjar-1.jar")
        (staging / "instance.cfg").write_text(cfg)
        staging.rename(profile)
    print(f"Prism-Instanz erstellt: {profile}")
PY

info "Fertig! PrismLauncher neu öffnen und '$PROFILE_NAME' starten."
