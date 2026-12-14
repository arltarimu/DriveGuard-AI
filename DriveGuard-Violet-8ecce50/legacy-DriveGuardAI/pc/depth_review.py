"""Review relative depth in local MP4s using pinned public Depth Anything V2 Small exports."""

import argparse
import hashlib
import json
import math
from pathlib import Path
from time import perf_counter

import cv2
import numpy as np

MODELS = {
    "afb6a5c28f3b6bf1618c6e43f02073ef9dfdc70e937502d51603e57b0a1df10c": "FP32",
    "2df6223f206b5164e21f664ace61dabeb9bb6a49b8b5a3e00510b4807d0f5b04": "FP16",
    "01aa7a23de3f4a0ee1a2bb9997e6918104c85a9f95dea46d27b9b3fb0c6b9001": "INT8",
    "fcf51f1b230362b28690bb9d1809bf0431f29cad20534e3f589bd7285547f20d": "UINT8",
}
MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)


def camera_tensor(frame, size):
    height, width = frame.shape[:2]
    if min(width, height) < 2:
        raise ValueError("Invalid source frame size.")
    # Keep aspect ratio by selecting the scale closest to the source size,
    # matching the DPT preprocessor with dimensions divisible by 14.
    scale_width, scale_height = size / width, size / height
    factor = scale_width if abs(1 - scale_width) < abs(1 - scale_height) else scale_height
    new_width, new_height = (max(14, 14 * round(dimension * factor / 14))
                             for dimension in (width, height))
    if max(new_width, new_height) > 1536:
        raise ValueError("Video aspect ratio exceeds the depth input size limit.")
    scaled = cv2.resize(frame, (new_width, new_height), interpolation=cv2.INTER_CUBIC)
    rgb = scaled[:, :, ::-1].astype(np.float32) / 255
    return np.ascontiguousarray(((rgb - MEAN) / STD).transpose(2, 0, 1)[None])


def display_normalize(depth):
    if depth.ndim != 2 or depth.size == 0 or not np.isfinite(depth).all():
        raise ValueError("Relative-depth model returned an invalid map.")
    lo, hi = np.percentile(depth, (2, 98))
    if hi - lo <= 1e-8:
        raise ValueError("Relative-depth model returned a flat map.")
    return np.clip((depth - lo) / (hi - lo), 0, 1)


def open_model(path, threads):
    try:
        import onnxruntime as ort
    except ImportError as error:
        raise ValueError("Install pc/requirements-depth.txt to enable the offline depth tool.") from error
    with path.open("rb") as source:
        digest = hashlib.file_digest(source, "sha256").hexdigest()
    if digest not in MODELS:
        raise ValueError(f"{path} is not a verified Depth Anything V2 Small export.")
    variant = MODELS[digest]
    options = ort.SessionOptions()
    options.intra_op_num_threads = threads
    options.inter_op_num_threads = 1
    # The basic optimizer avoids an invalid layer-normalization fusion in this
    # specific FP16 export on ONNX Runtime 1.23.2 CPU.
    if variant == "FP16":
        options.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    try:
        session = ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])
    except Exception as error:
        raise ValueError(f"{variant} cannot load in ONNX Runtime CPU: {error}") from error
    tensor, = session.get_inputs()
    output, = session.get_outputs()
    if (tensor.name != "pixel_values" or tensor.type not in {"tensor(float)", "tensor(float16)"}
            or output.name != "predicted_depth"):
        raise ValueError("Unexpected Depth Anything input or output contract.")
    dtype = np.float16 if tensor.type == "tensor(float16)" else np.float32
    return variant, digest, session, dtype


def infer(session, tensor, dtype):
    start = perf_counter()
    try:
        output, = session.run(["predicted_depth"], {"pixel_values": tensor.astype(dtype, copy=False)})
    except Exception as error:
        raise RuntimeError(f"ONNX Runtime could not evaluate the depth frame: {error}") from error
    elapsed = (perf_counter() - start) * 1000
    if output.shape != (1, *tensor.shape[-2:]):
        raise ValueError("Depth output no longer matches the input grid.")
    return display_normalize(output[0].astype(np.float32, copy=False)), elapsed


def draw_preview(frame, relative, time_us, variant, size):
    left = cv2.resize(frame, size, interpolation=cv2.INTER_AREA)
    shades = cv2.resize(relative, size, interpolation=cv2.INTER_LINEAR)
    right = cv2.applyColorMap(np.rint(shades * 255).astype(np.uint8), cv2.COLORMAP_INFERNO)
    preview = np.hstack((left, right))
    cv2.rectangle(preview, (0, 0), (preview.shape[1], 42), (15, 26, 32), -1)
    cv2.putText(preview, f"{time_us / 1e6:.2f}s  |  Relative depth {variant}  |  No metric scale",
                (12, 28), cv2.FONT_HERSHEY_SIMPLEX, 0.59, (240, 245, 245), 1, cv2.LINE_AA)
    return preview


def run(args):
    paths = [p.resolve() for p in [args.input, args.output, *args.model, args.preview] if p]
    if len(set(paths)) != len(paths):
        raise ValueError("Use different input, model and output paths.")
    if args.output.exists() or (args.preview is not None and args.preview.exists()):
        raise ValueError("Output already exists. Use a new path.")
    models = [open_model(path, args.threads) for path in args.model]
    if len({variant for variant, *_ in models}) != len(models):
        raise ValueError("Choose each verified model variant at most once.")
    if len(models) > 1 and models[0][0] != "FP32":
        raise ValueError("Provide the FP32 model first for a variant comparison.")

    capture = cv2.VideoCapture(str(args.input), cv2.CAP_FFMPEG)
    writer = None
    elapsed_by_model = {model[0]: [] for model in models}
    differences = {model[0]: [] for model in models[1:]}
    due_us, previous_us, analyzed = 0, -1, 0
    sample_interval = 1_000_000 / args.fps
    try:
        if not capture.isOpened():
            raise ValueError("Cannot open the input video.")
        with args.output.open("x", encoding="utf-8") as out:
            frame_index = 0
            while analyzed < args.max_frames:
                decoded, frame = capture.read()
                if not decoded:
                    break
                timestamp = capture.get(cv2.CAP_PROP_POS_MSEC)
                time_us = round(timestamp * 1000) if math.isfinite(timestamp) else -1
                if time_us < 0 or time_us <= previous_us:
                    raise ValueError(f"Invalid source timestamp on frame {frame_index}.")
                previous_us = time_us
                if time_us >= due_us:
                    tensor = camera_tensor(frame, args.input_size)
                    estimates = {}
                    reference = None
                    for variant, digest, session, dtype in models:
                        normalized, elapsed_ms = infer(session, tensor, dtype)
                        elapsed_by_model[variant].append(elapsed_ms)
                        metric = {"modelSha256": digest, "inferenceMs": round(elapsed_ms, 3)}
                        if reference is None:
                            reference = normalized
                        else:
                            error = float(np.mean(np.abs(normalized - reference)))
                            differences[variant].append(error)
                            metric["normalizedMaeVsFp32"] = error
                        estimates[variant] = metric
                    row = {"schema": 1, "frameIndex": frame_index, "sourceTimeUs": time_us,
                           "units": "FRAME_RELATIVE", "inputShape": list(tensor.shape),
                           "estimates": estimates}
                    if args.preview is not None:
                        width, height = frame.shape[1], frame.shape[0]
                        half_width = min(640, width)
                        half_height = max(2, 2 * round(height * half_width / width / 2))
                        size = (half_width, half_height)
                        if writer is None:
                            writer = cv2.VideoWriter(str(args.preview), cv2.VideoWriter_fourcc(*"mp4v"),
                                                     args.fps, (half_width * 2, half_height))
                            if not writer.isOpened():
                                raise ValueError("Cannot create the preview.")
                        writer.write(draw_preview(frame, reference, time_us, models[0][0], size))
                    out.write(json.dumps(row, allow_nan=False) + "\n")
                    analyzed += 1
                    due_us = (int(time_us / sample_interval) + 1) * sample_interval
                frame_index += 1
    finally:
        capture.release()
        if writer is not None:
            writer.release()

    if not analyzed:
        raise ValueError("No frames were analyzed.")
    return {"analyzedFrames": analyzed, "runtime": "ONNX Runtime CPU", "threads": args.threads,
            "variants": {variant: {"p50Ms": float(np.percentile(times, 50)),
                                   "p95Ms": float(np.percentile(times, 95)),
                                   "meanNormalizedMaeVsFp32": float(np.mean(differences[variant]))
                                   if variant in differences else None}
                         for variant, times in elapsed_by_model.items()}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path)
    parser.add_argument("--model", type=Path, required=True, nargs="+")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--preview", type=Path)
    parser.add_argument("--input-size", type=int, default=518)
    parser.add_argument("--fps", type=float, default=2)
    parser.add_argument("--max-frames", type=int, default=24)
    parser.add_argument("--threads", type=int, default=2)
    args = parser.parse_args()
    if not (140 <= args.input_size <= 518 and args.input_size % 14 == 0
            and 0.1 <= args.fps <= 60 and 1 <= args.max_frames <= 100_000 and 1 <= args.threads <= 16):
        parser.error("Invalid input size, FPS, frame limit or thread count. Use input sizes divisible by 14.")
    try:
        print(json.dumps(run(args), indent=2, allow_nan=False))
    except (OSError, ValueError, RuntimeError, cv2.error) as error:
        parser.exit(1, f"Depth review failed: {error}\n")


if __name__ == "__main__":
    main()
