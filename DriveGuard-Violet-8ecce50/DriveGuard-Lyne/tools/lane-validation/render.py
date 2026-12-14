"""Make an inspection sheet with measured errors at each manually labeled point."""
import argparse
import csv
from collections import defaultdict
from io import BytesIO
from pathlib import Path
import subprocess

from PIL import Image, ImageDraw, ImageFont

WIDTH, HEIGHT = 480, 270
STYLES = {
    "within_tolerance": "#7ef5d2",
    "outside_tolerance": "#ffae58",
    "missing": "#f98585",
}


def render(clip_dir, detail_path, output, titles):
    font = ImageFont.truetype("DejaVuSans.ttf", 14)
    title = ImageFont.truetype("DejaVuSans.ttf", 20)
    frames = defaultdict(list)
    with detail_path.open(newline="") as details:
        for point in csv.DictReader(details):
            frames[point["clip"], int(point["selected_pts_us"])].append(point)
    for clip in sorted({name for name, _ in frames}):
        stamps = sorted(stamp for name, stamp in frames if name == clip)
        sheet = Image.new("RGB", (1000, 102 + len(stamps) * 300), "#101c25")
        canvas = ImageDraw.Draw(sheet)
        canvas.text((14, 12), f"DriveGuard · Lyne | {clip} | Manual lane review", fill="#eff9ff", font=title)
        canvas.text((14, 45), "White cross: manual point   Teal: within 10 px   Orange: outside 10 px   Pink ring: missing",
                    fill="#bfd4df", font=font)
        for column, label in enumerate(titles):
            canvas.text((14 + 490 * column, 76), label, fill="#cae8f4", font=font)
        for index, stamp in enumerate(stamps):
            video = clip_dir / f"{clip}-12s.mp4"
            data = subprocess.check_output([
                "ffmpeg", "-v", "error", "-ss", f"{(stamp - 1000) / 1e6:.6f}", "-i", str(video),
                "-frames:v", "1", "-vf", f"scale={WIDTH}:{HEIGHT}", "-threads", "1",
                "-c:v", "png", "-f", "image2pipe", "-",
            ])
            source = Image.open(BytesIO(data)).convert("RGB")
            for column, version in enumerate(("baseline", "candidate")):
                frame = source.copy()
                marks = ImageDraw.Draw(frame)
                for point in frames[clip, stamp]:
                    if point["version"] != version:
                        continue
                    x, y = [int(point[k]) for k in ("expected_x_px", "y_px")]
                    color = STYLES[point["outcome"]]
                    actual = point["actual_x_px"]
                    if actual:
                        px = round(float(actual))
                        marks.line((x, y + 5, px, y + 5), fill=color, width=2)
                        marks.ellipse((px - 3, y + 2, px + 3, y + 8), fill=color)
                    else:
                        marks.ellipse((x - 5, y - 5, x + 5, y + 5), outline=color, width=2)
                    marks.line((x - 2, y, x + 2, y), fill="white")
                    marks.line((x, y - 2, x, y + 2), fill="white")
                left, top = 14 + 490 * column, 100 + index * 300
                sheet.paste(frame, (left, top))
                canvas.text((left, top + HEIGHT + 3), f"Source PTS {stamp / 1e6:.3f}s", fill="#cae8f4", font=font)
        sheet.save(output / (clip + "-manual-review.jpg"), quality=94)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("clip_directory", type=Path)
    parser.add_argument("point_results", type=Path)
    parser.add_argument("output_directory", type=Path)
    parser.add_argument("--compare-low-contrast", action="store_true")
    args = parser.parse_args()
    args.output_directory.mkdir(parents=True, exist_ok=True)
    titles = ("Standard curve overlay", "Local contrast overlay") if args.compare_low_contrast else (
        "Previous straight-line overlay", "Curve overlay",
    )
    render(args.clip_directory, args.point_results, args.output_directory, titles)
