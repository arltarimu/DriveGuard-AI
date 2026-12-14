# 개발 환경 재현

## Windows 11

Android Studio 또는 Android SDK, JDK 17, Python 3.12 x64, Git과 FFmpeg를 준비합니다. SDK Manager에서 Android API 35, Build-Tools 35.0.0, Platform Tools를 설치합니다. Android Studio에 이 디렉터리를 열거나 `ANDROID_HOME`을 해당 SDK로 설정합니다.

```powershell
.\gradlew.bat :core:test :app:assembleDebug :app:assembleDebugAndroidTest
py -3.12 -m venv .venv
.\.venv\Scripts\python -m pip install -r pc\requirements.txt
.\.venv\Scripts\python -m pc.analyze .\drive.mp4 --output .\analysis.ndjson --preview .\annotated.mp4
```

APK는 `app/build/outputs/apk/debug/app-debug.apk`에 생성됩니다. Windows 추론은 TensorFlow에 포함된 Lite 인터프리터를 사용합니다. RTX 5070 학습은 Windows/WSL의 드라이버와 CUDA/프레임워크 호환성을 별도로 확인해야 합니다.

## Linux

```bash
python3.12 -m venv .venv
.venv/bin/python -m pip install -r pc/requirements.txt
.venv/bin/python scripts/fixture.py /tmp/driveguard-pedestrian.mp4
DRIVEGUARD_FIXTURE=/tmp/driveguard-pedestrian.mp4 .venv/bin/python -m unittest discover -s tests -v
.venv/bin/python -m pc.analyze /tmp/driveguard-pedestrian.mp4 --fps 5 --output analysis.ndjson
scripts/build.sh
scripts/android-smoke.sh /tmp/driveguard-pedestrian.mp4
```

모델 파일의 SHA-256은 `python scripts/model_asset.py`로 확인합니다. 파일이 없으면 `--fetch-if-missing`으로 검증된 원본을 복원합니다.

PC 분석에 `--low-light-gamma`를 추가하면 밝기/대비 기준이 저조도로 판정한 프레임에 감마 0.7을 사용합니다. `--roi 0.20 0.34 0.80 0.85`는 원본의 정규화 좌표로 분석할 영역을 정합니다. 박스는 전체 영상 좌표로 복원되고 시야 통계는 선택 영역에서 계산됩니다. 로그에는 입력별 실제 전처리와 모델 호출 시간을 기록합니다. `--preview`에서 생성되는 MP4는 별도로 확인하는 분석용 표본이며 원본 음성은 포함하지 않습니다.

Android 테스트 전 x86-64 AVD의 부팅을 완료하고 `adb devices`에서 device 상태를 확인합니다. 실기기를 포함해 여러 장치가 연결되어 있으면 `ANDROID_SERIAL`을 지정합니다. 앱에서 카메라·GPS 권한과 수동 MP4 선택은 별도로 검증합니다.

곡선 MP4의 전체 화면 표시와 주행 메뉴 계측을 함께 실행하려면 Android 10 이상의 테스트 기기와 공개 곡선 영상 사본을 준비합니다. `DRIVEGUARD_HUD_SCREENSHOT`을 지정하면 검사를 통과한 경우에만 캡처를 해당 경로에 저장합니다. 에뮬레이터 카메라의 기능은 이미지와 설정에 따라 다릅니다.

```bash
ANDROID_SERIAL=emulator-5554 \
DRIVEGUARD_HUD_FIXTURE=/path/to/curves-12s.mp4 \
DRIVEGUARD_HUD_SCREENSHOT=/path/to/driveguard-road-hud.png \
  scripts/android-smoke.sh /path/to/pedestrian.mp4
```

곡선 영상의 출처와 변환 절차는 [공개 도로 영상 검증](PUBLIC_ROAD_REPLAY.md)에 있습니다.

## 카메라 녹화 계측

카메라가 활성화된 전용 에뮬레이터 또는 테스트 기기에서 기존 계측에 녹화 테스트를 추가할 수 있습니다.

```bash
DRIVEGUARD_RECORDING_SMOKE=1 DRIVEGUARD_ROAD_FIXTURE=/tmp/driveguard-road.mp4 \
  scripts/android-smoke.sh /tmp/driveguard-pedestrian.mp4
```

테스트가 후면 카메라 권한을 부여하고 테스트 기기 안에 MP4를 생성합니다. 실제 도로 영상 재생으로 녹화 입력을 대체하지 않습니다.

## 주간 차선 표식 검토

```bash
python scripts/fixture.py /tmp/driveguard-road.mp4 --scene road
python -m pc.analyze /tmp/driveguard-road.mp4 --lanes --output lanes.ndjson --preview lanes.mp4
DRIVEGUARD_ROAD_FIXTURE=/tmp/driveguard-road.mp4 scripts/android-smoke.sh /tmp/driveguard-pedestrian.mp4
```

Windows에서 PC 분석은 설치한 가상환경의 Python을 사용합니다. Android MP4 재생의 차선 검토는 기본 활성화되어 있습니다. PC에서는 `--lanes`를 지정합니다. 원본 영상은 테스트 도구에서 직접 받고 배포 ZIP에는 분석 로그만 포함됩니다.

## PC 움직임·결빙 조건·백업 검사

```powershell
.venv\Scripts\python -m pc.analyze .\drive.mp4 --lanes --motion-review --output .\review.ndjson
.venv\Scripts\python -m pc.analyze .\drive.mp4 --road-observation .\observation.json --video-start-utc 2025-01-01T00:00:55Z --output .\freeze.ndjson
.venv\Scripts\python -m pc.verify_backup .\DriveGuard-recordings.zip
```

`--motion-review`는 위험 알림 대신 프레임별 추적 ID와 영상 좌표 후보를 기록합니다. 결빙 조건에는 알려진 녹화 시작 시각과 명시적 시간대가 필요합니다. 관측 JSON 예시는 아래와 같습니다. 예시 값은 기능 확인용으로 실제 영상의 기상을 의미하지 않습니다.

```json
{"observedUtcMs":1735689600000,"validForMinutes":1,"airC":-1,"surfaceC":-0.5,"moisture":"WET","recentPrecipitation":true,"exposedSegment":true}
```

온도와 최근 강수 여부는 `null`로 둘 수 있습니다. 수분 값은 `UNKNOWN`, `DRY`, `WET`, `SNOW` 중 하나입니다. Linux에서 Android 파일 진입점·ZIP을 함께 확인하려면 `DRIVEGUARD_FILE_SMOKE=1`을 켜고, 녹화와 충격 보호 계측에는 `DRIVEGUARD_RECORDING_SMOKE=1`을 켭니다.

## 검토 후보 독립 평가

`python -m pc.evaluate_events labels.json review.ndjson`으로 접근·침입 후보를 평가합니다. 검토 파일은 `--motion-review`로 생성합니다. 라벨은 전체 검토한 범위의 `startUs`, `endUs`와 `events` 배열을 포함합니다. 각 사건에는 `type`, `startUs`, `endUs`를 기록합니다. 유형은 `APPROACH`, `LATERAL_ENTRY`, `VULNERABLE_ROAD_USER`입니다.

검토 로그는 라벨 구간 전체와 겹쳐야 하며 구간 안에 분석 프레임이 있어야 합니다. 기본값으로 구간 안의 분석 공백이 1초를 넘으면 평가가 중단됩니다. 느린 표본화 설정에서 검토 목적상 더 큰 간격이 필요한 경우 `--max-frame-gap-ms`를 명시합니다. 같은 유형의 라벨 시간창이 겹치면 일대일 매칭의 건수가 최대가 되도록 배정합니다. 라벨 구간 전에 시작한 후보까지 평가하려면 검토한 라벨 구간을 그 시점까지 넓혀야 합니다.

도구는 같은 객체·유형의 반복 후보를 하나의 에피소드로 묶습니다. 지원 범위 밖의 표본은 제외합니다. 각 사건과 후보는 한 번만 대응하고, 주석 시작 시각보다 후보가 빠르면 선행 시간을 양수로 기록합니다. 이 통계는 라벨링한 영상 구간에 대해서만 해석합니다.

## 객체 검출 독립 평가

동일한 원본 영상에서 분석에 포함된 프레임을 독립적으로 라벨링합니다. 참조 NDJSON의 각 줄에 0부터 시작하는 `frameIndex`와 `detections`를 넣습니다. 각 객체는 `class` 및 전체 영상에 정규화한 `box` `[left, top, right, bottom]`으로 표현합니다. 객체가 없는 라벨링 프레임은 빈 배열을 사용합니다. PC 분석 로그의 `frameIndex`와 라벨링 원본의 순서를 일치시킵니다.

```bash
python -m pc.evaluate independent-labels.ndjson analysis.ndjson --iou 0.50
```

라벨링한 프레임에서 클래스별 한 번만 대응하고 정밀도·재현율과 건수를 출력합니다. 과거 학습에 사용한 영상은 평가에 넣지 않습니다. 이 도구는 객체 검출을 평가하며 재생 위험 후보의 선행시간은 별도로 검증해야 합니다.

일부 영역이나 크기만 라벨링했다면 `--class`, `--min-box-width`, `--center-x-min`으로 참조와 검출에 같은 범위를 적용합니다. `--include-frame-details`로 프레임별 대응·오탐·미탐 박스를 내보냅니다. 오탐 비율은 검출 중 오탐의 비율이고, 미탐률은 참조 관측 중 미탐의 비율입니다. 분모가 0이면 해당 지표는 `null`입니다.

### 원본 관심 영역 추가 분석

`--roi-review`는 전체 영상 검출에 원본 해상도의 관심 영역을 추가합니다. 좌표는 전체 영상 기준의 정규화된 `left top right bottom`입니다. 전체 영상의 시야 상태가 양호한 시점에만 관심 영역을 같은 모델로 분석하고, 결과를 전체 영상 좌표로 되돌립니다. 인위적인 잘림 경계에 닿은 검출과 같은 클래스의 중복 검출(IoU 0.50 이상)을 거릅니다. NDJSON의 `roiReview`에 영역, 추가 추론 시간과 합친 검출을 기록하며 `--preview`에서 추가 박스를 주황색으로 표시합니다. 기존 전체 영상 검출은 추적과 위험 검토에 사용합니다.

```bash
python -m pc.analyze input.mp4 --output comparison.ndjson \
  --fps 60 --threshold 0.45 --threads 2 --roi-review 0.25 0.42 0.75 0.72
python -m pc.evaluate independent-labels.ndjson comparison.ndjson \
  --class CAR --min-box-width 0.03125 --center-x-min 0.5 --include-frame-details --roi-review
```

`pc.evaluate`의 `--roi-review`를 빼면 같은 로그의 전체 영상 검출을 평가합니다. `pc.analyze --roi`는 관심 영역 단독 분석이며 `--roi-review`와 함께 사용할 수 없습니다.

## 노면 분류 학습

`training/requirements.txt`는 별도 가상환경에 설치합니다. 준비된 데이터의 CSV에 `image,session,label,split` 열을 둡니다. `split`은 train, validation, test 중 하나입니다. `label`은 스크립트에 있는 8종을 사용합니다. 같은 주행 세션과 동일 이미지가 여러 분할에 들어갈 수 없습니다. 카메라가 본 의심 상태에는 실제 노면 라벨 검증이 필요합니다.

```bash
python training/train_surface.py manifest.csv --output surface-run --check-manifest
python training/train_surface.py manifest.csv --output surface-run --epochs 20
```

두 번째 명령은 모델 학습과 INT8 내보내기를 수행하고 독립 테스트 분할의 혼동 행렬을 계산합니다. 이 프로젝트의 MVP에는 사용자 환경 노면 학습 데이터 또는 해당 가중치가 포함되어 있지 않습니다.

### 저조도 경로 재현

`scripts/fixture.py`에서 준비한 주간 테스트 MP4를 사용합니다. 아래의 `road-test.mp4`는 원본 주간 영상입니다.

```bash
python scripts/fixture.py road-test.mp4 --scene road
ffmpeg -i road-test.mp4 -vf 'lutrgb=r=val*0.28:g=val*0.28:b=val*0.28' -an -c:v libx264 daylight-dimmed.mp4
python -m pc.analyze road-test.mp4 --output day.ndjson --lanes --motion-review --max-frames 60
python -m pc.analyze daylight-dimmed.mp4 --output dim.ndjson --lanes --motion-review --max-frames 60
python -m pc.analyze daylight-dimmed.mp4 --output gamma.ndjson --lanes --motion-review --max-frames 60 --low-light-gamma
```

밝기를 낮춘 파일로 실제 야간 센서 노이즈, 후미등·전조등, 비나 안개의 광학 효과를 평가할 수 없습니다. 야간 정확도 평가에는 촬영 조건과 객체 정답이 있는 별도 자료를 사용합니다.

### 고정 카메라 보정

정차한 통제 환경에서 카메라 렌즈, 해상도, 영상 방향, 초점, 줌, 안정화 및 크롭 설정을 고정합니다. 영상 입력과 보정 사진의 픽셀 좌표계가 같아야 합니다. 체스보드 내부 모서리 수를 가로·세로로 세고, 이미지 여러 위치와 각도에서 보드 전체가 보이게 촬영합니다. 적합과 검증 이미지는 다른 사진을 사용합니다. 아래의 `fit*.jpg`와 `check*.jpg`는 셸이 여러 실제 파일명으로 확장하는 예입니다. Windows에서는 파일명을 직접 적습니다.

```bash
python -m pc.calibrate intrinsics --board 9 6 --fit fit*.jpg --check check*.jpg --output intrinsics.json
```

사진은 적합용 6장 이상과 검증용 2장 이상이 필요합니다. 격자 간격을 단위로 두고 보드 자세를 적합합니다. 별도 검증 사진에서는 모서리의 절반으로 자세를 추정하고, 나머지 모서리에서 픽셀 재투영 RMS와 최대 오차를 계산합니다. 초광각에는 별도의 렌즈 모델과 평가가 필요합니다.

평평한 바닥에 위치를 실측한 표식을 배치합니다. 픽셀 원점은 영상 좌상단입니다. 측정 JSON은 `width`와 `height`, `fit` 6점 이상, `check` 4점 이상이 필요합니다. 각 점은 `{"pixel":[x,y],"groundM":[right,forward]}` 형식입니다. 모든 측정은 같은 차량 기준점의 미터 좌표를 사용합니다. 적합 영역 안에 검증점을 고르게 배치하며 보정과 검증에 같은 점을 사용하지 않습니다.

```bash
python -m pc.calibrate ground --intrinsics intrinsics.json --measurements ground-points.json \
  --max-error-m 0.10 --output ground-report.json
```

위 0.10 m는 검증 허용 오차 옵션의 예입니다. 용도에 맞는 허용치를 별도로 결정합니다. 독립 검증점의 최대 오차가 한도를 넘으면 명령의 종료 코드는 2이며, 보고서에는 오차와 입력 SHA-256이 남습니다. 통과한 보고서에는 렌즈 왜곡을 제거한 정규화 영상 좌표의 지원 다각형과 그 안에 적용 가능한 평면 변환이 들어갑니다. 장착 변화, 경사, 요철, 화면 리사이즈·크롭 및 차체 피치 변화에 영향을 받습니다. 실시간 위험 경고에 연결하려면 실제 장착 위치와 다양한 평면 조건에서 별도 검증해야 합니다.

### 보정한 PC 영상의 지면 좌표 검토

```bash
python -m pc.analyze mounted-camera.mp4 --output review.ndjson \
  --intrinsics intrinsics.json --ground-report ground-report.json
```

영상은 보정 때와 같은 장착 위치, 렌즈, 초점, 해상도, 안정화·크롭 및 방향으로 촬영한 평평한 구간을 사용합니다. 프로그램은 해상도, 보정 파일 조합과 독립 검증 통과 여부를 검사합니다. 촬영 설정 및 주행 중 차체 자세가 같았는지는 촬영 기록과 함께 확인해야 합니다. 전체 프레임 분석을 사용하며 `--roi`와 동시에 사용할 수 없습니다.

`detections[].groundPlane`은 객체 박스의 아래쪽 중앙을 지면 접점으로 가정한 검토 결과입니다. 정상 시야에서 경계에 잘리지 않은 지상 객체의 접점이 보정 영역에 들어올 때만 `rightM`과 `forwardM`을 기록합니다. `groundReportSha256`은 사용한 검증 파일을 식별합니다. 요약의 검증점 오차는 고정 표식에서 잰 오차입니다. 객체가 가려지거나 경사·요철이 있는 경우 예상 접점은 실제 위치와 다를 수 있습니다. 객체 좌표는 충돌 경고, TTC, 차량 제어에 연결하지 않았습니다.

### World Model 단일 영상 내보내기

```bash
python -m pc.analyze input.mp4 --output world.ndjson --world-model
```

NDJSON은 영상 시각과 프레임 순번에 객체·추적 ID·차선 후보·시야 상태·영상 좌표계 검토 후보를 기록합니다. `worldCoordinates=NORMALIZED_IMAGE`에서 박스 좌표는 [0, 1]입니다. 추적 ID는 입력 세션 안의 식별자입니다. 재생을 거꾸로 이동하거나 장면을 건너뛰면 추적 상태가 초기화될 수 있습니다.

### PC 상대 깊이 검토

`pip install -r pc/requirements-depth.txt`로 선택형 ONNX Runtime을 설치합니다. [모델 검토 문서](PRETRAINED_MODEL_REVIEW.md)의 고정 리비전에서 원하는 ONNX 파일을 받아 로컬에 저장합니다. 설치와 모델 확보가 끝나면 영상 분석에 인터넷이 필요하지 않습니다.

```bash
python -m pc.depth_review front.mp4 --model model.onnx --output depth.ndjson --preview depth-preview.mp4
python -m pc.depth_review front.mp4 --model model.onnx model_fp16.onnx model_uint8.onnx \
  --input-size 280 --fps 2 --max-frames 20 --output comparison.ndjson
```

원본 프레임 순번과 시각을 유지하며 모든 변형에 동일한 프레임과 전처리를 사용합니다. 여러 변형을 비교할 때 첫 번째는 FP32입니다. 각 프레임의 깊이 지도를 2·98백분위로 정규화한 뒤 FP32 지도와의 평균 절대 차이를 계산합니다. 색상과 지표는 프레임마다 재설정되는 상대값입니다. 실제 물체 거리, 프레임 사이 거리 변화, 경고 정확도로 해석할 수 없습니다. Android·실시간 경고에는 연결하지 않았습니다.

### YOLOP 주행 영상 마스크 검토

ONNX는 `pip install -r pc/requirements-onnx.txt`를 사용합니다. NCNN 비교를 포함하려면 `pc/requirements-ncnn.txt`를 설치합니다. [공개 모델 검토](PRETRAINED_MODEL_REVIEW.md)에 적힌 고정 리비전에서 모델 파일을 준비합니다. 해시가 일치하는 공개 파일만 실행합니다.

```bash
python -m pc.analyze front.mp4 --output review.ndjson --world-model \
  --yolop-model yolop-320-320.onnx --preview model-review.mp4

python -m pc.analyze front.mp4 --output comparison.ndjson --world-model --fps 2 \
  --yolop-model yolop-640-640.onnx --yolop-ncnn yolop-opt.param yolop-opt.bin
```

NDJSON에서 기존 차선 후보는 `lane`, YOLOP의 주행 영역·차선 마스크 면적과 추론 시간은 `yolopSurfaces`에 기록됩니다. `--preview`는 YOLOP 마스크를 원본 위에 올립니다. 두 변형이 모두 양성으로 분류한 픽셀과 어느 한쪽이 양성으로 분류한 픽셀의 비율을 `drivableAgreementIou` 및 `lanesAgreementIou`로 기록합니다. 두 마스크가 모두 비면 해당 프레임의 비교값은 비웁니다. 정답 라벨의 정확도를 의미하지 않습니다.

시야 저하가 표시되면 YOLOP 계산을 건너뛰고 상태를 남깁니다. 마스크는 전체 영상 입력만 사용합니다. 마스크는 사람이 검토할 후보이며 Android 화면의 차선 판단, 거리 추정 및 실제 위험 경고에 사용하지 않습니다.

### 배경 움직임과 객체별 잔차 검토

```bash
python -m pc.analyze road.mp4 --output ego-review.ndjson --world-model --ego-motion-review --fps 10
```

이 옵션은 원본 프레임 시각을 사용합니다. 이전·현재 프레임에서 검출 객체 주변을 제외하고 배경의 코너를 추적합니다. 앞뒤 추적 결과가 일치하고, 강건 추정에 필요한 배경 특징이 충분히 넓게 퍼져 있을 때만 두 영상 사이의 2D 유사 변환을 저장합니다. 한 번의 검사에서 이미지를 최대 384픽셀로 줄입니다.

`egoMotion.previousToCurrent`는 이전의 정규화 영상 좌표를 현재 영상 좌표에 대응합니다. `trackResiduals`는 같은 추적 ID의 박스 아래 가운데 지점에서 배경 움직임으로 설명되지 않는 정규화 영상 변화량을 초당 단위로 표시합니다. 배경이 3차원이고 깊이가 달라지는 영상에서 시차, 가림, 카메라 회전 및 추적 오류가 이 값에 영향을 줍니다. 실제 자차 자세, 지면 속도, 충돌 시간 또는 경고 판정으로 쓰지 않습니다.

첫 프레임, 시야 저하, 650ms보다 긴 분석 간격, 부족한 배경점 또는 맞지 않는 변환에서는 사유만 저장합니다. 이 모드는 전체 영상 객체 검출과 추적을 사용합니다.
