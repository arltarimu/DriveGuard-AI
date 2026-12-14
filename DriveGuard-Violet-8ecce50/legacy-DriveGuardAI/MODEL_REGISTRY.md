# 모델 레지스트리

| 항목 | 등록 정보 |
|---|---|
| 모델 | TensorFlow EfficientDet Lite0 detection metadata v1 |
| 버전 확인 | Kaggle TensorFlow 모델 인스턴스 992, 버전 ID 1146. 패키지와 Google 예제 가중치 SHA-256 일치 확인 |
| 배포와 권리 | 가중치 변형의 모델 카탈로그에서 Apache 2.0 확인. 원본 파일 유지. [모델](https://www.kaggle.com/models/tensorflow/efficientdet/TfLite/lite0-detection-metadata/1) |
| SHA-256 | `2e04c53bfeac0ac2a30c057c7e2a777594ce39baaac35a92f74fb1e8c4fc4e0b` |
| 크기 및 추론 | 4,563,519바이트. 양자화된 RGB UINT8 입력 `[1,320,320,3]`, 후처리 출력 FP32. CPU 2 스레드 기본 |
| 출력 순서 | 정규화된 `[ymin,xmin,ymax,xmax]` 최대 25개, 클래스, 인식 점수, 건수. UI와 로그 박스는 `[left,top,right,bottom]` |
| 표시 클래스 | 0 보행자, 1 자전거, 2 승용차, 3 오토바이, 5 버스, 7 트럭, 9 신호등 |
| 원 학습 자료 | COCO 2017 계열로 모델 카드에 명시. 학습 원본 이미지와 주행 데이터는 앱에 포함하지 않습니다 |
| 추가 후보 | 노면 INT8 모델은 학습 스크립트만 보유. 현 버전의 앱이나 PC 분석에서 로드되지 않습니다 |

공개 후보별 코드·가중치 조건과 LiteRT·NCNN·ONNX Runtime 비교 기준은 [사전 학습 모델 검토](docs/PRETRAINED_MODEL_REVIEW.md)에 있습니다.

Depth Anything V2 Small의 공개 ONNX 변형은 SHA-256 확인 후 선택형 PC `pc.depth_review`에서만 사용합니다. 가중치 변형별 확인 상태 및 실제 영상 비교는 [공개 사전 학습 모델 검토](docs/PRETRAINED_MODEL_REVIEW.md)와 [벤치마크](BENCHMARK.md)에 있습니다.

공개 YOLOP 320·640 ONNX와 640 NCNN 변형은 PC 오프라인 마스크 검토의 선택형 모델입니다. 가중치는 내장하지 않으며 [고정 파일 레지스트리](docs/PRETRAINED_MODEL_REVIEW.md)에 기록합니다.

해시 재확인

```bash
sha256sum app/src/main/assets/efficientdet-lite0.tflite
```
