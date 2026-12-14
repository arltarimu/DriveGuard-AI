"""Compare raw and optional low-light gamma on BDD100K validation images."""
import argparse
from collections import Counter
from hashlib import sha256
import json
from pathlib import Path
import re
from time import perf_counter

import cv2
import numpy as np

from pc.analyze import Detector, MODEL
from pc.evaluate import evaluate

GROUPS = ('daytime', 'dawn/dusk', 'night')
SCENES = ('city street', 'highway')
BDD_CLASSES = {'pedestrian': 'PERSON', 'rider': 'PERSON', 'bicycle': 'BICYCLE',
               'car': 'CAR', 'motorcycle': 'MOTORCYCLE', 'bus': 'BUS', 'truck': 'TRUCK',
               'traffic light': 'LIGHT'}


def select_samples(samples, per_scene):
    """Fix source selection before inference and avoid repeated filename prefixes."""
    selected = []
    prefixes = set()
    for group in GROUPS:
        for scene in SCENES:
            eligible = [row for row in samples if row['timeofday']['label'] == group and
                        row['scene']['label'] == scene and row['weather']['label'] == 'clear']
            ordered = sorted(eligible, key=lambda row: sha256(row['filepath'].encode()).digest())
            count = 0
            for row in ordered:
                path = row['filepath']
                if not re.fullmatch(r'data/[a-f0-9]{8}-[a-f0-9]{8}\.jpg', path):
                    raise ValueError(f'Unexpected BDD image path: {path}')
                prefix = path[5:13]
                if prefix in prefixes:
                    continue
                selected.append(row)
                prefixes.add(prefix)
                count += 1
                if count == per_scene:
                    break
            if count < per_scene:
                raise ValueError(f'Not enough distinct images for {group} / {scene}.')
    return selected


def reference_boxes(row):
    boxes = []
    for item in row['detections']['detections']:
        label = BDD_CLASSES.get(item['label'])
        if label is None:
            continue
        x, y, width, height = item['bounding_box']
        if not np.isfinite([x, y, width, height]).all() or width <= 0 or height <= 0:
            raise ValueError(f'Invalid reference box for {row["filepath"]}.')
        left, top, right, bottom = (max(0., min(1., v)) for v in (x, y, x + width, y + height))
        if right > left and bottom > top:
            boxes.append((label, (left, top, right, bottom), 1.))
    return boxes


def compare(samples, image_root, model, threshold, match_iou):
    if not samples:
        raise ValueError('At least one image is required.')
    groups = {label: [] for label in GROUPS}
    reference, raw, optional = {}, {}, {}
    visibility, applied = {}, set()
    timing = {'raw': {}, 'optionalGamma': {}}
    for index, row in enumerate(samples):
        path = image_root / row['filepath']
        frame = cv2.imread(str(path), cv2.IMREAD_COLOR)
        if frame is None or frame.shape[:2] != (row['metadata']['height'], row['metadata']['width']):
            raise ValueError(f'Image is missing, unreadable or has unexpected dimensions: {path}')
        if index == 0:
            model.infer(frame, threshold)
        groups[row['timeofday']['label']].append(index)
        reference[index] = reference_boxes(row)
        modes = [('raw', False, raw), ('optionalGamma', True, optional)]
        if index % 2:
            modes.reverse()
        for name, gamma, predictions in modes:
            start = perf_counter()
            found, _, quality, reason, preprocessing = model.infer(frame, threshold, gamma)
            timing[name][index] = (perf_counter() - start) * 1000
            if index in visibility and visibility[index] != (quality, reason):
                raise RuntimeError('Model preprocessing changed the source-frame lighting assessment.')
            visibility[index] = (quality, reason)
            if preprocessing != 'raw':
                applied.add(index)
            predictions[index] = [(entry.label, entry.box, entry.score) for entry in found]

    report = {}
    for label, members in groups.items():
        if not members:
            continue
        group_ref = {i: reference[i] for i in members}
        output = {'frames': len(members), 'gammaAppliedFrames': len(applied.intersection(members)),
                  'rawLightingReasons': dict(Counter(visibility[i][1] for i in members))}
        for mode, detections in [('raw', raw), ('optionalGamma', optional)]:
            predictions = {i: detections[i] for i in members}
            stats = evaluate(group_ref, predictions, match_iou)['classes']
            counts = {name: sum(row[name] for row in stats.values()) for name in ('tp', 'fp', 'fn')}
            output[mode] = {'counts': counts, 'classes': stats,
                            'analysisMsP50': round(float(np.median([timing[mode][i] for i in members])), 3)}
        report[label] = output
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('annotations', type=Path, help='BDD100K validation samples.json (FiftyOne format)')
    parser.add_argument('--image-root', type=Path, help='Directory containing data/ with the selected images')
    parser.add_argument('--list-images', action='store_true', help='List the image paths required for a comparison')
    parser.add_argument('--per-scene', type=int, default=20, help='Samples per scene and time-of-day group')
    parser.add_argument('--model', type=Path, default=MODEL)
    parser.add_argument('--threshold', type=float, default=0.45)
    parser.add_argument('--iou', type=float, default=0.50)
    args = parser.parse_args()
    if args.per_scene < 1 or not 0 <= args.threshold <= 1 or not 0 < args.iou <= 1:
        parser.error('Invalid scene count, confidence or IoU threshold.')
    if args.image_root is None and not args.list_images:
        parser.error('--image-root is required to score detections.')
    try:
        annotations = args.annotations.read_bytes()
        samples = select_samples(json.loads(annotations)['samples'], args.per_scene)
        if args.list_images:
            for row in samples:
                print(row['filepath'])
        else:
            report = compare(samples, args.image_root, Detector(args.model, 2), args.threshold, args.iou)
            print(json.dumps({'annotationsSha256': sha256(annotations).hexdigest(),
                              'modelSha256': sha256(args.model.read_bytes()).hexdigest(),
                              'confidence': args.threshold, 'matchIou': args.iou,
                              'sampleCountPerScene': args.per_scene, 'groups': report}, indent=2))
    except (OSError, RuntimeError, ValueError, KeyError, TypeError, cv2.error) as error:
        parser.exit(1, f'{error}\n')


if __name__ == '__main__':
    main()
