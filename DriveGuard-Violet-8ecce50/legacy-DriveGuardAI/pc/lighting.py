"""Source-frame lighting checks and the optional model-only gamma table."""
import numpy as np

GAMMA = np.rint(255 * np.power(np.arange(256) / 255, 0.7)).astype(np.uint8)


def measure_lighting(rgb):
    sample = rgb[::4, ::4].astype(np.uint16)
    luma = (sample[:, :, 0] * 77 + sample[:, :, 1] * 150 + sample[:, :, 2] * 29) // 256
    mean, deviation = float(luma.mean()), float(luma.std())
    if mean > 245:
        return "LIMITED", "OVEREXPOSED"
    if deviation < 8:
        return "LIMITED", "LOW_CONTRAST"
    if np.mean(luma <= 24) >= 0.50 and np.mean(luma >= 248) >= 0.10:
        return "LIMITED", "MIXED_CLIPPING"
    if mean < 52:
        return "LOW_LIGHT", "LOW_LIGHT"
    return "NORMAL", "NONE"
