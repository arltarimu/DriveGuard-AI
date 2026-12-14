# 공개 도로 영상 검증 출처

원본 영상은 Udacity의 공개 차선 인식 과제 두 저장소에서 내려받았습니다. 아래 도로 영상의 처음 최대 12초를 음성 없이 H.264로 변환했습니다. 해상도와 영상 시각을 유지했습니다. 원본 영상과 프리뷰는 소스 ZIP에서 제외합니다.

| 구간 | 원본 | SHA-256 |
|---|---|---|
| 주간 고속도로, 노란 좌측 표식 | [solidYellowLeft.mp4](https://raw.githubusercontent.com/udacity/CarND-LaneLines-P1/ce5681be7ef8140560c0e464ef2da611e40b4fc9/test_videos/solidYellowLeft.mp4) | `75a63e3b2ae2fe04ec57beace9b680daa417a905d9e9656f445e510b1b70c17d` |
| 고가도로와 그림자 | [challenge_video.mp4](https://raw.githubusercontent.com/udacity/CarND-Advanced-Lane-Lines/bdc7b238ef9f945fda6a7afc0017d0258a9fc71f/challenge_video.mp4) | `81062ee3b472732828098c7798a6a459ff239e7add8e94de69042c806dd3369f` |
| 곡선과 전방 차량 | [challenge.mp4](https://raw.githubusercontent.com/udacity/CarND-LaneLines-P1/ce5681be7ef8140560c0e464ef2da611e40b4fc9/test_videos/challenge.mp4) | `e91ddd5dcae65c2570bb2ee72d9b268c296f6893bf3eb68e7976b843e0e53a47` |

PC 표본 분석에 사용한 명령입니다.

```bash
ffmpeg -i input.mp4 -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart sample.mp4
python -m pc.analyze sample.mp4 --output sampled.ndjson --max-frames 60 --lanes --motion-review
```

Android 계측 테스트 `ai.driveguard.PublicRoadReplayTest`는 같은 파일을 Android MediaStore에 등록했다가 테스트 결과를 수집한 후 해당 시험 항목을 정리합니다. 변환한 파일을 `run-as ai.driveguard`로 앱 전용 `files/public-road-yellow.mp4`, `files/public-road-challenge.mp4`, `files/public-road-curves.mp4`에 넣습니다. 영상은 앱의 일반 열기 인텐트로 실행합니다. 각 영상에서 첫 화면과 다음 프레임 두 번을 확인합니다.

## PC 재생 결과

| 영상 | 5 FPS 표본 | 양쪽 차선 후보 | 양쪽 경계 판단 보류 | 승용차 검출 관측 |
|---|---:|---:|---:|---:|
| 주간 고속도로 | 60 | 50 | 10 | 16 |
| 고가도로와 그림자 | 60 | 5 | 55 | 62 |
| 곡선과 전방 차량 | 51 | 26 | 25 | 102 |

보류 합계에는 표식 부족, 경계 불일치, 시야 제한을 모두 포함합니다. 승용차 관측은 동일 차량이 여러 프레임에서 반복 검출된 횟수를 포함합니다. 영상에 위험 사건 정답 라벨을 붙이지 않았습니다. 이 실행에서는 접근·침입 검토 후보가 발행되지 않았습니다. 오탐·미탐, 충돌 경고 선행시간 또는 도로 안전 여부는 이 결과로 판단할 수 없습니다.

## Android 11 앱 재생 결과

Android 11 x86_64 소프트웨어 에뮬레이터에서 v0.7.0 APK를 설치해 앱의 MP4 열기 인텐트와 화면을 실행했습니다. 영상 3편 모두 첫 화면과 `다음 프레임` 두 번이 통과했습니다. 실제 Android UI에서 확인한 초기 3개 프레임의 상태입니다.

| 영상 | 앱에 표시된 객체 수 | 양쪽 차선 후보 | 보류 사유 |
|---|---|---:|---|
| 주간 고속도로 | 프레임당 0개 | 3/3 | 없음 |
| 고가도로와 그림자 | 프레임당 0개 | 1/3 | 경계 불일치 2 |
| 곡선과 전방 차량 | 프레임당 2개 | 2/3 | 표식 부족 1 |

이 실행에서 화면에 표시된 모델 처리 시간은 4,628–8,495ms였습니다. 이는 소프트웨어 에뮬레이터의 이 실행에서 얻은 값이며 LG V50이나 실제 주행 중 성능에 적용할 수 없습니다. 위험 발생 시점과 경고 품질을 평가하려면 별도 사건 라벨과 실기기 검증이 필요합니다.

## 시각화 영상

v0.7.0 PC 분석 로그의 171개 표본을 원본 영상 시각에 맞춰 34.2초 분량으로 렌더링했습니다. 연두색 상자는 객체 검출, 흰색·노란색 선은 차선 후보입니다. 녹색 영역은 양쪽 경계 관측이 겹치는 영상 범위입니다. 각 장면의 출처는 위 표를 따릅니다. 소스 ZIP에는 원본 도로 영상 대신 분석 로그, 출처 및 저장소의 MIT 이용 고지를 포함합니다.

## 승용차 검출 독립 평가

PC 판정을 열기 전에 각 재인코딩 영상의 0·75·150·225번째 프레임에서 박스 중심이 오른쪽 절반에 있고, 가로 640픽셀로 환산한 가시 폭이 20픽셀 이상인 승용차·SUV 박스를 수동 기록했습니다. 잘려 보이는 차량은 가시 영역을 표시했고 참조 프레임 하나는 범위 안의 대상이 없었습니다. 라벨은 단일 검토자가 작성했습니다. 라벨과 영상 해시는 `tests/fixtures/public-road-car/`에 있습니다. 이 프로젝트의 모델 학습이나 임계값 조정에는 이 라벨을 사용하지 않았습니다.

아래 명령은 Bash 예제입니다. 표의 원본을 위 명령으로 변환한 뒤 `yellow-12s.mp4`, `challenge-12s.mp4`, `curves-12s.mp4`로 준비합니다. 재인코더 버전이 다르면 해시가 바뀔 수 있습니다. 원본 해시와 프레임 내용 및 순서를 다시 확인하세요. 보고된 실행은 고정된 입력 해시를 대조했습니다.

```bash
labels="$PWD/tests/fixtures/public-road-car"
videos=/path/to/clips
(cd "$videos" && sha256sum -c "$labels/SHA256SUMS")
for clip in yellow challenge curves; do
  python -m pc.analyze "$videos/$clip-12s.mp4" --output "$clip-all.ndjson" \
    --fps 60 --threshold 0.45 --threads 2
  python -m pc.evaluate "$labels/$clip.ndjson" "$clip-all.ndjson" \
    --class CAR --min-box-width 0.03125 --center-x-min 0.5 --iou 0.50 --include-frame-details
done
```

60 FPS는 이 영상의 모든 프레임을 샘플링하기 위한 설정입니다. 시각화에서 초록은 대응된 검출, 주황은 대응되지 않은 수동 참조 박스, 분홍은 대응되지 않은 검출에 쓰는 색입니다. 평가 범위와 시간 측정은 [실제 성능 관측](../BENCHMARK.md)을 참조하세요.
