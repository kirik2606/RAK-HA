"""Extend the pinned 2.0.7 disposable Android HA test fixture, never Gateway code."""
from pathlib import Path
import sys


def main():
    target = Path(sys.argv[1])
    s = target.read_text(encoding="utf-8")

    def replace(before, after):
        nonlocal s
        assert s.count(before) == 1, before
        s = s.replace(before, after, 1)

    replace("from datetime import datetime, timezone", "from datetime import datetime, timedelta, timezone")
    replace('provider="fixture"', 'provider="starline"')
    rpm = '            ("sensor", "rpm", "0", "RPM"),'
    replace(rpm, rpm + '\n            ("sensor", "fuel_percent", "42", "%"),')
    replace('("binary_sensor", "remote_start", "off", None),', '("binary_sensor", "remote_start", "on", None),')
    seconds = '                ("sensor", "remote_start_remaining_seconds", "0", "s"),'
    replace(seconds, """                ("sensor", "remote_start_remaining_seconds", "520", "s"),
                ("sensor", "remote_start_remaining_minutes", "18", "min"),
                ("sensor", "remote_start_until", (datetime.now(timezone.utc) + timedelta(seconds=520)).isoformat(), None),""")
    branch = '            if unit is not None:\n'
    replace(branch, '            if suffix == "rpm":\n                attrs["vehicle_measured_at"] = "2026-01-01T00:00:00+00:00"\n' + branch)
    target.write_text(s, encoding="utf-8")


if __name__ == "__main__":
    main()
