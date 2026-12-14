# 공개 사전 학습 모델 및 실행 엔진 검토

2026-12-11에 GitHub 저장소 메타데이터와 README를 확인했습니다. 초기 기능은 별도 수집·학습 없이 공개 가중치 및 일반 영상 처리와 결합합니다. 아래 코드 라이선스 확인과 실제 모델 파일의 재배포 승인은 별개의 절차입니다.

| 후보 | 확인한 공개 자료 | 적용 결정 |
|---|---|---|
| EfficientDet Lite0 | 내장 공개 변형의 Apache 2.0 확인. 기존 고정 해시와 모델 계약 유지 | Android와 PC의 기본 객체 인식에 사용. [모델 레지스트리](../MODEL_REGISTRY.md) |
| YOLOP | 코드 MIT, 640 입력과 7.9M 파라미터, 객체·차선·주행 영역. 문서의 PyTorch 가중치와 커뮤니티 ONNX·NCNN 참고 | 경량 주행 영역 우선 비교 후보. 선택한 가중치 파일의 권리와 변환 일치성 확인 후 배포 판단. [YOLOP](https://github.com/hustvl/YOLOP) |
| YOLOPv2 | 코드 MIT, BDD100K 학습 모델, 640 입력과 38.9M 파라미터. 공개 모델 변환 예제 | 비교 후보. LG V50 상시 추론은 메모리·발열 및 가중치 배포 권리 확인 후 결정. [YOLOPv2](https://github.com/CAIC-AD/YOLOPv2) |
| Depth Anything V2 | Small 24.8M의 공개 상대 깊이 가중치 Apache 2.0. Base·Large·Giant 모델 가중치는 CC BY-NC 4.0 | Small만 공개 재생 평가 후보. 상대 깊이를 차량까지의 실제 거리 또는 충돌 경고에 바로 사용하지 않음. [Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2#license) |
| ByteTrack | 코드 MIT. 검출 점수의 높고 낮은 범위에서 연결하는 공개 다중 객체 추적 방법 | 같은 검출기 입력의 ID 변경·추적 손실 비교 후보. YOLOX 가중치는 ByteTrack 코드와 별도 권리 검토. [ByteTrack](https://github.com/ifzhang/ByteTrack) |
| openpilot | 저장소 MIT, 일부 구성은 별도 고지. 차량 환경 인식과 계획 구조 확인 | 인식과 판단 구조 참고. 차량 제어 코드 및 가중치 사용 없음. [openpilot](https://github.com/commaai/openpilot) |
| android-adas | 저장소 AGPL-3.0, Snapdragon의 QNN·ONNX 런타임 경로. README는 주요 모델의 별도 라이선스를 언급 | 모바일 최적화 설계 참고. 코드와 가중치 가져오기 없음. [android-adas](https://github.com/MichaelTien8901/android-adas) |
| Filament | 코드 Apache 2.0, Android AAR과 별도 에셋 고지 제공 | 기기 실측이 가능할 때 3D 성능 비교. 초기에는 추가 가속기 없이 Canvas 원근 투영. [Filament](https://github.com/google/filament) |

## Snapdragon 855 비교 기준

| 실행 엔진 | 현 상태 | 비교할 항목 |
|---|---|---|
| LiteRT | EfficientDet Lite0 UINT8 입력과 TFLite 내장 검출 후처리 사용 | CPU 스레드, 지원 가속기의 출력 일치성, FPS·온도 |
| ONNX Runtime | 동일 가중치 및 같은 후처리를 보존한 변형을 이번 릴리스에 적용하지 않음 | CPU 기준, 지원되는 실행 공급자의 그래프 분할·CPU 복귀 |
| NCNN | 같은 모델 계약을 재현하는 변형 확보 대기 | CPU 및 Vulkan 가능한 경로, 메모리·지연·열 |

내장 TFLite 파일에서 `TFLite_Detection_PostProcess` 연산을 확인했습니다. 후처리의 앵커 해석, NMS, 점수 및 박스 순서를 맞추기 전 다른 모델의 FPS를 같은 모델의 런타임 비교로 해석할 수 없습니다. INT8은 이미 양자화된 입출력 계약에 따라 기준을 고정하고, 추가 변형은 권리가 확인된 공개 영상으로 입력·출력 일치를 검증합니다. FP16은 같은 원본 체크포인트에서 변환한 변형과 비교하며, 가중치 저장 정밀도와 기기의 실제 계산 정밀도를 구별합니다. 공개 변형 확보가 어려운 경우 새로 학습하기 전에 다른 사전 학습 모델을 비교합니다.

기기에서는 동일 프레임, 해상도 및 인식 임계값을 적용합니다. 워밍업 후 추론 P50/P95, 전처리 및 전체 지연, FPS, 메모리, 발열, 검출 정밀도·재현율을 함께 기록합니다. Snapdragon 855에서 동일 가중치의 LiteRT·ONNX Runtime·NCNN 순위는 실기기 검증 대기입니다.

## Depth Anything V2 Small 기반 PC 오프라인 검토

원본 Small 체크포인트와 Apache 2.0이 표시된 공개 ONNX 커뮤니티 변형을 구분해 확인했습니다. 이 릴리스는 변형을 내장하지 않습니다. 명시적으로 내려받은 파일의 SHA-256이 아래 매니페스트와 일치할 때만 선택형 PC 프로그램이 사용합니다. 런타임의 동적 입력은 RGB 평균·표준편차 정규화와 14의 배수로 처리합니다. [원본 모델 카드](https://huggingface.co/depth-anything/Depth-Anything-V2-Small) · [사용한 ONNX 변형 리비전](https://huggingface.co/onnx-community/depth-anything-v2-small/tree/4472b7362082ad9968fee890ca0f1e5aca36b93d)

| 변형 | 파일 | SHA-256 |
|---|---|---|
| FP32 | `model.onnx`, 99,060,839 B | `afb6a5c28f3b6bf1618c6e43f02073ef9dfdc70e937502d51603e57b0a1df10c` |
| FP16 가중치 | `model_fp16.onnx`, 49,642,442 B | `2df6223f206b5164e21f664ace61dabeb9bb6a49b8b5a3e00510b4807d0f5b04` |
| UINT8 가중치 변형 | `model_uint8.onnx`, 27,258,801 B | `fcf51f1b230362b28690bb9d1809bf0431f29cad20534e3f589bd7285547f20d` |
| INT8 가중치 변형 | `model_int8.onnx`, 27,258,801 B | `01aa7a23de3f4a0ee1a2bb9997e6918104c85a9f95dea46d27b9b3fb0c6b9001` |

ONNX Runtime 1.23.2 CPU에서 FP16은 기본 그래프 최적화 수준에서 로드됐고, 전체 최적화는 레이어 정규화 결합 단계에서 실패했습니다. 공개 INT8 변형은 CPU의 `ConvInteger` 구현 미지원으로 로드되지 않았습니다. 같은 크기의 UINT8 변형은 별도 그래프이며 이 CPU에서 실행됩니다. 이 결과는 다른 런타임·기기나 실제 FP16 산술 지원을 의미하지 않습니다.

## YOLOP 공개 차선·주행 영역 변형

공식 YOLOP 저장소의 공개 ONNX 파일을 다운로드해 별도 학습 없이 사용했습니다. 같은 저장소의 [ONNX 변환 코드](https://github.com/hustvl/YOLOP/blob/8d8f68df318c71f01d6f813c024df646c7d1978f/export_onnx.py)는 공개 `End-to-end.pth`를 읽습니다. NCNN 파일은 별도 저장소에서 YOLOP를 변환한 FP16 저장 변형입니다. 변환 시 검출 헤드, 입력 Focus 및 형상 표현이 달라졌다는 설명을 확인했습니다. 코드와 모델·학습 데이터의 재배포 조건을 별도로 관리하기 위해 새 가중치는 APK나 소스 ZIP에 포함하지 않습니다. [YOLOP 공식 모델 파일](https://github.com/hustvl/YOLOP/tree/8d8f68df318c71f01d6f813c024df646c7d1978f/weights) · [NCNN 변환 설명](https://github.com/EdVince/YOLOP-NCNN/tree/be7b28e5d7b793b89de3b9fc22869e0770bba0a0)

| 파일 | 배포 위치 | SHA-256 |
|---|---|---|
| yolop-320-320.onnx | 공식 YOLOP, `weights/` | `86d6e8b6dfdef195c061e9bcad82d9487bb5ee1ac4a1cf9a3dc4736657a07369` |
| yolop-640-640.onnx | 공식 YOLOP, `weights/` | `cd66a3e0087a7258ae07768cc02cb742eed93865727ae4c9baf969b8fa190696` |
| yolop-opt.param | YOLOP-NCNN, `ncnn-android-nanodet/app/src/main/assets/` | `ff6e042ef50c5ea5dedd240fe8c47ac5a5310e398f74726d17b1381cfda74fa3` |
| yolop-opt.bin | 같은 위치 | `b12300fe3ecf63c1c81e96b6b6605c52d3c1d69691c6da5636ca7fcc53438208` |

PC는 두 엔진에 같은 영상, RGB 정규화와 종횡비 보존 패딩을 적용합니다. NCNN의 독립 변환 파일에는 입력의 2×2 픽셀을 채널로 재배치하는 Focus 경로가 필요합니다. PC에서는 파일 해시를 확인한 뒤 동일한 배열을 입력해 C++ 사용자 정의 레이어 없이 읽습니다. 원본 파일은 수정하지 않습니다. 배포 변형의 정밀도와 그래프가 다르므로 측정 시간은 엔진만의 차이를 분리하지 않습니다. Snapdragon 855에서의 지원 여부, LiteRT 동일 모델, 마스크 정답 대비 성능은 별도 평가가 필요합니다.
