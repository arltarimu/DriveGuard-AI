"""Fetch a pinned public test clip and make a short local H.264 MP4 fixture."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
from urllib.request import urlopen

FIXTURES = {
    "pedestrian": (
        "https://raw.githubusercontent.com/opencv/opencv/5728f796f6860246134066b4338c31c612adde77/samples/data/vtest.avi",
        "45cddc9490be69345cbdab64ca583be65987e864ca408038e648db99e10516cf",
    ),
    "road": (
        "https://raw.githubusercontent.com/udacity/CarND-Advanced-Lane-Lines/bdc7b238ef9f945fda6a7afc0017d0258a9fc71f/project_video.mp4",
        "651949922042c223375d40bf8929def97dbb62c6ade651d1f5b08eea47127d5f",
    ),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path)
    parser.add_argument("--scene", choices=FIXTURES, default="pedestrian")
    args = parser.parse_args()
    url, digest = FIXTURES[args.scene]
    if args.output.exists():
        parser.error("Output already exists.")
    with tempfile.TemporaryDirectory() as root:
        path = Path(root) / url.rsplit("/", 1)[-1]
        with urlopen(url, timeout=30) as response:
            data = response.read(32_000_000)
        if hashlib.sha256(data).hexdigest() != digest:
            raise SystemExit("Fixture SHA-256 mismatch.")
        path.write_bytes(data)
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-n", "-i", str(path), "-t", "12",
                        "-an", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
                        str(args.output)], check=True)


if __name__ == "__main__":
    main()
