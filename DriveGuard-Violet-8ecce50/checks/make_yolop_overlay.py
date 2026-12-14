import cv2
import numpy as np
import onnxruntime as ort
import hashlib
from pathlib import Path

ROOT = Path(r"C:\Users\Administrator\Downloads\DriveGuard-8ecce50-AES\DriveGuard-Violet-8ecce50")
MODEL = ROOT / "yolop-640-640.onnx"
SOURCE = ROOT / "challenge-public.mp4"
OUTPUT = ROOT / "checks" / "challenge-yolop-overlay.mp4"
GIF = ROOT / "checks" / "challenge-yolop-overlay.gif"

if hashlib.sha256(MODEL.read_bytes()).hexdigest() != "cd66a3e0087a7258ae07768cc02cb742eed93865727ae4c9baf969b8fa190696":
    raise RuntimeError("YOLOP model hash mismatch")

session = ort.InferenceSession(str(MODEL), providers=["CPUExecutionProvider"])
cap = cv2.VideoCapture(str(SOURCE))
fps = cap.get(cv2.CAP_PROP_FPS)
writer = cv2.VideoWriter(str(OUTPUT), cv2.VideoWriter_fourcc(*"mp4v"), fps, (640, 360))
if not cap.isOpened() or not writer.isOpened():
    raise RuntimeError("Cannot open source or create output")

frames = []
index = 0

while True:
    ok, frame = cap.read()
    if not ok:
        break
    frame = cv2.resize(frame, (640, 360), interpolation=cv2.INTER_AREA)
    h, w = frame.shape[:2]

    scale = 640 / max(h, w)
    a, b = round(w * scale), round(h * scale)
    x, y = (640 - a) // 2, (640 - b) // 2
    square = np.full((640, 640, 3), 114, np.uint8)
    square[y:y+b, x:x+a] = cv2.resize(frame, (a, b))
    rgb = square[:, :, ::-1].astype(np.float32) / 255.0
    rgb = (rgb - np.array([0.485, 0.456, 0.406])) / np.array([0.229, 0.224, 0.225])
    lane, = session.run(["lane_line_seg"], {"images": rgb.transpose(2, 0, 1)[None].astype(np.float32)})

    mask = (lane[0, 1] > lane[0, 0])[y:y+b, x:x+a].astype(np.uint8)
    mask = cv2.resize(mask, (w, h), interpolation=cv2.INTER_NEAREST)

    soft = cv2.GaussianBlur(mask.astype(np.float32), (5, 5), 0.95) * mask
    depth = np.clip((np.arange(h) / h - 0.38) / 0.53, 0, 1)[:, None]
    alpha = (soft * (0.49 + 0.38 * depth))[:, :, None]
    ink = np.array([255, 137, 207], np.float32) + depth[:, :, None] * np.array([0, -67, -39], np.float32)
    result = np.clip(frame * (1 - alpha) + ink * alpha, 0, 255).astype(np.uint8)

    cv2.rectangle(result, (12, 12), (310, 50), (16, 24, 34), -1)
    cv2.putText(result, "YOLOP lane-mask preview", (22, 38), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (235, 245, 255), 1, cv2.LINE_AA)
    writer.write(result)

    if index % 12 == 0:
        frames.append(cv2.cvtColor(result, cv2.COLOR_BGR2RGB))
    index += 1

cap.release()
writer.release()
if frames:
    from PIL import Image
    pil_frames = [Image.fromarray(frame) for frame in frames]
    pil_frames[0].save(GIF, save_all=True, append_images=pil_frames[1:], duration=400, loop=0, optimize=True)
print(f"Created {OUTPUT} ({index} frames)")
