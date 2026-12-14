"""Render selected scored replay frames and a high-score candidate for visual auditing."""
import argparse
import json
from pathlib import Path

import cv2
from PIL import Image, ImageDraw, ImageFont


def frame_at(path, stamp):
    capture = cv2.VideoCapture(str(path))
    try:
        while True:
            ok, frame = capture.read()
            if not ok:
                raise ValueError(f"No frame at {stamp} ms in {path}")
            pts = round(capture.get(cv2.CAP_PROP_POS_MSEC), 3)
            if pts >= stamp:
                if pts != stamp:
                    raise ValueError(f"PTS mismatch ({pts} != {stamp})")
                return Image.fromarray(cv2.cvtColor(frame, cv2.COLOR_BGR2RGB)).resize((480, 270))
    finally:
        capture.release()


def render(args):
    variants = []
    for label, source in (("320 px", args.full), ("256 px", args.nano)):
        frames = {row["pts_ms"]: row for row in map(json.loads, source.read_text().splitlines())}
        variants.append((label, frames))
    stamps = list(args.pts)
    if args.animal_example:
        _, best_stamp = max(
            (hit["score"], stamp) for _, frames in variants for stamp, row in frames.items()
            for hit in row["detections"] if hit["class"] == "ANIMAL"
        )
        if best_stamp not in stamps:
            stamps.append(best_stamp)
    font = ImageFont.truetype("DejaVuSans.ttf", 13)
    small = ImageFont.truetype("DejaVuSans.ttf", 11)
    poster = Image.new("RGB", (1000, 66 + len(stamps) * 304), "#14222a")
    title = ImageDraw.Draw(poster)
    title.text((16, 12), f"DriveGuard · Lyne | {args.video.name}", font=font, fill="white")
    title.text((16, 37), "PC CPU output · cyan vehicle · green pedestrian · salmon animal · violet two-wheeler",
               font=small, fill="#b4cbd4")
    for index, stamp in enumerate(stamps):
        raw = frame_at(args.video, stamp)
        for col, (variant, frames) in enumerate(variants):
            tile = raw.copy()
            canvas = ImageDraw.Draw(tile)
            for hit in frames[stamp]["detections"]:
                name, score, box = hit["class"], hit["score"], hit["box"]
                color = {"ANIMAL": "#ff8e84", "PEDESTRIAN": "#8ef4c0", "MOTORCYCLE": "#e9baff",
                         "BICYCLE": "#e9baff"}.get(name, "#83d6ee")
                coordinates = [round(n * (480 if i % 2 == 0 else 270)) for i, n in enumerate(box)]
                x, y = coordinates[:2]
                canvas.rectangle(coordinates, outline=color, width=2)
                text = f"{name} {score:.2f}"
                left, top, right, bottom = canvas.textbbox((x, max(1, y - 15)), text, font=small)
                canvas.rectangle((left, top - 1, right + 1, bottom + 1), fill="#1b2830")
                canvas.text((x, max(1, y - 15)), text, font=small, fill=color)
            x, y = 16 + col * 490, 64 + index * 304
            title.text((x, y), f"{variant} · PTS {stamp / 1000:.3f}s", font=font, fill="#cae4eb")
            poster.paste(tile, (x, y + 23))
    poster.save(args.output, quality=92)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("video", type=Path)
    parser.add_argument("full", type=Path)
    parser.add_argument("nano", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--pts", nargs="+", type=float, required=True)
    parser.add_argument("--animal-example", action="store_true")
    render(parser.parse_args())
