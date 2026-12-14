# 공개 도로 영상 차선 위치 검증

세 클립에서 영상 시각 1초, 4초, 7초, 10초를 같은 규칙으로 선택했습니다. 검토 영상의 재생 표본에 대응하는 실제 영상 프레임을 사용합니다. 480×270으로 변환한 프레임에서 y=168, 190, 213, 236 행의 좌우 자차 차선 표식 중심을 수동으로 읽었습니다. 점선 사이, 가림, 또는 표식을 선명하게 구분하기 어려운 지점은 CSV를 비워 놓았습니다. 수동 표시자는 한 명입니다.

y의 위아래에 그릴 수 있는 후보 점이 있을 때만 그 사이를 선형 보간합니다. 수동 좌표와 후보 좌표가 10픽셀 이내면 일치, 10픽셀을 초과하면 오차 초과, 해당 행을 덮는 후보가 없으면 누락입니다. 빈 라벨은 집계에서 제외합니다. 모델의 판단과 무관하게 위치만 점검하며 모든 오탐·미탐이나 주행 안전 경고의 정확도는 이 자료로 평가할 수 없습니다. 개발 중 참고한 영상이 포함되므로 독립 평가 세트로 사용하지 않습니다.

| 좌우 | 수동 기준점 | 이전 직선 표시 일치 / 초과 / 누락 | 현재 곡선 표시 일치 / 초과 / 누락 |
|---|---:|---:|---:|
| 왼쪽 | 46 | 38 / 0 / 8 | 36 / 2 / 8 |
| 오른쪽 | 18 | 0 / 0 / 18 | 8 / 0 / 10 |

고가도로 영상의 오른쪽 6점은 두 버전에서 모두 누락됐습니다. 곡선 표시의 왼쪽 오차 초과 2점은 이 영상에 있습니다. 좌우 표식이 실제 위치와 얼마나 잘 겹치는지 판단할 때는 집계와 비교 이미지의 실패 사례를 함께 확인합니다.

## 재현

Bash, Python 3.9 이상, FFmpeg·ffprobe, JDK 17, Kotlin JVM 컴파일러를 사용합니다. 시각화에는 Pillow와 DejaVu Sans가 필요합니다. Windows에서는 Bash를 실행할 수 있는 환경을 사용합니다. Kotlin 컴파일러 대신 Gradle 내장 컴파일러를 쓰는 경우 Gradle 배포 디렉터리의 `lib`를 `KOTLIN_COMPILER_LIBS`로 지정할 수 있습니다.

원본 다운로드 링크 이름을 각각 `curves.mp4`, `yellow.mp4`, `challenge.mp4`로 저장하고, 파일마다 이 명령을 적용해 <파일명>-12s.mp4를 만듭니다.

```bash
ffmpeg -i curves.mp4 -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart curves-12s.mp4
bash tools/lane-validation/run.sh clip-directory output-directory
python3 -m unittest discover -s tools/lane-validation -p 'test_*.py'
python3 tools/lane-validation/render.py clip-directory output-directory/point-results.csv output-directory
```

이전 직선 표시와 현재 곡선 표시를 같은 소스 타임스탬프에서 실행합니다. 도구는 검증 시각과 예측 시각이 다르면 평가를 중단합니다. `point-results.csv`는 좌표와 상태를 기록하고 `score.json`은 클립·좌우별 집계를 제공합니다. 비교 이미지의 흰색 십자는 수동 기준점입니다.

| 준비한 클립 | 준비본 SHA-256 | 원본 |
|---|---|---|
| curves-12s.mp4 | `8dc92ac4dbed902ff3a28c5fa22bded6bb7d32eaefad16381451370c110c2033` | [곡선과 전방 차량](https://github.com/udacity/CarND-LaneLines-P1/blob/ce5681be7ef8140560c0e464ef2da611e40b4fc9/test_videos/challenge.mp4) |
| yellow-12s.mp4 | `1bb31df012e8e17247614f70fc1e6f787567233321f83708122fcdecec51a012` | [노란 좌측 표식 고속도로](https://github.com/udacity/CarND-LaneLines-P1/blob/ce5681be7ef8140560c0e464ef2da611e40b4fc9/test_videos/solidYellowLeft.mp4) |
| challenge-12s.mp4 | `2cf4ddd568d48a21b1465d9e9bc51b27b7887df103197c0a8b6c0c2f0b18f057` | [고가도로와 그림자](https://github.com/udacity/CarND-Advanced-Lane-Lines/blob/bdc7b238ef9f945fda6a7afc0017d0258a9fc71f/challenge_video.mp4) |

## 노면 대비 방식 비교

`COMPARE_LOW_CONTRAST=1 bash tools/lane-validation/run.sh clip-directory output-directory`는 기존 곡선 표시와 노면 대비를 추가한 곡선 표시를 비교합니다. 같은 영상 폴더에 `holdout-12s.mp4`가 있으면 추가 검증 영상도 처리합니다. [별도 검증용 흰색 우측 표식 원본](https://github.com/udacity/CarND-LaneLines-P1/blob/ce5681be7ef8140560c0e464ef2da611e40b4fc9/test_videos/solidWhiteRight.mp4)

별도 영상은 1초, 3초, 5초, 7초의 4개 프레임에 왼쪽 4점과 오른쪽 16점을 수동 표시했습니다. 원본을 위와 같은 FFmpeg 명령으로 변환해 `holdout-12s.mp4`로 저장합니다. 검증에 사용한 변환본의 SHA-256은 `4949561601f05cf6bd40a65007910e72bb28fe42be394f961f6bcc94d9e9353e`입니다. 별도 영상은 이번 대비 조건을 조정하는 데 사용하지 않았습니다.

비교 이미지는 `render.py`에 `--compare-low-contrast`를 붙여 생성합니다. 원래 영상들의 좌표를 보려면 `point-results.csv`, 흰색 우측 표식 영상은 `holdout-point-results.csv`를 전달합니다.

## 급커브 구간 추가 검사

[Udacity harder_challenge_video.mp4](https://raw.githubusercontent.com/udacity/CarND-Advanced-Lane-Lines/master/harder_challenge_video.mp4)를 hard.mp4로 저장합니다. 원본 SHA-256은 45879f48cdc43e40771317a7d03c973cb4c45db47f145e28837d9610d121732c 입니다. 영상 자체는 저장소에 포함하지 않습니다.

    ffmpeg -i hard.mp4 -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart hard-12s.mp4
    COMPARE_LOW_CONTRAST=1 bash tools/lane-validation/run.sh clip-directory output-directory
    python3 tools/lane-validation/summary.py output-directory

기존 세 영상과 같은 폴더에 hard-12s.mp4를 두면 추가 검사합니다. 1·4·7·10초에서 기존과 같은 4개 높이를 사용했습니다. 첫 격자 판독 후 원본 2배 표시와 색상 단면으로 좌표를 재확인하고 모호한 6곳을 제외했습니다. 이 과정에서 초기 출력도 확인했으므로 독립 블라인드 시험에 해당하지 않습니다. 이후 모든 실험에서 같은 26개 지점을 사용했습니다. 급커브 외 직선에 가까운 부분도 포함합니다. 양쪽 경계 추정이 차로와 함께 굽는지 확인하려면 위치 기준 외에도 연속 구간 검사가 필요합니다.

### 같은 도로의 다음 구간

    ffmpeg -ss 12 -i hard.mp4 -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart bendnext-12s.mp4

위 파일을 클립 폴더에 놓고 같은 run.sh를 실행합니다. 원본 13·16·19·22초에서 28개 수동 기준점을 설정했습니다. 첫 색상 분리와 밝기 대비 결합 실험의 검출 결과를 보기 전에 좌표를 기록했습니다. 같은 도로이므로 다른 지역 및 다른 카메라에 대한 독립 검증은 추가로 필요합니다. 후속 그늘 실험에는 이 구간도 개발 자료로 사용했습니다.

### 코드 고정 후 추가 구간 확인

    ffmpeg -ss 24 -i hard.mp4 -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart bendfinal-12s.mp4

원본 25·28·31·34초를 사용했습니다. 28초는 대시보드가 화면 하단을 크게 가리므로 표식 위치 정답에서 제외하고 가림 시 오표시를 별도 점검했습니다. 실행 전 고정한 파일은 다음과 같습니다.

- bend-final-labels.csv SHA-256 3b9cc224b1f9bc3ed58523fc995fcca3284e756eac2912507a113c64020e576a
- ReplayCurveEstimator.kt SHA-256 776884501806cf6c1d7351ecd36e5f24d482ef4cf19425d78d88bd811329c4eb

비교할 때는 COMPARE_LOW_CONTRAST=1로 실행하고 각 버전의 candidate 행만 비교합니다. 6c6eefc의 차선 코어와 새 코어를 동일 RGB에 적용했습니다. 각 구간은 타임스탬프를 0부터 다시 시작합니다.

## 반사 의심 및 시야 제한 검사

모든 클립을 준비한 뒤 COMPARE_LOW_CONTRAST=1로 run.sh를 실행하고 아래 명령으로 검사합니다.

    python3 tools/lane-validation/check_visibility.py output-directory/comparison.csv

bendfinal의 실제 표본 시각 3.8, 4.0, 8.8, 9.0초는 앞유리 반사가 강한 장면이며 1, 7, 10초는 비교용입니다. 표본을 추출할 때 원본에서 잘라 낸 24초를 더하면 됩니다. 모든 시야 제한 행에 후보와 밴드가 없어야 합니다. NO_LIMIT는 시야 제한 규칙에 해당하지 않았다는 뜻입니다. 정상 시야나 안전을 보증하지 않습니다.

### 마지막 구간과 저조도 검사

    ffmpeg -ss 36 -i hard.mp4 -t 12 -an -c:v libx264 -pix_fmt yuv420p -movflags +faststart bendend-12s.mp4

원본 37·40·43·46초의 18개 기준점입니다. 처음 비교한 버전은 5c5e57a와 회전 방향이 바뀌는 곡선 후보를 추가한 실험 버전입니다. 두 버전 모두 3곳만 일치했습니다. 이후 이 구간을 저조도 보정·가장자리 억제 개발에 사용했으므로 최종 독립 시험으로 취급하지 않습니다. bend-end-labels.csv의 SHA-256은 7bc7be9344de3b6a824b806b5d4e53d13784e119e57720d64fbf1c26a47d5d8e입니다.

comparison.csv에서 boosted=true면 원본 영상의 채널별 밝기를 두 배로 높여 양쪽 차선 후보만 찾은 경우입니다. 선명한 차선·경로와 동일하게 해석하면 안 됩니다. 실제 영상 프레임과 객체 검출 입력에는 밝기 보정을 적용하지 않습니다.

### 연속 관측 비교

    python3 tools/lane-validation/continuity.py output-directory/comparison.csv

같은 클립에서 연속 세 시각 모두에 표시된 같은 높이의 차선 좌표를 사용합니다. 첫째와 셋째 좌표를 실제 시간 간격으로 선형 보간하고 가운데 관측값과의 절대 차이를 구합니다. 이 값에는 실제 곡률 및 카메라 움직임도 포함됩니다. 숨겨진 선의 품질을 평가하지 못하므로 위치 정답과 누락 수를 함께 확인합니다. 지표 비교용으로 평활화만 끄려면 별도 사본의 ProbeCurves.kt에서 history.update(current, curve)를 curve로 치환합니다.

### 화면 중앙 경로 검사

    python3 tools/lane-validation/center_path.py output-directory

새 ProbeCurves.kt가 출력한 center_path 좌표에 대해 양쪽 표식의 수동 위치가 모두 있는 행만 채점합니다. 표시 누락도 분모에 포함합니다. 양쪽 관측 영역 밖으로 선이 연장되거나 두 곡선의 중점과 일치하지 않으면 검사 오류입니다. 이전 버전과 비교할 때는 동일한 검사 코드를 유지한 채 ReplayCurveEstimator.kt만 2f58f5d 버전으로 교체한 별도 작업 사본에서 비교합니다.

### 오프라인 좌표 검토

기존 검증 실행으로 comparison.csv와 각 *point-results.csv가 생성된 폴더를 지정합니다.

    python tools/lane-validation/trace_view.py trial DriveGuard-lanes.html

원본 프레임이나 외부 스크립트를 사용하지 않습니다. 화면 하단 y=94~269 구간을 확대합니다. ProbeCurves는 각 시점의 Kotlin 중앙 띠가 공통 관측 영역 안에 있고 중점과 좌우 대칭인지 확인합니다. 표시 좌표 검증은 Android에서 실제 픽셀 합성을 확인하는 시험과 별개입니다.

동일한 8구간을 두 버전에서 각각 COMPARE_LOW_CONTRAST=1로 실행한 뒤 아래처럼 비교한다. far-ridge.json은 60f2b39를 before로 사용했다. 각 폴더 안의 candidate끼리 비교하며, 요청 및 선택 시각이나 수동 정답이 다르면 중단한다.

    python tools/lane-validation/compare_revisions.py before after
    python tools/lane-validation/center_path.py before after
    python tools/lane-validation/check_visibility.py after/comparison.csv

## 보라색 차선 표시 및 YOLOP 검토

실시간 곡선 HUD와 MP4 기본 화면은 기존 검출 경계에 원근 폭을 적용한 보라색 띠를 그린다. 폭은 화면상 스타일이며 차선 실측 폭이 아니다. 두 경계 사이 넓은 채움과 중앙 점선은 제거했다. 경고 및 원래 Lyne 안전 표시에는 적용하지 않는다.

실제 YOLOP 마스크는 PC에서 만들고, MP4 검토에서 선택해 읽는다. 공개 [YOLOP 640 ONNX](https://github.com/hustvl/YOLOP/tree/8d8f68df318c71f01d6f813c024df646c7d1978f/weights)를 사용한다. SHA-256은 violet.py의 SHA와 일치해야 한다. 모델과 영상은 배포 파일에 포함하지 않는다. Python 3.11 이상에서 tools/object-validation/requirements.txt와 onnxruntime==1.23.2를 설치한다.

    python tools/lane-validation/violet.py MODEL.onnx road.mp4 road.dgv
    python tools/lane-validation/violet.py MODEL.onnx road.mp4 preview --times 1 4 7

같은 MP4와 .dgv를 단말에 복사한다. MP4 검토에서 영상을 열고 일시정지 후 상단 ‘YOLOP 마스크’에서 .dgv를 고른다. 재생 또는 영상 탭으로 전체화면에 들어가면 마스크만 표시한다. 화면을 다시 눌러 조작부와 객체 분석을 열고 ‘마스크 해제’로 기본 화면에 돌아온다. 마스크가 선택된 동안에는 화면상 경계와 마스크가 겹치지 않는다. 영상 SHA-256이 다르거나 무결성 검사가 실패하면 해제 후 다시 선택한다. 다른 인코딩, 회전, 시간 편집을 했다면 다시 생성한다. 시야 제한 또는 저조도 보정 상태에서는 레이어를 숨긴다.

DGV1은 영상 SHA-256, 마스크 너비·높이(각 16비트), 반복되는 시각(마이크로초 64비트)·길이(32비트)·zlib 알파 평면, 마지막에 앞부분 전체 SHA-256을 넣는다. 정수는 빅엔디언이다. 최대 3600프레임, 본문 16MiB, 최대 변 640px, 시각 허용차 1ms, 종횡비 차이 1%다. 파일은 로컬 검토 전용이고 전방 경고에 연결하지 않는다.

검사 시 960×540, 5fps, 4초의 bend.mp4와 위 명령으로 만든 bend.dgv가 있는 폴더를 DG_VIOLET_TEST로 지정한다. VioletMaskTest.externalVideoAndMaskAlignment는 20개 표본, 시간·비율 불일치, 잘못된 영상과 손상된 마스크를 확인한다.
