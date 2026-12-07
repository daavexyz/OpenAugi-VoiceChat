#!/usr/bin/env python3
import argparse
import base64
import json
import os
from pathlib import Path
import re
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import urlparse
from urllib.request import HTTPRedirectHandler, Request, build_opener


PROJECT = "OpenAugi"
SERVICE = "OpenAugi IRC"
DESCRIPTION = "OpenAugi VoiceChat IRC gateway"
DOMAIN = "irc.davexoxo.icu"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def load_config(path):
    config = {}
    if path:
        for line in path.read_text().splitlines():
            name, separator, value = line.partition("=")
            if separator and name.strip() in {"COOLIFY_URL", "COOLIFY_API_KEY", "COOLIFY_SERVER_UUID"}:
                config[name.strip()] = value.strip().strip('"').strip("'")
    for key in ("COOLIFY_URL", "COOLIFY_API_KEY", "COOLIFY_SERVER_UUID"):
        config[key] = os.environ.get(key) or config.get(key)
        if not config[key]:
            raise ValueError(f"{key} is missing")
    return config


def unique_named(items, name):
    matches = [item for item in items if item.get("name") == name]
    if len(matches) > 1:
        raise ValueError(f"Multiple Coolify resources named {name}")
    return matches[0] if matches else None


def uuid(item):
    value = item.get("uuid", "")
    if not re.fullmatch(r"[a-zA-Z0-9-]+", value):
        raise ValueError("Coolify did not return a valid resource UUID")
    return value


def deploy(config, update=False):
    base = config["COOLIFY_URL"].rstrip("/")
    origin = urlparse(base)
    if origin.scheme != "https" or not origin.hostname or origin.username or origin.path or origin.query or origin.fragment:
        raise ValueError("COOLIFY_URL must be the HTTPS origin of your Coolify instance")
    opener = build_opener(NoRedirect())

    def api(method, path, body=None):
        request = Request(base + "/api/v1" + path, method=method, headers={
            "Authorization": "Bearer " + config["COOLIFY_API_KEY"],
            "Accept": "application/json",
            "Content-Type": "application/json",
            "User-Agent": "OpenAugi-Deploy/1.0",
        }, data=None if body is None else json.dumps(body).encode())
        with opener.open(request, timeout=15) as response:
            data = response.read()
            return json.loads(data) if data else None

    server = api("GET", "/servers/" + uuid({"uuid": config["COOLIFY_SERVER_UUID"]}))
    project = unique_named(api("GET", "/projects"), PROJECT)
    service = unique_named(api("GET", "/services"), SERVICE)
    compose = base64.b64encode(Path(__file__).with_name("compose.yml").read_bytes()).decode()
    if service is None:
        if project is None:
            project = api("POST", "/projects", {"name": PROJECT})
        service = api("POST", "/services", {
            "name": SERVICE,
            "description": DESCRIPTION,
            "project_uuid": uuid(project),
            "environment_name": "production",
            "server_uuid": uuid(server),
            "docker_compose_raw": compose,
            "urls": [{"name": "irc", "url": f"https://{DOMAIN}:8067"}],
            "instant_deploy": True,
        })
    else:
        service_server_uuid = service.get("destination", {}).get("server", {}).get("uuid")
        if service.get("description") != DESCRIPTION or (service_server_uuid and service_server_uuid != uuid(server)):
            raise ValueError("An existing service has the same name but does not match the OpenAugi deployment")
        status = service.get("status", "")
        if update:
            path = "/services/" + uuid(service)
            api("PATCH", path, {"docker_compose_raw": compose})
            api("POST", path + ("/restart" if status.startswith("running") else "/start"))
        elif not status.startswith("running"):
            api("POST", "/services/" + uuid(service) + "/start")

    service_path = "/services/" + uuid(service)
    print(f"Coolify service {uuid(service)}: waiting for IRC at wss://{DOMAIN}/webirc", flush=True)
    for _ in range(24):
        status = api("GET", service_path).get("status", "")
        if status.startswith("running") and websocket_ready(opener):
            print(f"IRC is reachable at wss://{DOMAIN}/webirc")
            return
        time.sleep(5)
    raise ValueError("The IRC WebSocket did not become reachable. Check the service status and DNS for " + DOMAIN)


def websocket_ready(opener):
    key = base64.b64encode(os.urandom(16)).decode()
    request = Request(f"https://{DOMAIN}/webirc", headers={
        "Connection": "Upgrade",
        "Upgrade": "websocket",
        "Sec-WebSocket-Key": key,
        "Sec-WebSocket-Version": "13",
        "Sec-WebSocket-Protocol": "text.ircv3.net",
        "User-Agent": "OpenAugi-Deploy/1.0",
    })
    try:
        with opener.open(request, timeout=5) as response:
            return response.status == 101 and response.headers.get("Sec-WebSocket-Protocol") == "text.ircv3.net"
    except HTTPError as error:
        # urllib classifies a WebSocket upgrade as an HTTP error.
        with error:
            return error.code == 101 and error.headers.get("Sec-WebSocket-Protocol") == "text.ircv3.net"
    except (TimeoutError, URLError):
        return False


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Deploy OpenAugi IRC to an existing Coolify server")
    parser.add_argument("--env-file", type=Path, help="Local file containing Coolify access settings")
    parser.add_argument("--update", action="store_true", help="Apply the Compose definition to the existing IRC service")
    try:
        arguments = parser.parse_args()
        deploy(load_config(arguments.env_file), arguments.update)
    except HTTPError as error:
        detail = error.read().decode("utf-8", "replace").strip()
        sys.exit(f"Coolify API returned HTTP {error.code}" + (f": {detail}" if detail else ""))
    except (OSError, ValueError) as error:
        sys.exit(str(error))
