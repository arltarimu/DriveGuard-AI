"""Train a small surface classifier, then export and evaluate a fully INT8 LiteRT model."""
import argparse
from collections import Counter
import csv
import hashlib
import json
from pathlib import Path

CLASSES = ("dry", "wet", "puddle", "snow", "slush", "frost_suspected", "ice_suspected", "unknown")
SPLITS = ("train", "validation", "test")
SIZE = 96


def load_manifest(manifest):
    rows = {split: [] for split in SPLITS}
    groups = {}
    digests = {}
    with manifest.open(newline="", encoding="utf-8-sig") as stream:
        for item in csv.DictReader(stream):
            split, group, label = (item[k].strip() for k in ("split", "session", "label"))
            image = (manifest.parent / item["image"]).resolve()
            if split not in rows or label not in CLASSES or not group:
                raise ValueError(f"Invalid manifest row for {image.name}")
            if groups.setdefault(group, split) != split:
                raise ValueError(f"Session crosses data splits: {group}")
            digest = hashlib.sha256(image.read_bytes()).digest()
            if digest in digests:
                raise ValueError(f"Duplicate image in manifest: {image.name}")
            digests[digest] = split
            rows[split].append((str(image), CLASSES.index(label)))
    for split, dataset in rows.items():
        if set(label for _, label in dataset) != set(range(len(CLASSES))):
            raise ValueError(f"Split {split} must contain every class.")
    return rows


def train(rows, epochs, destination):
    import numpy as np
    import tensorflow as tf

    def dataset(split):
        paths, labels = zip(*rows[split])
        records = tf.data.Dataset.from_tensor_slices((list(paths), list(labels)))
        if split == "train":
            records = records.shuffle(len(paths), seed=23)

        def decode(path, index):
            image = tf.io.decode_image(tf.io.read_file(path), channels=3, expand_animations=False)
            image.set_shape((None, None, 3))
            return tf.image.resize(image, (SIZE, SIZE)), index

        return records.map(decode, num_parallel_calls=tf.data.AUTOTUNE).batch(16).prefetch(1)

    tf.keras.utils.set_random_seed(23)
    train_ds, val_ds, test_ds = (dataset(split) for split in SPLITS)
    model = tf.keras.Sequential([
        tf.keras.layers.Input((SIZE, SIZE, 3)),
        tf.keras.layers.Rescaling(1 / 255),
        tf.keras.layers.Conv2D(16, 3, strides=2, activation="relu"),
        tf.keras.layers.SeparableConv2D(32, 3, strides=2, activation="relu"),
        tf.keras.layers.SeparableConv2D(48, 3, strides=2, activation="relu"),
        tf.keras.layers.GlobalAveragePooling2D(),
        tf.keras.layers.Dense(len(CLASSES)),
    ])
    model.compile(optimizer="adam", loss=tf.keras.losses.SparseCategoricalCrossentropy(from_logits=True),
                  metrics=["accuracy"])
    model.fit(train_ds, validation_data=val_ds, epochs=epochs,
              callbacks=[tf.keras.callbacks.EarlyStopping(patience=4, restore_best_weights=True)])

    def representatives():
        for image, _ in train_ds.unbatch().take(128):
            yield [image[None].numpy().astype(np.float32)]

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    converter.representative_dataset = representatives
    converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
    converter.inference_input_type = tf.int8
    converter.inference_output_type = tf.int8
    encoded = converter.convert()
    interpreter = tf.lite.Interpreter(model_content=encoded, num_threads=2)
    interpreter.allocate_tensors()
    input_tensor, = interpreter.get_input_details()
    output_tensor, = interpreter.get_output_details()
    scale, zero_point = input_tensor["quantization"]
    if input_tensor["dtype"] != np.int8 or output_tensor["dtype"] != np.int8 or scale <= 0:
        raise ValueError("INT8 input/output was not produced.")
    confusion = np.zeros((len(CLASSES), len(CLASSES)), dtype=int)
    for image, index in test_ds.unbatch():
        quantized = np.clip(np.rint(image[None].numpy() / scale + zero_point), -128, 127).astype(np.int8)
        interpreter.set_tensor(input_tensor["index"], quantized)
        interpreter.invoke()
        predicted = int(np.argmax(interpreter.get_tensor(output_tensor["index"])[0]))
        confusion[int(index), predicted] += 1
    destination.mkdir(parents=True, exist_ok=False)
    (destination / "surface-int8.tflite").write_bytes(encoded)
    model.save(destination / "surface.keras")
    report = {"classes": list(CLASSES), "inputShape": list(map(int, input_tensor["shape"])),
              "inputScale": scale, "inputZeroPoint": zero_point,
              "quantizedTestAccuracy": float(confusion.trace() / confusion.sum()),
              "testConfusionRowsTruth": confusion.tolist(),
              "samples": {s: dict(Counter(CLASSES[label] for _, label in rows[s])) for s in SPLITS},
              "sha256": hashlib.sha256(encoded).hexdigest()}
    (destination / "report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("manifest", type=Path)
    parser.add_argument("--epochs", type=int, default=20)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--check-manifest", action="store_true")
    args = parser.parse_args()
    if args.epochs < 1 or (args.output.exists() and not args.check_manifest):
        parser.error("Epochs must be positive and output must be a new directory.")
    rows = load_manifest(args.manifest)
    if args.check_manifest:
        print(json.dumps({split: len(data) for split, data in rows.items()}))
    else:
        train(rows, args.epochs, args.output)


if __name__ == "__main__":
    main()
