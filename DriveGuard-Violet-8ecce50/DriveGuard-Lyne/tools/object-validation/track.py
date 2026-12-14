"""Replay detections through the same Kotlin object tracker used by the Android MP4 review."""
import argparse
import json
from pathlib import Path
import subprocess


def tracks_at(raw):
    for item in raw.split(";"):
        if not item:
            continue
        identifier, name, confirmed, left, top, right, bottom, trail, fx, fy, z, dz = item.split(",")
        yield {
            "id": int(identifier), "class": name, "confirmed": confirmed == "true",
            "future_half_second": [float(fx),float(fy)] if fx else None,
            "inverse_width": float(z) if z else None, "closing_factor": float(dz) if dz else None,
            "box": list(map(float, (left, top, right, bottom))),
            "trail": [list(map(float, point.split(":"))) for point in trail.split("|") if point],
        }


def convert(command, source, output):
    output.parent.mkdir(parents=True, exist_ok=True)
    with subprocess.Popen(command, text=True, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as process:
        try:
            with source.open() as frames, output.open("w") as destination:
                for frame in map(json.loads, frames):
                    timestamp = str(round(frame["pts_ms"] * 1000))
                    detections = ";".join(
                        ",".join(str(item) for item in (d["class"], d["score"], *d["box"]))
                        for d in frame["detections"]
                    )
                    process.stdin.write(f"{timestamp}\t{detections}\n")
                    process.stdin.flush()
                    response = process.stdout.readline()
                    if not response:
                        raise RuntimeError("Kotlin tracking stopped before returning a frame")
                    returned, objects = response.rstrip("\n").split("\t", 1)
                    if returned != timestamp:
                        raise ValueError(f"Unexpected timestamp: {returned} != {timestamp}")
                    destination.write(json.dumps({
                        "pts_ms": frame["pts_ms"], "tracks": list(tracks_at(objects)),
                    }, allow_nan=False) + "\n")
            process.stdin.close()
            if process.wait() != 0:
                raise RuntimeError("Kotlin tracking returned an error")
        except BaseException:
            if process.poll() is None:
                process.terminate()
            raise


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("detections", type=Path)
    p.add_argument("output", type=Path)
    p.add_argument("--decoder-classpath", required=True)
    a = p.parse_args()
    convert(["java", "-cp", a.decoder_classpath, "com.lyne.adas.l1.replay.ReplayTracksKt"], a.detections, a.output)


if __name__ == "__main__":
    main()
