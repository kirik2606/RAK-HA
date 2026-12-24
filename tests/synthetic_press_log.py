"""CI-only durable evidence of synthetic button presses, independent of HA memory."""
from collections import Counter
import os
from pathlib import Path

KEYS = frozenset(source + ":" + action
                 for source in ("synthetic-a", "synthetic-b")
                 for action in ("guard_on", "guard_off", "autolaunch_on", "autolaunch_off")) | frozenset({"rak-tecel-only:widget_wake"})
NAME = "rak-synthetic-presses.log"

def append_press(path, key):
    if key not in KEYS:
        raise ValueError("Non-synthetic button")
    payload = (key + "\n").encode("ascii")
    # The runner creates the empty ledger once, before HA starts. Never create,
    # truncate or reset it from HA, including after a process restart.
    fd = os.open(path, os.O_WRONLY | os.O_APPEND)
    try:
        if os.write(fd, payload) != len(payload):
            raise OSError("Incomplete synthetic press record")
        os.fsync(fd)
    finally:
        os.close(fd)

def read_press_counts(path):
    with Path(path).open("rb") as stream:
        raw = stream.read(65537)
    if len(raw) > 65536 or (raw and not raw.endswith(b"\n")):
        raise AssertionError("Invalid synthetic press ledger size or incomplete record")
    rows = raw.decode("ascii").splitlines()
    if any(row not in KEYS for row in rows):
        raise AssertionError("Unknown synthetic press ledger record")
    return dict(Counter(rows))

if __name__ == "__main__":
    import subprocess
    import sys
    import tempfile
    with tempfile.TemporaryDirectory() as folder:
        path = Path(folder) / NAME
        path.touch(exist_ok=False)
        assert read_press_counts(path) == {}
        # Independent processes must append without resetting earlier evidence.
        for key in ("synthetic-a:autolaunch_on", "synthetic-a:autolaunch_on", "synthetic-b:guard_off"):
            subprocess.run([sys.executable, "-c",
                "import sys; from synthetic_press_log import append_press; append_press(sys.argv[1], sys.argv[2])",
                str(path), key], cwd=Path(__file__).resolve().parent, check=True)
        assert read_press_counts(path) == {"synthetic-a:autolaunch_on": 2, "synthetic-b:guard_off": 1}
        try:
            append_press(path, "not-synthetic")
        except ValueError:
            pass
        else:
            raise AssertionError("Unknown key accepted")
        with path.open("ab") as stream:
            stream.write(b"partial")
        try:
            read_press_counts(path)
        except AssertionError:
            pass
        else:
            raise AssertionError("Truncated record accepted")
        path.unlink()
        try:
            append_press(path, "synthetic-a:autolaunch_on")
        except FileNotFoundError:
            pass
        else:
            raise AssertionError("Missing ledger silently recreated")
    print("PASS: durable synthetic press ledger")
