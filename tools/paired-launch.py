#!/usr/bin/env python3
"""Launch only already-authorized ADB transports; never pair or connect."""
import argparse
import fcntl
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

TV_TITLE = "Veincast — Basement TV"

class LaunchError(Exception):
    pass

def output(args):
    return subprocess.run(args, check=True, capture_output=True, text=True, timeout=8).stdout

def devices(text):
    found = {}
    for line in text.splitlines():
        # mDNS collision suffixes contain spaces, e.g. "adb-id (2)._adb-tls-connect._tcp".
        match = re.fullmatch(r"(.+?)\s+(device|offline|unauthorized|recovery|sideload|bootloader|rescue|no permissions)(?:\s+(.*))?", line)
        if match and match.group(2) == "device":
            fields = (match.group(3) or "").split()
            model = next((v.split(":", 1)[1].replace("_", " ") for v in fields
                          if v.startswith("model:")), "Android")
            found[match.group(1)] = model
    return found

def mdns(text):
    found = {}
    for line in text.splitlines():
        fields = line.strip().split("\t")
        if len(fields) == 3 and fields[1] in ("_adb-tls-connect._tcp", "_adb._tcp"):
            instance, service, endpoint = fields
            found.setdefault(f"{instance}.{service}", set()).add(endpoint)
    return found

def groups(attached, discovered):
    result = {}
    for serial in attached:
        endpoints = discovered.get(serial, {serial})
        if len(endpoints) == 1:
            endpoint = next(iter(endpoints))
            result.setdefault(endpoint, set()).add(serial)
    return result

def serial_choice(serials, endpoint):
    # Prefer the explicit, already-connected IP transport, not a new connection.
    return endpoint if endpoint in serials else sorted(serials)[0]

def den_endpoints(config, discovered):
    pattern = re.compile(re.escape(config["instance"]) + r"(?: \([0-9]+\))?\._adb-tls-connect\._tcp")
    found = set()
    for alias, endpoints in discovered.items():
        if not pattern.fullmatch(alias):
            continue
        for endpoint in endpoints:
            # Exact identity AND provisioned address. Port may rotate naturally.
            if endpoint.rpartition(":")[0] != config["ip"]:
                raise LaunchError("Basement TV identity has moved to a different address; update its verified local configuration.")
            found.add(endpoint)
    return found

def resolve_den(config, attached, discovered):
    candidates = den_endpoints(config, discovered)
    active = groups(attached, discovered)
    matches = {endpoint: active[endpoint] for endpoint in candidates if endpoint in active}
    if not matches:
        raise LaunchError("Basement TV has no verified, already-authorized online ADB transport.")
    if len(matches) != 1:
        raise LaunchError("Basement TV has multiple distinct online transports; refusing to guess.")
    endpoint, serials = next(iter(matches.items()))
    return endpoint, serials

def config_path():
    return Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config")) / "veincast" / "basement.json"

def read_config():
    p = config_path()
    if not p.exists():
        raise LaunchError("Basement TV identity has not been configured.")
    data = json.loads(p.read_text())
    if not isinstance(data, dict) or not all(isinstance(data.get(k), str) and data[k] for k in ("instance", "ip")):
        raise LaunchError("Invalid Basement TV identity configuration.")
    return data

def is_den_candidate(config, endpoint, serials):
    return endpoint.rpartition(":")[0] == config["ip"] or any(s.startswith(config["instance"] + ".") or s.startswith(config["instance"] + " (") for s in serials)

def choose_general(attached, discovered):
    active = groups(attached, discovered)
    if not active:
        raise LaunchError("No unambiguous authorized online ADB transport.")
    choices = [serial_choice(serials, ep) for ep, serials in sorted(active.items())]
    args = ["zenity", "--list", "--title=Veincast — Select paired device",
            "--text=Choose an already-authorized, online ADB transport.", "--column=Serial", "--column=Device", "--width=550", "--height=300"]
    for serial in choices:
        args.extend([serial, attached[serial]])
    try:
        picked = subprocess.run(args, capture_output=True, text=True, check=True).stdout.rstrip("\n")
    except subprocess.CalledProcessError:
        return None
    if picked not in choices:
        raise LaunchError("Selected transport is no longer recognized.")
    return next((ep, serials) for ep, serials in active.items() if picked in serials)

def argv(serial, is_den, binary):
    common = [str(binary), "-s", serial, "--no-audio", "--no-clipboard-autosync"]
    if is_den:
        common += ["--tv", "--window-title", TV_TITLE, "--max-size", "1920",
                   "--max-fps", "30", "--video-bit-rate", "8M", "--print-fps"]
    return common

def own_processes():
    """Inspect only same-user Veincast processes (never process environments)."""
    known = []
    for path in Path("/proc").iterdir():
        if not path.name.isdigit():
            continue
        try:
            if path.stat().st_uid != os.getuid() or (path / "comm").read_text().strip() != "veincast":
                continue
            words = (path / "cmdline").read_bytes().decode("utf-8", "replace").split("\0")
        except (OSError, ValueError):
            continue
        if len(words) < 2 or words[1] in ("agent", "--help", "--version"):
            continue
        serial = None
        for i, word in enumerate(words[:-1]):
            if word in ("-s", "--serial"):
                serial = words[i + 1]
            elif word.startswith("--serial="):
                serial = word.partition("=")[2]
        known.append((int(path.name), serial))
    return known

def existing_session(serials, is_den):
    pids = set()
    if is_den:
        try:
            pid = int(output(["systemctl", "--user", "show", "veincast-den-dogfood.service", "-p", "MainPID", "--value"]).strip())
            if pid > 0:
                pids.add(pid)
        except (OSError, ValueError, subprocess.SubprocessError):
            pass
    unknown = False
    for pid, serial in own_processes():
        if serial in serials:
            pids.add(pid)
        elif serial is None:
            unknown = True
    if pids:
        try:
            clients = json.loads(output(["hyprctl", "clients", "-j"]))
            for client in clients:
                if client.get("pid") in pids:
                    address = client.get("address", "")
                    if re.fullmatch(r"0x[0-9a-fA-F]+", address):
                        subprocess.run(["hyprctl", "dispatch", "focuswindow", "address:" + address],
                                       check=True, capture_output=True, timeout=5)
                        return True
        except (OSError, ValueError, subprocess.SubprocessError):
            pass
        notice("Veincast is already running for this device.")
        return True
    if unknown:
        raise LaunchError("An existing Veincast session has no explicit device serial. Refusing a possible duplicate.")
    return False

def notice(message):
    print(message, file=sys.stderr)
    try:
        subprocess.run(["notify-send", "Veincast", message], check=False, timeout=3)
    except (OSError, subprocess.SubprocessError):
        pass

def load_transport_state():
    return devices(output(["adb", "devices", "-l"])), mdns(output(["adb", "mdns", "services"]))

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--basement", action="store_true", help="Resolve the configured Basement TV only")
    parser.add_argument("--dry-run", action="store_true", help="Resolve and print command; never focus or launch")
    args = parser.parse_args()
    attached, discovered = load_transport_state()
    config = read_config() if args.basement or config_path().exists() else None
    if args.basement:
        endpoint, serials = resolve_den(config, attached, discovered)
        is_den = True
    else:
        if args.dry_run:
            print(json.dumps({"online_groups": {k: sorted(v) for k, v in groups(attached, discovered).items()}}))
            return 0
        selected = choose_general(attached, discovered)
        if selected is None:
            return 0
        endpoint, serials = selected
        is_den = bool(config and is_den_candidate(config, endpoint, serials))
        if is_den:
            endpoint, serials = resolve_den(config, attached, discovered)
    serial = serial_choice(serials, endpoint)
    binary = Path(__file__).resolve().with_name("veincast")
    cmd = argv(serial, is_den, binary)
    if args.dry_run:
        print(json.dumps({"serial": serial, "aliases": sorted(serials), "argv": cmd}))
        return 0
    if existing_session(serials, is_den):
        return 0
    runtime = Path(os.environ.get("XDG_RUNTIME_DIR", Path.home() / ".cache")) / "veincast"
    runtime.mkdir(mode=0o700, parents=True, exist_ok=True)
    lockname = "basement" if is_den else hashlib.sha256(endpoint.encode()).hexdigest()[:20]
    with (runtime / (lockname + ".lock")).open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            if not existing_session(serials, is_den):
                notice("Veincast is already starting for this device.")
            return 0
        # Recheck after winning the lock, including manually launched sessions.
        if existing_session(serials, is_den):
            return 0
        # Re-resolve after any GUI picker delay; no pairing or reconnect.
        a2, d2 = load_transport_state()
        if is_den:
            e2, ss2 = resolve_den(config, a2, d2)
        else:
            e2, ss2 = endpoint, groups(a2, d2).get(endpoint, set())
        if e2 != endpoint or serial not in ss2:
            raise LaunchError("The selected transport changed or disconnected. Reopen the launcher.")
        return subprocess.run(cmd, check=False).returncode

if __name__ == "__main__":
    try:
        sys.exit(main())
    except (LaunchError, OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
        notice(str(error))
        sys.exit(1)
