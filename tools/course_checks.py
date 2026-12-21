"""Run course experiments on an explicitly selected test device with both debug APKs installed."""
import argparse
import csv
import hashlib
import json
import math
import statistics
from pathlib import Path
import subprocess
import tempfile
from datetime import datetime

PACKAGE = "com.faceoslab.app"


def distribution(samples):
    values = sorted(samples)
    if not values:
        return {"n": 0}
    return {"n": len(values), "mean": statistics.mean(values),
            "p50": values[math.ceil(len(values) * .50) - 1],
            "p95": values[math.ceil(len(values) * .95) - 1]}


def summarize(folder, paired):
    def read(name):
        with (folder / name).open(encoding="utf-8-sig", newline="") as f:
            return list(csv.DictReader(f))

    recovery, = read("recovery.csv")
    result = {"recovery_ms": {key[:-3]: (int(recovery[key]) - int(recovery["start_ns"])) / 1e6
                              for key in ("down_ns", "ready_ns", "callback_ns")}}
    burst = read("burst.csv")
    for capacity in ("17", "2"):
        pool = [r for r in burst if r["capacity"] == capacity]
        accepted = [r for r in pool if r["end_ns"]]
        result["burst_" + capacity] = {
            "submitted": len(pool), "dropped": len(pool) - len(accepted),
            "wait_ms": distribution((int(r["running_ns"]) - int(r["queued_ns"])) / 1e6 for r in accepted),
            "response_ms": distribution((int(r["end_ns"]) - int(r["queued_ns"])) / 1e6 for r in accepted)}
    if paired:
        rows = read("paired.csv")
        images = {r["id"] for r in rows}
        probes = [r for r in rows if r["role"] == "test" and r["round"] == "1" and r["variant"] == "0"]
        known = [r for r in probes if r["expected"] != "_unknown"]
        unknown = [r for r in probes if r["expected"] == "_unknown"]
        result["detection"] = {"images": len(images), "single": len({r["id"] for r in rows if r["faces"] == "1"})}
        result["identity_only"] = {
            "known": len(known), "unknown": len(unknown),
            "false_accept": sum(r["match"] != "未知身份" for r in unknown),
            "false_reject": sum(r["match"] == "未知身份" for r in known),
            "wrong_identity": sum(r["match"] not in (r["expected"], "未知身份") for r in known)}
        for variant in ("0", "1"):
            measured = [r for r in rows if r["variant"] == variant]
            labelled = [r for r in measured if r["round"] == "1" and r["pad_label"]]
            real = [r for r in labelled if r["pad_label"] == "bona_fide"]
            attacks = [r for r in labelled if r["pad_label"] == "attack"]
            result["pad_" + variant] = {
                "latency_ms": distribution(float(r["live_ms"]) for r in measured),
                "real": len(real), "attacks": len(attacks),
                "real_rejected": sum(float(r["live_score"]) < .70 for r in real),
                "attack_passed": sum(float(r["live_score"]) >= .70 for r in attacks)}
    (folder / "summary.json").write_text(json.dumps(result, indent=2), "utf8")


def stage(folder, portraits, pad):
    items = []

    def add(path, role, who, label):
        data = path.read_bytes()
        key = str(len(items))
        (folder / key).write_bytes(data)
        items.append(dict(id=key, file=path.name, role=role, identity=who, pad=label,
                          sha256=hashlib.sha256(data).hexdigest()))

    for path in sorted(portraits.glob("*/*/*.jpg")):
        add(path, path.parent.name, path.parent.parent.name, "")
    if not any(i["role"] == "enroll" for i in items) or not any(i["role"] == "test" for i in items):
        raise ValueError("Need identity/enroll and identity/test JPEGs")
    for spec in json.loads((pad / "manifest.json").read_text("utf-8-sig"))["samples"]:
        add(pad / Path(spec["file"]).name, "pad", "", spec["label"])
        if items[-1]["sha256"] != spec["sha256"]:
            raise ValueError("PAD sample hash mismatch")
    (folder / "manifest.json").write_text(json.dumps({"items": items}, indent=2), "utf8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--out", type=Path, default=Path("results") / datetime.now().strftime("%Y%m%d-%H%M%S"))
    parser.add_argument("--portraits", type=Path)
    parser.add_argument("--pad", type=Path)
    args = parser.parse_args()
    if bool(args.portraits) != bool(args.pad):
        parser.error("--portraits and --pad must be supplied together")
    args.out.mkdir(parents=True, exist_ok=True)

    def adb(*cmd, **kw):
        return subprocess.run([args.adb, "-s", args.serial, *cmd], check=True, timeout=180, **kw)

    def instrument(name):
        log = adb("shell", "am", "instrument", "-w", "-e", "phase", name,
                  PACKAGE + ".test/" + PACKAGE + ".OneShotInstrumentation", capture_output=True)
        (args.out / (name + ".log")).write_bytes(log.stdout + log.stderr)
        if b"PASS:" not in log.stdout or b"FAIL:" in log.stdout:
            raise RuntimeError(log.stdout.decode("utf8", "replace"))
        print(log.stdout.decode("utf8").strip())

    external = "/sdcard/Android/data/" + PACKAGE + "/files/"
    instrument("course")
    adb("pull", external + "course-checks/.", str(args.out))
    if args.portraits and args.pad:
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            stage(folder, args.portraits, args.pad)
            # adb shell can treat binary stdin as text on Windows. Use the sync protocol.
            remote = "/data/local/tmp/faceoslab_" + folder.name
            adb("push", str(folder), remote)
            try:
                adb("shell", "run-as", PACKAGE, "mkdir", "-p", "files/paired")
                adb("shell", "run-as", PACKAGE, "cp", "-R", remote + "/.", "files/paired/")
            finally:
                for f in folder.iterdir():
                    adb("shell", "rm", "-f", remote + "/" + f.name)
                adb("shell", "rmdir", remote)
            (args.out / "manifest.json").write_bytes((folder / "manifest.json").read_bytes())
            instrument("paired")
            adb("pull", external + "paired.csv", str(args.out))
    summarize(args.out, bool(args.portraits))


if __name__ == "__main__":
    main()
