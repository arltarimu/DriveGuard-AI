"""Analyze local video frames with the packaged DriveGuard model."""
import argparse
from collections import Counter
from dataclasses import asdict
import json
from pathlib import Path
import statistics
import sys
from time import perf_counter

import cv2
import numpy as np

from pc.ego_motion import EgoMotionReviewer
from pc.freeze import evaluate_freeze, read_observation, video_start_ms
from pc.ground_projection import GroundProjection
from pc.lanes import edge_x, grid_from_bgr, review_lanes
from pc.lighting import GAMMA, measure_lighting
from pc.motion import Detection, MotionReviewer, iou
from pc.yolop import SurfaceReviewer, overlay as overlay_yolop
if sys.platform == "win32":
    import tensorflow as tf
    Interpreter = tf.lite.Interpreter
else:
    from ai_edge_litert.interpreter import Interpreter

MODEL = Path(__file__).resolve().parents[1] / "app/src/main/assets/efficientdet-lite0.tflite"
CLASSES = {0: "PERSON", 1: "BICYCLE", 2: "CAR", 3: "MOTORCYCLE", 5: "BUS", 7: "TRUCK", 9: "LIGHT"}
SIDE = 320


def postprocess(boxes, labels, scores, count, threshold):
    detections = []
    for b, label, score in zip(boxes[:count], labels[:count], scores[:count]):
        if not np.isfinite(label) or not np.isfinite(score) or not threshold <= score <= 1:
            continue
        kind = CLASSES.get(int(label))
        if kind is None or not np.isfinite(b).all():
            continue
        ymin, xmin, ymax, xmax = map(float, np.clip(b, 0, 1))
        if xmin < xmax and ymin < ymax:
            detections.append(Detection(kind, float(score), (xmin, ymin, xmax, ymax)))
    return detections


def visibility(rgb):
    return measure_lighting(rgb)[0]


class Detector:
    def __init__(self, model, threads):
        self.runtime = Interpreter(model_path=str(model), num_threads=threads)
        self.runtime.allocate_tensors()
        input_tensor, = self.runtime.get_input_details()
        outputs = self.runtime.get_output_details()
        expected = [(1, 25, 4), (1, 25), (1, 25), (1,)]
        if tuple(input_tensor["shape"]) != (1, SIDE, SIDE, 3) or input_tensor["dtype"] != np.uint8:
            raise ValueError("Expected the EfficientDet Lite0 UINT8 input.")
        if [tuple(t["shape"]) for t in outputs] != expected or any(t["dtype"] != np.float32 for t in outputs):
            raise ValueError("Unexpected EfficientDet Lite0 output tensors.")
        self.input_index = input_tensor["index"]
        self.outputs = [t["index"] for t in outputs]

    def infer(self, image, threshold, low_light_gamma=False):
        resized = cv2.resize(image, (SIDE, SIDE), interpolation=cv2.INTER_LINEAR)
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB)
        quality, reason = measure_lighting(rgb)
        use_gamma = low_light_gamma and quality == "LOW_LIGHT"
        model_rgb = cv2.LUT(rgb, GAMMA) if use_gamma else rgb
        self.runtime.set_tensor(self.input_index, model_rgb[None])
        start = perf_counter()
        self.runtime.invoke()
        model_ms = (perf_counter() - start) * 1000
        boxes, labels, scores, count = (self.runtime.get_tensor(t)[0] for t in self.outputs)
        detections = postprocess(boxes, labels, scores, min(max(int(count), 0), 25), threshold)
        return detections, model_ms, quality, reason, "gamma_0.7" if use_gamma else "raw"


def map_to_frame(detections, region):
    left, top, right, bottom = region
    width, height = right - left, bottom - top
    return [
        Detection(d.label, d.score, (left + d.box[0] * width, top + d.box[1] * height,
                                     left + d.box[2] * width, top + d.box[3] * height))
        for d in detections
    ]


def source_crop(frame, bounds):
    height, width = frame.shape[:2]
    left, top, right, bottom = (round(v * scale) for v, scale in zip(bounds, (width, height, width, height)))
    if right - left < 2 or bottom - top < 2:
        raise ValueError("The selected region is narrower than two source pixels.")
    return frame[top:bottom, left:right], (left / width, top / height, right / width, bottom / height)


def analyze_frame(model, frame, args):
    if args.roi is None:
        return (*model.infer(frame, args.threshold, args.low_light_gamma), None)
    crop, region = source_crop(frame, args.roi)
    detections, elapsed, quality, reason, preprocessing = model.infer(
        crop, args.threshold, args.low_light_gamma)
    return map_to_frame(detections, region), elapsed, quality, reason, preprocessing, region


def additional_roi_detections(reference, candidates, region):
    left, top, right, bottom = region
    # A box touching an artificial crop edge may represent only a fragment of an object.
    visible = [d for d in candidates if not ((left > 0 and d.box[0] <= 0.01) or
                                            (top > 0 and d.box[1] <= 0.01) or
                                            (right < 1 and d.box[2] >= 0.99) or
                                            (bottom < 1 and d.box[3] >= 0.99))]
    added = []
    for detection in sorted(map_to_frame(visible, region), key=lambda d: d.score, reverse=True):
        if not any(d.label == detection.label and iou(d.box, detection.box) >= 0.5
                   for d in (*reference, *added)):
            added.append(detection)
    return added


def serialize_detections(detections):
    return [{"class": d.label, "score": d.score, "box": d.box} for d in detections]


def annotate(frame, detections, lane=None, *, box_color=(90, 220, 170)):
    height, width = frame.shape[:2]
    if lane is not None:
        if lane.status == "BOUNDARIES_OBSERVED":
            left, right = lane.left, lane.right
            top = max(left.top[1], right.top[1])
            bottom = min(left.bottom[1], right.bottom[1])
            polygon = np.array([(round(edge_x(side, y) * (width - 1)), round(y * (height - 1)))
                                for side, y in ((left, top), (right, top), (right, bottom), (left, bottom))],
                               dtype=np.int32)
            left_edge, top_edge, w, h = cv2.boundingRect(polygon)
            zone = frame[top_edge:top_edge+h, left_edge:left_edge+w]
            tint = zone.copy()
            cv2.fillConvexPoly(tint, polygon - (left_edge, top_edge), (150, 175, 35))
            cv2.addWeighted(tint, 0.23, zone, 0.77, 0, zone)
        for boundary in (lane.left, lane.right):
            if boundary is None:
                continue
            top, bottom = (tuple(round(v * d) for v, d in zip(point, (width - 1, height - 1)))
                           for point in (boundary.top, boundary.bottom))
            color = (55, 210, 250) if boundary.color == "YELLOW" else (240, 245, 245)
            cv2.line(frame, top, bottom, color, 2, cv2.LINE_AA)
    for detection in detections:
        x0, y0, x1, y1 = (int(v * d) for v, d in zip(detection.box, (width, height, width, height)))
        cv2.rectangle(frame, (x0, y0), (x1, y1), box_color, 2)
        cv2.putText(frame, f"{detection.label} {detection.score:.0%}", (x0, max(18, y0 - 4)),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.48, box_color, 2)


def run(args):
    roi_review = getattr(args, "roi_review", None)
    if roi_review is not None and args.roi is not None:
        raise ValueError("ROI review requires the full-frame baseline.")
    observation_path = getattr(args, "road_observation", None)
    start_utc = getattr(args, "video_start_utc", None)
    if (observation_path is None) != (start_utc is None):
        raise ValueError("Provide both a road observation and the video's start time.")
    intrinsics_path = getattr(args, "intrinsics", None)
    ground_path = getattr(args, "ground_report", None)
    if (intrinsics_path is None) != (ground_path is None):
        raise ValueError("Provide both camera intrinsics and a ground validation report.")
    if ground_path is not None and args.roi is not None:
        raise ValueError("Ground projection requires full-frame inference.")
    yolop_path = getattr(args, "yolop_model", None)
    ncnn_files = getattr(args, "yolop_ncnn", None)
    if yolop_path is None and ncnn_files is not None:
        raise ValueError("NCNN comparison requires a YOLOP ONNX model.")
    if yolop_path is not None and args.roi is not None:
        raise ValueError("YOLOP review requires full-frame visibility analysis.")
    paths = [p.resolve() for p in (args.input, args.output, args.model, args.preview, observation_path,
                                  intrinsics_path, ground_path, yolop_path, *(ncnn_files or ())) if p]
    if len(set(paths)) != len(paths):
        raise ValueError("Input, model, calibration, observation and output paths must be distinct.")
    road = read_observation(observation_path) if observation_path is not None else None
    video_utc_ms = video_start_ms(start_utc) if start_utc is not None else None
    ground = GroundProjection(intrinsics_path, ground_path) if ground_path is not None else None
    ground_counts = Counter()
    surfaces = SurfaceReviewer(yolop_path, *(ncnn_files or ()), threads=args.threads) if yolop_path else None
    surface_status = Counter()
    surface_times = {"onnxRuntime": [], "ncnn": []}
    surface_agreement = {"drivableAgreementIou": [], "lanesAgreementIou": []}
    freeze_counts = Counter()
    ego_motion = EgoMotionReviewer() if getattr(args, "ego_motion_review", False) else None
    if ego_motion is not None and args.roi is not None:
        raise ValueError("Background motion review needs full-frame object masks.")
    ego_status = Counter()
    ego_times = []
    world_model = getattr(args, "world_model", False)
    motion = MotionReviewer() if world_model or ego_motion is not None or getattr(args, "motion_review", False) else None
    motion_counts = Counter()
    capture = cv2.VideoCapture(str(args.input), cv2.CAP_FFMPEG)
    if not capture.isOpened():
        capture.release()
        raise ValueError("Cannot open the input video.")
    writer = None
    observations = Counter()
    times = []
    lane_times = []
    lane_observations = Counter()
    analyzed = 0
    frame_index = 0
    next_due_ms = 0.0
    previous_ms = -1.0
    start = perf_counter()
    try:
        model = Detector(args.model, args.threads)
        with args.output.open("x", encoding="utf-8") as output:
            while not args.max_frames or analyzed < args.max_frames:
                ok, frame = capture.read()
                if not ok:
                    break
                source_ms = capture.get(cv2.CAP_PROP_POS_MSEC)
                if not np.isfinite(source_ms) or source_ms < 0 or (frame_index and source_ms <= previous_ms):
                    raise ValueError(f"Source timestamp unavailable or non-increasing at frame {frame_index}.")
                previous_ms = source_ms
                if source_ms + 0.001 >= next_due_ms:
                    if ground is not None:
                        ground.verify_frame(frame)
                    detected, model_ms, quality, reason, preprocessing, region = analyze_frame(model, frame, args)
                    times.append(model_ms)
                    observations.update(d.label for d in detected)
                    row = dict(schema=1, source="pc_replay", sourceTimeUs=round(source_ms * 1000),
                               frameIndex=frame_index, modelMs=round(model_ms, 3), visibility=quality,
                               lightingReason=reason, preprocessing=preprocessing, roi=region,
                               detections=serialize_detections(detected))
                    extra = []
                    if roi_review is not None:
                        crop, review_region = source_crop(frame, roi_review)
                        review_ms = None
                        status = "VISIBILITY_LIMITED"
                        if quality == "NORMAL":
                            candidates, review_ms, _, _, _ = model.infer(crop, args.threshold)
                            extra = additional_roi_detections(detected, candidates, review_region)
                            status = "ANALYZED"
                        row["roiReview"] = dict(status=status, bounds=review_region,
                                                modelMs=None if review_ms is None else round(review_ms, 3),
                                                additionalCount=len(extra),
                                                detections=serialize_detections(detected + extra))
                    if ground is not None:
                        row["groundReportSha256"] = ground.digest
                        for entry, detection in zip(row["detections"], detected):
                            entry["groundPlane"] = ground.estimate(detection, quality)
                            ground_counts[entry["groundPlane"]["status"]] += 1
                    masks = None
                    if surfaces is not None:
                        if quality == "NORMAL":
                            masks, surface_row = surfaces.estimate(frame)
                            for runtime, times_for_runtime in surface_times.items():
                                if runtime in surface_row:
                                    times_for_runtime.append(surface_row[runtime]["modelMs"])
                            for key, overlaps in surface_agreement.items():
                                if surface_row.get(key) is not None:
                                    overlaps.append(surface_row[key])
                        else:
                            surface_row = {"status": "VISIBILITY_LIMITED"}
                        surface_status[surface_row["status"]] += 1
                        row["yolopSurfaces"] = surface_row
                    lane = None
                    if world_model or getattr(args, "lanes", False):
                        lane_start = perf_counter()
                        grid = grid_from_bgr(frame)
                        lane_quality = quality if region is None and quality != "NORMAL" else visibility(grid)
                        lane = review_lanes(grid, lane_quality)
                        elapsed = (perf_counter() - lane_start) * 1000
                        lane_times.append(elapsed)
                        lane_observations[lane.status] += 1
                        row.update(lane=asdict(lane), laneMs=round(elapsed, 3))
                    freeze_level = None
                    if road is not None and video_utc_ms is not None:
                        freeze_level, reason = evaluate_freeze(road, video_utc_ms + row["sourceTimeUs"] // 1000)
                        freeze_counts[freeze_level] += 1
                        row["freeze"] = {"level": freeze_level, "reason": reason}
                    if motion is not None:
                        tracks, candidates = motion.process(row["sourceTimeUs"], detected, quality)
                        row.update(tracks=tracks, candidates=candidates)
                        motion_counts.update(cue["type"] for cue in candidates)
                        if ego_motion is not None:
                            ego_start = perf_counter()
                            ego_result = ego_motion.process(row["sourceTimeUs"], frame, tracks, quality)
                            ego_times.append((perf_counter() - ego_start) * 1000)
                            ego_status[ego_result["status"]] += 1
                            row["egoMotion"] = ego_result
                    if world_model:
                        row.update(worldCoordinates="NORMALIZED_IMAGE", worldInput="MP4_REPLAY")
                    output.write(json.dumps(row, allow_nan=False) + "\n")
                    if args.preview is not None:
                        if writer is None:
                            writer = cv2.VideoWriter(str(args.preview), cv2.VideoWriter_fourcc(*"mp4v"),
                                                     args.fps, (frame.shape[1], frame.shape[0]))
                            if not writer.isOpened():
                                raise ValueError("Cannot create the output preview.")
                        if masks is not None:
                            overlay_yolop(frame, masks)
                        annotate(frame, detected, lane if surfaces is None else None)
                        if extra:
                            annotate(frame, extra, box_color=(110, 175, 255))
                        if freeze_level in ("WATCH", "ELEVATED"):
                            cv2.putText(frame, f"FREEZE CONDITIONS: {freeze_level}", (12, 32),
                                        cv2.FONT_HERSHEY_SIMPLEX, 0.65, (45, 180, 250), 2)
                        writer.write(frame)
                    analyzed += 1
                    next_due_ms = (int((source_ms + 0.001) * args.fps / 1000) + 1) * 1000 / args.fps
                frame_index += 1
    finally:
        capture.release()
        if writer is not None:
            writer.release()
    if not analyzed:
        raise ValueError("The input did not yield any video frames.")
    summary = dict(analyzed_frames=analyzed, detection_observations=dict(observations),
                   median_model_ms=round(statistics.median(times), 3),
                   p95_model_ms=round(float(np.percentile(times, 95)), 3),
                   elapsed_seconds=round(perf_counter() - start, 3))
    if lane_times:
        summary.update(lane_observations=dict(lane_observations),
                       median_lane_ms=round(statistics.median(lane_times), 3),
                       p95_lane_ms=round(float(np.percentile(lane_times, 95)), 3))
    if surfaces is not None:
        summary["yolop_surfaces"] = {
            "status_counts": dict(surface_status),
            "timing_ms": {key: {"p50": round(statistics.median(values), 3),
                                "p95": round(float(np.percentile(values, 95)), 3)}
                          for key, values in surface_times.items() if values},
            "median_mask_agreement": {key: statistics.median(values)
                                      for key, values in surface_agreement.items() if values},
        }
    if ground is not None:
        summary["ground_projection"] = {"report_sha256": ground.digest,
                                        "held_out_marker_max_error_m": ground.held_out_max_m,
                                        "observations": dict(ground_counts)}
    if freeze_counts:
        summary["freeze_observations"] = dict(freeze_counts)
    if ego_motion is not None:
        summary["ego_motion_review"] = {"status_counts": dict(ego_status),
                                        "p50_ms": round(statistics.median(ego_times), 3),
                                        "p95_ms": round(float(np.percentile(ego_times, 95)), 3)}
    if motion is not None:
        summary["motion_candidate_observations"] = dict(motion_counts)
    return summary


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--preview", type=Path, help="Optional sampled annotated MP4, without audio")
    parser.add_argument("--low-light-gamma", action="store_true",
                        help="Compare a non-generative gamma correction in low-light frames")
    parser.add_argument("--lanes", action="store_true", help="Review daylight lane markings in full-frame coordinates")
    parser.add_argument("--roi", nargs=4, type=float, metavar=("LEFT", "TOP", "RIGHT", "BOTTOM"),
                        help="Run inference on a normalized source crop and map boxes back to the source frame")
    parser.add_argument("--roi-review", nargs=4, type=float, metavar=("LEFT", "TOP", "RIGHT", "BOTTOM"),
                        help="Offline comparison of full frame plus a normalized source crop")
    parser.add_argument("--world-model", action="store_true", help="Export synchronized object tracks and lane observations")
    parser.add_argument("--ego-motion-review", action="store_true", help="Record optical-flow background motion diagnostics")
    parser.add_argument("--motion-review", action="store_true", help="Add track IDs and image-space review candidates")
    parser.add_argument("--road-observation", type=Path, help="Local JSON with time-bounded road observations")
    parser.add_argument("--video-start-utc", help="ISO 8601 recording start with an explicit time-zone offset")
    parser.add_argument("--yolop-model", type=Path, help="Verified YOLOP ONNX model for optional surface review")
    parser.add_argument("--yolop-ncnn", type=Path, nargs=2, metavar=("PARAM", "WEIGHTS"),
                        help="Compare the pinned NCNN export to the 640×640 ONNX graph")
    parser.add_argument("--intrinsics", type=Path, help="Pinhole intrinsics for the fixed camera setup")
    parser.add_argument("--ground-report", type=Path, help="Passing planar calibration for that setup")
    parser.add_argument("--model", type=Path, default=MODEL)
    parser.add_argument("--fps", type=float, default=5.0, help="Sampling frequency in source time")
    parser.add_argument("--threshold", type=float, default=0.45)
    parser.add_argument("--threads", type=int, default=2)
    parser.add_argument("--max-frames", type=int, default=0, help="0 processes the entire input")
    args = parser.parse_args()
    if not 0.1 <= args.fps <= 60 or not 0 <= args.threshold <= 1 or not 1 <= args.threads <= 16 or args.max_frames < 0:
        parser.error("Invalid fps, threshold, threads or frame limit.")
    for bounds in (args.roi, args.roi_review):
        if bounds is None:
            continue
        left, top, right, bottom = bounds
        if not (0 <= left < right <= 1 and 0 <= top < bottom <= 1):
            parser.error("ROI coordinates must form a rectangle inside [0, 1].")
    if args.preview is not None and args.preview.exists():
        parser.error("Preview path already exists.")
    try:
        print(json.dumps(run(args), indent=2))
    except (OSError, RuntimeError, ValueError, KeyError, TypeError, cv2.error, np.linalg.LinAlgError) as error:
        print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
