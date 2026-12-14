"""Optional local YOLOP surface segmentation using pinned public exports."""

from dataclasses import dataclass
import hashlib
from time import perf_counter

import cv2
import numpy as np

ONNX_FILES = {
    "86d6e8b6dfdef195c061e9bcad82d9487bb5ee1ac4a1cf9a3dc4736657a07369": 320,
    "cd66a3e0087a7258ae07768cc02cb742eed93865727ae4c9baf969b8fa190696": 640,
}
NCNN_PARAM = "ff6e042ef50c5ea5dedd240fe8c47ac5a5310e398f74726d17b1381cfda74fa3"
NCNN_BIN = "b12300fe3ecf63c1c81e96b6b6605c52d3c1d69691c6da5636ca7fcc53438208"
MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)


def model_digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def prepare(frame, side):
    height, width = frame.shape[:2]
    scale = side / max(width, height)
    new_width = max(1, round(width * scale))
    new_height = max(1, round(height * scale))
    x, y = (side - new_width) // 2, (side - new_height) // 2
    square = np.full((side, side, 3), 114, dtype=np.uint8)
    square[y:y+new_height, x:x+new_width] = cv2.resize(frame, (new_width, new_height),
                                                       interpolation=cv2.INTER_LINEAR)
    rgb = square[:, :, ::-1].astype(np.float32) / 255
    tensor = np.ascontiguousarray(((rgb - MEAN) / STD).transpose(2, 0, 1))
    return tensor, (slice(y, y + new_height), slice(x, x + new_width))


def foreground(scores, shape, crop):
    if scores.shape != (2, *shape) or not np.isfinite(scores).all():
        raise ValueError("YOLOP returned invalid segmentation scores.")
    return (scores[1] > scores[0])[crop]


def focus_channels(rgb):
    # Pack the four pixel positions of each 2×2 patch as channels before
    # the first convolution in the NCNN export.
    return np.ascontiguousarray(np.concatenate(
        (rgb[:, ::2, ::2], rgb[:, 1::2, ::2], rgb[:, ::2, 1::2], rgb[:, 1::2, 1::2]), axis=0))


@dataclass(frozen=True)
class Surfaces:
    drivable: np.ndarray
    lanes: np.ndarray
    model_ms: float

    def statistics(self):
        return {"modelMs": round(self.model_ms, 3), "maskShape": list(self.drivable.shape),
                "drivableFraction": float(self.drivable.mean()), "laneFraction": float(self.lanes.mean())}


class OnnxSurfaces:
    def __init__(self, path, threads):
        self.digest = model_digest(path)
        self.side = ONNX_FILES.get(self.digest)
        if self.side is None:
            raise ValueError("YOLOP ONNX file does not match a verified upstream export.")
        try:
            import onnxruntime as ort
        except ImportError as error:
            raise ValueError("Install pc/requirements-onnx.txt to review YOLOP.") from error
        options = ort.SessionOptions()
        options.intra_op_num_threads = threads
        options.inter_op_num_threads = 1
        try:
            self.session = ort.InferenceSession(str(path), sess_options=options,
                                                providers=["CPUExecutionProvider"])
        except Exception as error:
            raise ValueError(f"Cannot load YOLOP ONNX: {error}") from error
        tensor, = self.session.get_inputs()
        if tensor.name != "images" or tensor.type != "tensor(float)" or tensor.shape != [1, 3, self.side, self.side]:
            raise ValueError("Unexpected YOLOP ONNX input contract.")

    def estimate(self, tensor, crop):
        start = perf_counter()
        try:
            drive, lane = self.session.run(["drive_area_seg", "lane_line_seg"], {"images": tensor[None]})
        except Exception as error:
            raise ValueError(f"YOLOP ONNX inference failed: {error}") from error
        elapsed = (perf_counter() - start) * 1000
        shape = tensor.shape[-2:]
        return Surfaces(foreground(drive[0], shape, crop), foreground(lane[0], shape, crop), elapsed)


class NcnnSurfaces:
    def __init__(self, parameter_path, weights_path, threads):
        param = parameter_path.read_bytes()
        if hashlib.sha256(param).hexdigest() != NCNN_PARAM or model_digest(weights_path) != NCNN_BIN:
            raise ValueError("NCNN files do not match the reviewed YOLOP port.")
        try:
            import ncnn
        except ImportError as error:
            raise ValueError("Install pc/requirements-ncnn.txt to compare the NCNN export.") from error
        self.ncnn = ncnn
        self.net = ncnn.Net()
        self.net.opt.num_threads = threads
        self.net.opt.use_vulkan_compute = False
        lines = param.decode("utf-8").splitlines()
        # The pinned graph expects a custom focus layer. Feed the same packed
        # tensor directly to its output without modifying the model on disk.
        focused_graph = "\n".join([lines[0], "271 301", "Input input 0 1 583", *lines[4:]]) + "\n"
        if self.net.load_param_mem(focused_graph) != 0 or self.net.load_model(str(weights_path)) != 0:
            raise ValueError("Cannot load the reviewed NCNN model.")

    def estimate(self, tensor, crop):
        start = perf_counter()
        extractor = self.net.create_extractor()
        packed = focus_channels(tensor)
        input_blob = self.ncnn.Mat(packed)
        if extractor.input("583", input_blob) != 0:
            raise ValueError("NCNN rejected the YOLOP input.")
        drive_code, drive = extractor.extract("da")
        lane_code, lane = extractor.extract("ll")
        elapsed = (perf_counter() - start) * 1000
        if drive_code or lane_code:
            raise ValueError("NCNN could not evaluate the YOLOP masks.")
        shape = tensor.shape[-2:]
        return Surfaces(foreground(np.asarray(drive), shape, crop),
                        foreground(np.asarray(lane), shape, crop), elapsed)


class SurfaceReviewer:
    def __init__(self, onnx_path, param_path=None, weights_path=None, threads=2):
        self.model = OnnxSurfaces(onnx_path, threads)
        if (param_path is None) != (weights_path is None):
            raise ValueError("Provide both NCNN model files together.")
        if param_path is not None and self.model.side != 640:
            raise ValueError("Compare the NCNN export with the 640×640 ONNX graph.")
        self.comparison = NcnnSurfaces(param_path, weights_path, threads) if param_path is not None else None

    def estimate(self, frame):
        tensor, crop = prepare(frame, self.model.side)
        primary = self.model.estimate(tensor, crop)
        entry = {"status": "REVIEW", "coordinates": "SOURCE_FRAME_MASK", "size": self.model.side,
                 "onnxRuntime": primary.statistics(), "onnxSha256": self.model.digest}
        if self.comparison is not None:
            secondary = self.comparison.estimate(tensor, crop)
            entry.update(ncnn=secondary.statistics(), ncnnWeightsSha256=NCNN_BIN,
                         drivableAgreementIou=mask_iou(primary.drivable, secondary.drivable),
                         lanesAgreementIou=mask_iou(primary.lanes, secondary.lanes))
        return primary, entry


def mask_iou(first, second):
    union = np.count_nonzero(first | second)
    return float(np.count_nonzero(first & second) / union) if union else None


def overlay(frame, masks):
    shape = frame.shape[:2][::-1]
    for mask, color in ((masks.drivable, (146, 118, 25)), (masks.lanes, (20, 205, 255))):
        active = cv2.resize(mask.astype(np.uint8), shape, interpolation=cv2.INTER_NEAREST).astype(bool)
        frame[active] = (0.58 * frame[active] + 0.42 * np.asarray(color)).astype(np.uint8)
    cv2.putText(frame, "YOLOP REVIEW", (12, 30), cv2.FONT_HERSHEY_SIMPLEX, 0.65, (240, 240, 240), 2)
