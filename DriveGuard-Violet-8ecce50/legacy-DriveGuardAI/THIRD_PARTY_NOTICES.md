# 외부 코드·모델·데이터 조사

## 채택

- EfficientDet Lite0: 모델 변형 라이선스 Apache 2.0 확인. [모델 카드](https://www.kaggle.com/models/tensorflow/efficientdet/TfLite/lite0-detection-metadata/1) · [원 논문](https://arxiv.org/abs/1911.09070)
- LiteRT Apache 2.0, AndroidX Activity 및 CameraX Camera2·Lifecycle·Video Apache 2.0, OpenCV 4.11 Apache 2.0. NumPy 1.26은 BSD 3-Clause 계열입니다. 모델의 원본 및 고지를 APK 에셋에도 포함했습니다. [LiteRT](https://github.com/google-ai-edge/LiteRT) · [AndroidX](https://android.googlesource.com/platform/frameworks/support/) · [OpenCV](https://github.com/opencv/opencv) · [NumPy](https://github.com/numpy/numpy)
- 녹화 검증 영상은 Android 에뮬레이터 카메라가 생성한 패턴입니다.
- 테스트 전용 보행자 영상은 OpenCV 저장소의 vtest.avi, 주행 영상은 Udacity Advanced Lane Lines의 project_video.mp4에서 가져왔습니다. 다운로드해 로컬에서 검증했으며 영상 원본 또는 파생 영상은 Git·APK에서 제외합니다. [OpenCV 영상](https://github.com/opencv/opencv/blob/4.x/samples/data/vtest.avi) · [Udacity 영상](https://github.com/udacity/CarND-Advanced-Lane-Lines/blob/master/project_video.mp4)
- 야간 밝기 비교는 BDD100K 검증 세트의 데이터 고지에 따라 연구·검증 용도로 진행했습니다. Git, APK, ZIP에는 BDD100K 원본 이미지와 주석을 넣지 않습니다. [데이터 이용 조건과 입력 출처](docs/NIGHT_LIGHTING_VALIDATION.md)

## 검토

GitHub 저장소 메타데이터와 README를 2026-12-11에 확인했습니다. 표의 라이선스는 소스 기준입니다.

| 후보 | 확인한 내용 및 결정 |
|---|---|
| [openpilot](https://github.com/commaai/openpilot), [Autoware](https://github.com/autowarefoundation/autoware) | MIT, Apache 2.0. 각 차량용 스택의 인식/계획 구성을 참고. 스마트폰 MVP에 코드 통합 없음 |
| [Lyne ADAS](https://github.com/Sherin-SEF-AI/Lyne-ADAS), [android-adas](https://github.com/MichaelTien8901/android-adas) | MIT, AGPL-3.0. 접근 가능 확인. 별도 구현으로 진행 |
| [YOLOP](https://github.com/hustvl/YOLOP), [UFLDv2](https://github.com/cfzd/Ultra-Fast-Lane-Detection-v2) | MIT 코드. 도로/차선 모델 후보. 모바일 연산량 및 각 가중치 권리 검토 필요 |
| [ByteTrack](https://github.com/FoundationVision/ByteTrack), [SORT](https://github.com/abewley/sort) | MIT, GPL-3.0 코드. 추적 비교 후보. MVP는 소스 복사 없이 IoU 기준 구현 |
| [Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2) | 저장소 Apache 2.0. Small 가중치 Apache 2.0, Base/Large/Giant CC BY-NC 4.0으로 README에 명시. 상시 실행은 대기 |
| [Zero-DCE](https://github.com/Li-Chongyi/Zero-DCE) | GitHub SPDX 미지정. 코드/가중치 조건이 명확해지기 전 통합 보류 |
| [NCNN](https://github.com/Tencent/ncnn), [ONNX Runtime](https://github.com/microsoft/onnxruntime) | NCNN 라이선스 문서 BSD 3-Clause, ONNX Runtime MIT. 변환 및 하드웨어 데이터가 필요해 대기 |
| [EfficientDet 소스](https://github.com/google/automl), [Ultralytics YOLO](https://www.ultralytics.com/license) | AutoML 저장소는 Apache 2.0 및 아카이브 상태 확인. YOLO 계열은 구현·모델에 따라 권리와 양자화 형식이 달라 별도 비교 |
| [TensorFlow Models](https://github.com/tensorflow/models), [Qualcomm AI Hub](https://aihub.qualcomm.com/) | MobileNet SSD와 하드웨어 가속 후보. 적용 모델별 가중치 조건과 Snapdragon 855 런타임의 실제 지원 확인 필요 |
| [BDD100K](https://github.com/bdd100k/bdd100k) | 코드 BSD-3-Clause 확인. 데이터의 연구 사용 조건 및 상용 사용 조건은 별도 고지 확인 |
| [ACDC](https://acdc.vision.ee.ethz.ch/), [RSCD](https://github.com/ztsrxh/RSCD-Road_Surface_Classification_Dataset), [Mapillary Vistas](https://www.mapillary.com/dataset/vistas), [COCO](https://cocodataset.org/#termsofuse) | 자료 후보. RSCD 저장소 소스는 MIT입니다. 데이터 재배포·가중치 학습 시나리오에 대한 각각의 조건 확인 전 자체 학습이나 재배포 없음 |

MobileNet SSD, YOLO Nano, SORT, CLAHE 및 Qualcomm AI 가속은 비교 단계에 있습니다. 현재 채택한 모델의 입력과 로그 계약이 안정화된 뒤 성능 및 사용 권리를 확인합니다.

- PC 카메라 보정 확인에 OpenCV 저장소의 공개 `samples/data/left*.jpg` 사진을 사용했습니다. 참조 리비전은 `5728f796f6860246134066b4338c31c612adde77`입니다. 배포 ZIP에는 해당 사진을 포함하지 않습니다. [OpenCV 샘플 디렉터리](https://github.com/opencv/opencv/tree/5728f796f6860246134066b4338c31c612adde77/samples/data)

- 공개 도로 시각화의 촬영 영상 출처는 Udacity의 두 차선 인식 과제 저장소입니다. 각 저장소의 공개 MIT 고지 전문을 검증 자료 ZIP에 포함합니다. 장면별 원본과 해시는 [공개 도로 영상 검증](docs/PUBLIC_ROAD_REPLAY.md)에 있습니다. [고급 차선 저장소 고지](https://github.com/udacity/CarND-Advanced-Lane-Lines/blob/master/LICENSE) · [차선 기초 저장소 고지](https://github.com/udacity/CarND-LaneLines-P1/blob/master/LICENSE)
