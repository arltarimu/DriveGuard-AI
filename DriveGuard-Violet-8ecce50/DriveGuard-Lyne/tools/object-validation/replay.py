"""Run local Lyne TFLite weights on video and decode with the Android Kotlin implementation."""
from __future__ import annotations

import argparse
import hashlib
import json
from importlib.metadata import version
from pathlib import Path
import subprocess
from time import perf_counter_ns

from ai_edge_litert.interpreter import Interpreter
import cv2
import numpy as np


def percentiles(values):
    return {f"p{p}": round(float(np.percentile(values, p)), 3) for p in (50, 95)}


def file_sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def input_tensor(bgr, detail):
    _, height, width, _ = detail["shape"]
    rgb = cv2.cvtColor(cv2.resize(bgr, (int(width), int(height))), cv2.COLOR_BGR2RGB)
    dt = detail["dtype"]
    if dt == np.uint8:
        return rgb[None]
    norm = rgb.astype(np.float32) / np.float32(255)
    if dt == np.float32:
        return norm[None]
    scale, zero = detail["quantization"]
    if dt != np.int8 or scale <= 0:
        raise ValueError(f"Unsupported input tensor contract: {dt}, {scale}")
    return np.clip(np.floor(norm / scale + 0.5) + zero, -128, 127).astype(np.int8)[None]


def float_tensor(tensor, detail):
    if tensor.dtype == np.float32:
        return tensor.astype(">f4")
    scale, zero = detail["quantization"]
    if tensor.dtype not in (np.int8, np.uint8) or scale <= 0:
        raise ValueError(f"Unsupported output tensor contract: {tensor.dtype}, {scale}")
    return ((tensor.astype(np.float32) - zero) * scale).astype(">f4")


def hits(line):
    if not line:
        raise RuntimeError("Kotlin decoder exited before returning a result")
    for item in line.strip().split(";"):
        if item:
            name, score, *box = item.split(",")
            yield {"class": name, "score": float(score), "box": list(map(float, box))}


def spans(width,tiles,triple=False):
    if triple:
        side=round(width*.44)
        mid=(width-side)//2
        return [(0,side),(mid,mid+side),(width-side,width)]
    part = round(width*.6)
    return [(0,part),(width-part,width)] if tiles else [(0,width)]


def restore_tiles(hits,x0,x1,width):
    if x0==0 and x1==width:
        return hits
    result = []
    for hit in hits:
        l,t,r,b = hit["box"]
        if (x0>0 and l<=.01) or (x1<width and r>=.99):
            continue
        result.append(dict(hit,box=[(x0+l*(x1-x0))/width,t,(x0+r*(x1-x0))/width,b]))
    return result


def suppress(hits):
    def overlap(a,b):
        x,y,r,s = a
        u,v,w,z = b
        inter = max(0,min(r,w)-max(x,u))*max(0,min(s,z)-max(y,v))
        return inter/((r-x)*(s-y)+(w-u)*(z-v)-inter)
    output = []
    for hit in sorted(hits,key=lambda h:-h["score"]):
        if not any(other["class"]==hit["class"] and overlap(other["box"],hit["box"])>.45
                   for other in output):
            output.append(hit)
    return output


def replay(args):
    model = Interpreter(model_path=str(args.model), num_threads=args.threads)
    model.allocate_tensors()
    inp, = model.get_input_details()
    out, = model.get_output_details()
    if inp["shape"].size != 4 or inp["shape"][0] != 1 or inp["shape"][3] != 3:
        raise ValueError("Expected one NHWC RGB tensor")
    if out["shape"].size != 3 or out["shape"][0] != 1:
        raise ValueError("Expected a batch-one raw YOLO output tensor")
    _, height, width, _ = inp["shape"]
    _, axis1, axis2 = out["shape"]
    classes = [line for line in args.labels.read_text().splitlines() if line.strip() and not line.lstrip().startswith("#")]
    if min(axis1, axis2) != len(classes) + 4:
        raise ValueError("Label count and raw YOLO output shape differ")
    command = [
        "java", "-cp", args.decoder_classpath, "com.lyne.adas.l1.inference.DecodeObjectsKt",
        str(args.labels), str(height), str(width), str(axis1), str(axis2), str(args.threshold), "50",
    ]
    cap = cv2.VideoCapture(str(args.video))
    if not cap.isOpened():
        raise ValueError(f"Cannot open {args.video}")
    frames, inference, pipeline = 0, [], []
    next_ms = args.start_ms
    last_ms = -1
    try:
        if args.start_ms:
            cap.set(cv2.CAP_PROP_POS_MSEC, args.start_ms)
        with subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as decoder, args.output.open("w") as output:
            try:
                while frames < args.max_frames:
                    ok, image = cap.read()
                    if not ok:
                        break
                    pts_ms = round(cap.get(cv2.CAP_PROP_POS_MSEC), 3)
                    if pts_ms <= last_ms:
                        raise ValueError("Video did not provide increasing presentation time")
                    last_ms = pts_ms
                    if pts_ms < next_ms:
                        continue
                    next_ms += (int((pts_ms - next_ms) // args.step_ms) + 1) * args.step_ms
                    start = perf_counter_ns()
                    merged = []
                    invoke_ns = 0
                    for x0,x1 in spans(image.shape[1],args.tiles,args.triple):
                        tile = image[:,x0:x1]
                        frame = tile
                        if args.letterbox or args.tiles:
                            ih,iw = tile.shape[:2]
                            ratio = min(width/iw,height/ih)
                            rw,rh = round(iw*ratio),round(ih*ratio)
                            left,top = int(width-rw)//2,int(height-rh)//2
                            frame = np.full((height,width,3),114,np.uint8)
                            frame[top:top+rh,left:left+rw] = cv2.resize(tile,(rw,rh))
                        model.set_tensor(inp["index"], input_tensor(frame, inp))
                        before_invoke = perf_counter_ns()
                        model.invoke()
                        invoke_ns += perf_counter_ns() - before_invoke
                        data = float_tensor(model.get_tensor(out["index"]), out)
                        decoder.stdin.write(b"\x01" + data.tobytes())
                        decoder.stdin.flush()
                        detections = list(hits(decoder.stdout.readline().decode("utf-8")))
                        if args.letterbox or args.tiles:
                            mapped = []
                            for hit in detections:
                                a,b,c,d = hit["box"]
                                a,c = max(0.,(a*width-left)/rw),min(1.,(c*width-left)/rw)
                                b,d = max(0.,(b*height-top)/rh),min(1.,(d*height-top)/rh)
                                if a<c and b<d:
                                    mapped.append(dict(hit,box=[float(x) for x in (a,b,c,d)]))
                            detections = mapped
                        merged.extend(restore_tiles(detections,x0,x1,image.shape[1]))
                    detections = suppress(merged) if args.tiles else merged
                    elapsed_ns = perf_counter_ns() - start
                    inference.append(invoke_ns / 1e6)
                    pipeline.append(elapsed_ns / 1e6)
                    row = dict(pts_ms=pts_ms, width=image.shape[1], height=image.shape[0], detections=detections)
                    output.write(json.dumps(row, allow_nan=False) + "\n")
                    frames += 1
                decoder.stdin.close()
                if decoder.wait() != 0:
                    raise RuntimeError("Kotlin decoder returned an error")
            except BaseException:
                if decoder.poll() is None:
                    decoder.terminate()
                raise
        if not frames:
            raise ValueError("No video frames were processed")
    finally:
        cap.release()
    return {
        "video": args.video.name,
        "video_sha256": file_sha256(args.video),
        "model": args.model.name,
        "model_sha256": file_sha256(args.model),
        "litert_version": version("ai-edge-litert"),
        "threads": args.threads,
        "letterbox": args.letterbox or args.tiles,
        "tiles": args.tiles,
        "triple": args.triple,
        "start_ms": args.start_ms,
        "step_ms": args.step_ms,
        "score_threshold": args.threshold,
        "raw_candidate_threshold": round(args.threshold * 0.65, 4),
        "input_shape": inp["shape"].tolist(),
        "output_shape": out["shape"].tolist(),
        "input_type": str(np.dtype(inp["dtype"])),
        "output_type": str(np.dtype(out["dtype"])),
        "frames": frames,
        "timed_frames_excluding_initial_frame": max(0, frames - 1),
        "invoke_ms": percentiles(inference[1:]) if frames > 1 else None,
        "pc_pipeline_without_decode_ms": percentiles(pipeline[1:]) if frames > 1 else None,
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("video", type=Path)
    p.add_argument("--model", type=Path, required=True)
    p.add_argument("--labels", type=Path, required=True)
    p.add_argument("--decoder-classpath", required=True)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--triple",action="store_true")
    p.add_argument("--tiles", action="store_true")
    p.add_argument("--letterbox", action="store_true")
    p.add_argument("--threads", type=int, default=2)
    p.add_argument("--start-ms", type=int, default=0)
    p.add_argument("--step-ms", type=int, default=250)
    p.add_argument("--max-frames", type=int, default=60)
    p.add_argument("--threshold", type=float, default=0.40)
    args = p.parse_args()
    args.tiles = args.tiles or args.triple
    if min(args.threads, args.step_ms, args.max_frames) < 1 or args.start_ms < 0 or not 0 < args.threshold <= 1:
        p.error("Threads, step, and max-frames must be positive and threshold must be between 0 and 1")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    print(json.dumps(replay(args), indent=2))


if __name__ == "__main__":
    main()
