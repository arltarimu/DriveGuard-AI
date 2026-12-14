# 공개 영상 객체 검토

Lyne의 사전 학습 YOLOv8n TFLite 모델을 로컬 CPU의 LiteRT로 실행합니다. Android과 PC는 같은 Kotlin 클래스에서 출력 텐서, 객체 클래스 매핑, 중복 박스 억제와 탑승자 병합을 처리합니다. PC 입력은 OpenCV로 영상을 읽고 화면 비율을 유지하지 않고 모델 입력 크기에 맞게 양 축을 확대·축소합니다. Android Bitmap 변환, 런타임과 가속기는 기기에서 별도로 확인해야 합니다.

## 재현

JDK 17, Kotlin JVM 컴파일러, Python 및 FFmpeg를 준비합니다. Kotlin 컴파일러 대신 Gradle 내장 컴파일러를 사용하려면 배포본의 `lib` 경로를 `KOTLIN_COMPILER_LIBS`로 지정하고, 실행 명령의 클래스패스에 해당 `kotlin-stdlib-*.jar`를 함께 넣습니다.

```bash
python -m pip install -r tools/object-validation/requirements.txt
bash tools/object-validation/build-decoder.sh decoder.jar
python tools/object-validation/replay.py curves-12s.mp4 \
  --model app/src/main/assets/models/object_yolov8n_int8.tflite \
  --labels app/src/main/assets/models/object_labels.txt --decoder-classpath decoder.jar \
  --max-frames 48 --output full-curves.ndjson > full-curves-run.json
```

256px는 `object_yolov8n_nano_int8.tflite`를 지정합니다. 로컬 원본 저장소에서 가중치를 받거나 사용 권한이 있는 파일을 준비합니다. 배포용 소스와 검증 자료에는 가중치를 포함하지 않습니다. LiteRT CPU의 두 스레드와 기본 탐지 설정 0.40을 사용했습니다. Kotlin에서 추적 입력 후보는 이 값의 0.65배인 0.26부터 보관합니다.

두 모델 모두 185개 프레임을 분석했습니다. 직접 수동 표시한 대상은 곡선 도로 영상의 차량 6개와 OpenCV 보행자 영상의 보행자 17개입니다. 클래스가 같고 IoU가 0.50 이상인 예측을 한 번씩 대응했습니다. 지정한 객체만 표기했으므로 전체 오탐률, 미탐률 또는 mAP를 계산할 수 없습니다. 보행자 영상은 정지 카메라 장면입니다.

| 모델 입력 | 차량 일치 | 보행자 일치 |
|---|---:|---:|
| 320×320 | 5 / 6 | 16 / 17 |
| 256×256 | 6 / 6 | 15 / 17 |

PC에서 첫 프레임을 제외한 LiteRT 호출의 클립별 중앙값은 320px 8.55~10.22ms, 256px 5.68~6.10ms였습니다. 영상 디코딩, 카메라 지연과 경고 지연은 이 측정에 포함되지 않습니다.

두 모델은 잔디 위 물체나 천을 동물로 반복 표시했습니다. 0.40 이상 동물 후보는 보행자 클립에서 320px 155개, 256px 97개였습니다. 같은 물체가 여러 시점에서 반복 집계될 수 있으며 전체 후보를 수동 분류하지 않았습니다. 자전거, 오토바이, 탑승자의 정답 프레임은 이번 평가에 없었습니다.

```bash
python tools/object-validation/score.py tools/object-validation/public-boxes.csv \
  curves=full-curves.ndjson pedestrian=full-pedestrian.ndjson \
  challenge=full-challenge.ndjson road=full-road.ndjson > full-score.json
python -m unittest discover -s tools/object-validation -p 'test_*.py'
python tools/object-validation/render.py pedestrian.mp4 full-pedestrian.ndjson nano-pedestrian.ndjson \
  pedestrian-model-comparison.jpg --pts 1000 4000 7000 --animal-example
```

## 입력과 출처

- `curves-12s.mp4`와 `challenge-12s.mp4`는 12초 이내로 H.264 변환한 파일입니다. [곡선 영상 원본](https://github.com/udacity/CarND-LaneLines-P1/blob/ce5681be7ef8140560c0e464ef2da611e40b4fc9/test_videos/challenge.mp4) · [고가도로 영상 원본](https://github.com/udacity/CarND-Advanced-Lane-Lines/blob/bdc7b238ef9f945fda6a7afc0017d0258a9fc71f/challenge_video.mp4)
- `road.mp4`는 원본 첫 48개 표본을 사용합니다. [일반 도로 영상 원본](https://github.com/udacity/CarND-Advanced-Lane-Lines/blob/bdc7b238ef9f945fda6a7afc0017d0258a9fc71f/project_video.mp4)
- `pedestrian.mp4`는 고정 카메라 원본의 처음 12초를 H.264로 변환합니다. [보행자 원본](https://github.com/opencv/opencv/blob/5728f796f6860246134066b4338c31c612adde77/samples/data/vtest.avi)
- 변환 명령은 `ffmpeg -i source -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart output.mp4`입니다. 실제 입력과 모델 파일의 SHA-256은 실행별 JSON에 있습니다.
- Lyne 원본 모델 카드는 두 객체 가중치를 AGPL-3.0으로 명시합니다. 두 파일의 이름에는 INT8이 붙지만 확인한 입·출력 Tensor dtype은 모두 float32입니다. [Lyne 모델 카드](https://github.com/Sherin-SEF-AI/Lyne-ADAS/blob/e3affdec59334aa2a742f5cc66721b39e480735b/models/weights/MODEL_CARD.md)

### Tracking and stereo review
Use the decoder built above. With the standalone Kotlin compiler the jar includes its runtime.
Run each clip separately. The contact sheet checks four timestamps from the curves clip.

    python track.py nano-curves.ndjson tracks.ndjson --decoder-classpath decoder.jar
    python track_anchors.py tracking-anchors.csv tracks.ndjson --clip curves
    python render_tracks.py curves-12s.mp4 tracks.ndjson review.jpg
    python stereo.py aloeL.jpg aloeR.jpg disparity.npz --gt aloeGT.png

Stereo needs OpenCV 4.11 and NumPy. Only supply --fx-px and --baseline-m with calibrated, rectified inputs and equal principal points. NaN denotes rejected correspondence.
