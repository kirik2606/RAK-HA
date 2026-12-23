#!/usr/bin/env python3
"""Bound the normal release Gateway/API matrix while retaining exact historical pairs."""
import argparse
import json
from pathlib import Path
import re

APIS = ["29", "35", "36", "37.0"]
MAX_GATEWAYS = 3


def require(condition, message):
    if not condition:
        raise ValueError(message)


def version_key(value):
    require(isinstance(value, str) and re.fullmatch(r"\d+\.\d+\.\d+", value),
            "Gateway/Car must use an exact stable version")
    return tuple(map(int, value.split(".")))


def exact_pins(rows):
    require(isinstance(rows, list) and bool(rows), "Missing exact compatibility registry")
    result = {}
    for row in rows:
        version, revision = row.get("version"), row.get("revision")
        version_key(version)
        require(isinstance(revision, str) and re.fullmatch(r"[a-f0-9]{40}", revision), "Unpinned revision")
        require(version not in result, "Duplicate version")
        result[version] = revision
    return result


def gateway_matrix(current, mode="release"):
    require(mode in ("release", "historical"), "Unknown CI scope")
    gateways = exact_pins(current["integration"])
    cars = exact_pins(current["rak_car"])
    scope = current["release_verification"]
    require(current["android_api"] == APIS and scope["android_api"] == APIS,
            "The four Android API lanes must remain intact")
    require(scope["max_gateway_versions"] == MAX_GATEWAYS and scope["historical_audit"] == "manual-only",
            "Normal release cap and opt-in audit are mandatory")
    ordered = sorted(gateways, key=version_key)
    stable = current["stable_integration"]
    require(stable == {"version": ordered[-1], "revision": gateways[ordered[-1]]}, "Latest exact Gateway pin differs")
    # With one or two supported versions there is no duplicate lane. With three
    # or more, keep only the oldest, previous, and latest (not every intermediate).
    selected = list(dict.fromkeys([ordered[0], *ordered[-2:]]))
    require(scope["gateway_versions"] == selected and len(selected) <= MAX_GATEWAYS,
            "Normal release must select only minimum-supported, previous and latest Gateway versions")
    pairs = scope["gateway_car_pairs"]
    require(isinstance(pairs, dict) and set(pairs) == set(gateways), "Every supported Gateway needs an exact Car pair")
    require(all(car in cars for car in pairs.values()), "Unregistered Car pair")
    versions = ordered if mode == "historical" else selected
    return [{"api": int(api) if api.isdecimal() else api,
             "server": gateway, "revision": gateways[gateway], "extra_candidate": True,
             "car_version": pairs[gateway], "car_revision": cars[pairs[gateway]]}
            for gateway in reversed(versions) for api in APIS]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--registry", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--mode", choices=("release", "historical"), default="release")
    args = parser.parse_args()
    document = json.loads(args.registry.read_text())
    require(document["schema_version"] == 1, "Unsupported compatibility registry")
    print(json.dumps(gateway_matrix(document["releases"][args.version], args.mode), separators=(",", ":")))


if __name__ == "__main__":
    main()
