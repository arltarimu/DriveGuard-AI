# 자차·객체의 동시 위치 비교 실험

[KITTI Tracking](https://www.cvlibs.net/datasets/kitti/eval_tracking.php) 학습용으로 공개된 00~20번 시퀀스를 평가 자료로만 사용합니다. 이전 모델 학습 여부는 가중치 원저자에게 확인해야 합니다. KITTI 데이터는 CC BY-NC-SA 3.0이며 별도로 준비합니다. 원본 데이터는 배포하지 않습니다. 출처는 Geiger, Lenz, Urtasun, CVPR 2012입니다.

JDK 17과 Gradle 8.9 배포 파일, Bash, Python 3 환경에서 저장소 루트 기준으로 실행합니다.

    mkdir -p trial
    for file in label_2 calib oxts; do
        curl -fLsS "https://s3.eu-central-1.amazonaws.com/avg-kitti/data_tracking_$file.zip" -o "trial/$file.zip"
    done
    export KOTLIN_COMPILER_LIBS=/path/to/gradle-8.9/lib
    bash tools/encounter-validation/build.sh trial/check.jar
    python3 tools/encounter-validation/score.py trial "trial/check.jar:$KOTLIN_COMPILER_LIBS/kotlin-stdlib-1.9.23.jar"

SHA-256 검증값

- label_2.zip 6ad1fa0125e3cddcbe4d182e41cd12a854a11b0c733b26c706595f6db5c254e0
- calib.zip 281b8824e82a0710685d0ab641d3f243cffb7af05aebfda550ecfa225742c463
- oxts.zip 0b93e47a01d9479b7aeffcad50c0a08566f723119b6dfb7a11da3466acaf02de

## 방법과 한계

현재 기준 위치가 전방 2~40m, 좌우 절댓값 1.8m 초과 12m 이하인 차량·보행자·자전거 추적 ID를 사용합니다. 직전 6프레임부터 현재까지 연속 표식이 있을 때 두 프레임마다 4개를 사용합니다. OXTS vf와 wu, 명목상 10Hz를 적용합니다. 기준 ID와 현재 3D 위치를 이용한 표본 선정이라 실제 검출기·추적기의 오류는 포함하지 않습니다.

reference3d는 기준 3D 위치를 입력합니다. box2d는 정답 2D 박스의 하단 중앙을 P2의 주점과 초점거리로 정규화해 앱과 동일한 지면 역투영을 적용합니다. 높이 1.65m, 피치 0, 평면 도로를 가정합니다. 도로 경사, 카메라와 IMU 간 위치 차이, 바퀴 접지점, 부분 가림과 잘린 박스는 정확히 보정하지 못합니다. 앱의 화면 가장자리 필터는 이 평가에 포함하지 않습니다.

자차 이동을 보정한 관측 위치에 등속 모델을 맞춥니다. 자차 회전율과 속도가 유지된다고 보고 향후 1초를 50ms 간격으로 비교합니다. 객체 기준점이 자차 기준 좌우 ±1.8m와 전방 0~5m 범위에 동시에 도달하면 진입 가설로 집계합니다. 실제 차체 외곽이나 충돌을 정의하지 않습니다. 기준 자료는 이후 10프레임 중 관측된 위치로 비교합니다. 진입 확인 없이 관측이 끊기면 unknown_future, 모델이 계산을 보류하면 skipped로 분리합니다. 1초 뒤 평면 오차는 전체 구간 관측과 예측을 모두 확보한 경우만 포함합니다. 두 조건의 유효 표본은 다릅니다.

현재 양성은 19번 영상의 동일 객체 18번에서 2회입니다. 두 시점의 횡방향 절댓값은 약 1.818m와 1.808m로 경계에 매우 가깝습니다. 실제 위험이나 끼어들기 의도를 표시한 정답이 아닙니다. 이 결과로 안전성 판단, 경고 임계값 조정, 상용 배포를 할 수 없습니다.

## 장착 오차 민감도

위 score.py 명령에서 파일명만 calibration.py로 교체합니다. Python 표준 라이브러리로 거리 민감도를 계산하고 진입 예측은 Kotlin 도구를 사용합니다. 00~10에서 가림·잘림이 없는 5~35m 객체의 박스 하단과 기준 깊이를 이용해 atan2(1.65,Z) − atan(v)의 추적 ID별 중앙값을 구하고 그 중앙값을 고정합니다. v는 주점과 초점거리로 정규화한 세로 좌표입니다. 박스 하단과 객체 중심이 다르므로 이 값은 물리적 장착각이 아닙니다. DG2 실측 기준점 방식과도 별개입니다.

11~20에서 같은 필터로 거리 오차를 구합니다. 높이 ±10cm와 각도 ±0.5°는 기준값에서 각각 독립적으로 바꿉니다. available은 2~40m 출력 수, paired는 전 조건 공통 표본, abs_rel은 절대오차를 기준 깊이로 나눈 값의 평균입니다. 진입 평가는 기존 score.py의 모든 대상 창을 사용하므로 거리와 표본이 다릅니다. 이전에 전체 결과를 본 자료를 재분할한 탐색 실험이며 독립 인증용으로 사용할 수 없습니다.

## 상대속도

build.sh로 다시 컴파일한 뒤 score.py 대신 rate.py를 실행합니다. KITTI Tracking의 자동차·밴·트럭·자전거·보행자 중 동일 ID가 연속 관측되며 표본별 기준 깊이가 2~40m인 구간입니다. rate는 10Hz 가정하에 0,2,4,6 프레임을, rate5는 0,2,5,7,10 프레임을 사용해 앱의 250ms 표본 간격을 근사합니다. 겹치는 구간이므로 독립 시행 수가 아닙니다. 정답 박스의 세로 크기는 90도 가상 카메라 좌표로 변환합니다. 실제 화면 잘림 필터, 검출기와 ID 오류는 반영하지 않습니다.

ground는 박스 하단 지면 투영 깊이의 양 끝 차이를 시간으로 나눕니다. expansion은 박스 높이와 지면 깊이 곱의 중앙값으로 물리 크기에 해당하는 비례 상수를 정하고, 이를 각 높이로 나눠 복원한 깊이의 모든 쌍별 접근 기울기 중앙값을 구합니다. 기준은 같은 구간 양 끝의 3D 정답 Z 변화입니다. ground_paired는 expansion과 같은 구간입니다. wrong_or_zero는 기준 절댓값 1m/s 이상에서 부호 반대 또는 0인 횟수입니다. withheld는 지면 투영 실패를 포함합니다. 가림 또는 잘림 표기가 한 표본에라도 있으면 별도 그룹으로 집계합니다. 정답 박스와 3D 표기의 기하학적 의존 가능성이 있어 센서 계측 검증을 대신할 수 없습니다.

## KITTI 영상에서 검출과 추적을 포함한 속도 실험

위와 같은 KITTI Tracking 원본 image_2 ZIP의 일부만 HTTP Range로 읽습니다. clip.py는 공식 ZIP 크기에 고정돼 있으며 항목별 CRC를 확인합니다. 파일을 재배포하지 마세요. object-validation의 로컬 모델 및 Python 의존성, curl, JDK, Bash가 필요합니다. 저장소 루트에서 기존 trial에 다음을 실행합니다.

    export KOTLIN_COMPILER_LIBS=/path/to/gradle-8.9/lib
    stdlib=$KOTLIN_COMPILER_LIBS/kotlin-stdlib-1.9.23.jar
    bash tools/object-validation/build-decoder.sh trial/decoder.jar
    bash tools/encounter-validation/build.sh trial/compare.jar
    python tools/encounter-validation/clip.py 0 101 trial/seq0.mkv
    python tools/encounter-validation/clip.py 20 61 trial/seq20.mkv
    for seq in 0 20; do
        bash tools/encounter-validation/run-tracked.sh trial "$seq" "trial/decoder.jar:$stdlib" "trial/compare.jar:$stdlib"
    done
    (cd tools/encounter-validation && python -m unittest test_tracked)

원본은 10Hz를 가정해 FFV1 MKV로 변환합니다. 가로·세로가 홀수면 오른쪽 또는 아래 가장자리를 1픽셀 복제합니다. 250ms마다 첫 해당 프레임을 선택해 LiteRT CPU 2스레드, Kotlin 디코더 및 ReplayWorldModel에 전달합니다. 시퀀스 00은 첫 기록이며 20은 초반에 차량 표기가 많은 기록을 의도적으로 추가했습니다. 평가용 3D 좌표와 정답 ID는 검출과 추적 입력으로 전달하지 않습니다.

1초 동안 표본 5개 모두 같은 정답 ID가 있고 Z가 2~40m라면 eligible에 넣습니다. 프레임마다 자동차류·이륜차류·보행자를 구분하고 IoU 0.5 이상에서 큰 쌍부터 일대일 대응합니다. no_match는 검출 누락·잘못된 분류·위치 오류 등으로 하나라도 대응 실패, unstable은 추적 ID 변경 또는 마지막 미확정, edge는 외곽 1% 접촉, geometry_or_fit은 지면 투영 또는 기울기 검증 보류입니다. estimated는 위 조건을 통과한 구간입니다. 마지막 정답 깊이를 첫 깊이에서 뺀 접근 속도와 비교합니다. 잘못된 ID 연결로 사용자가 실제로 볼 수 있는 오출력은 오차 통계에 들어가지 않습니다.

주점과 초점거리는 KITTI P2, 장착 높이 1.65m와 피치 0°는 가정입니다. 세로 길이는 정규화한 실제 박스 높이이며 지면 역투영 좌표는 기존 가상 카메라로 변환합니다. 앱의 센서 로그·가시성 조건과 화면의 단일 객체 선택은 제외한 PC 분석입니다. 모델 처리 시간은 PC에서 측정하며 V50 지연시간을 뜻하지 않습니다.

unscored_outputs는 같은 5표본 동안 연속 검출되고 속도 계산도 성공했지만 동일한 적격 정답에 대응하지 못한 추적 구간 수입니다. 거리 범위 밖의 객체와 정답 누락도 포함할 수 있으므로 전부 오탐으로 해석하지 않습니다. 이 집계는 앱에서 가능한 4표본 추정치를 제외합니다.

같은 run-tracked.sh 명령 끝에 다섯 번째 인수 --letterbox를 붙이면 원본 비율을 유지하고 RGB 114 여백을 더합니다. 디코딩 후 원본 영역으로 좌표를 복원합니다. 앱은 가로세로비 2.5 이상인 MP4 객체 분석에서만 이 방식을 사용합니다. PC와 Android의 크기 조정 필터 및 디코딩 해상도는 다를 수 있습니다.

### 분할 분석 비교

위 run-tracked.sh 명령을 0, 20 각각에 대해 마지막 인수 --letterbox와 --tiles로 한 번씩 실행하고 다음을 실행합니다.

    python tools/encounter-validation/audit.py trial

분할 모드는 좌우 60%씩 원본에서 추출해 각각 비율 유지 추론합니다. 내부 경계 1%에 닿는 박스는 버리고 원본 좌표로 복원 후 같은 클래스의 IoU 0.45 초과 중복을 높은 점수 순으로 제거합니다. PC 처리 시간은 디코딩을 제외한 두 추론과 통합 시간을 포함합니다.

raw는 점수 0.40 이상 검출, tracked는 해당 프레임에 관측된 추적 출력(미확정 포함)입니다. 각각 대응되는 차량·이륜차·보행자 박스를 IoU 0.5 이상에서 비교합니다. 거리 제한 없이 표본별 정답을 집계합니다. missed는 대응하지 못한 정답이고 unmatched는 대응하지 못한 출력입니다. 기타 클래스나 DontCare 영역 하나와 출력 면적의 절반 넘게 겹치는 미대응 출력은 ignored로 분리합니다. 미대응 출력에는 잘못된 위치나 정답 누락도 포함되므로 확정 오탐으로 해석할 수 없습니다. adjacent는 인접 표본에서 연속 대응한 정답 쌍이고 switches는 그중 ID가 바뀐 횟수입니다. 중간 누락 후 재등장은 이 횟수에 포함하지 않습니다. 공식 KITTI 지표와 다릅니다.

### 실제 도로 스테레오 시차

KITTI Tracking 좌측 영상과 320 모델의 두 추적 파일을 위 절차대로 만든 뒤 아래를 실행합니다. 우측 원본 ZIP에서 평가 시점 66개만 받습니다. 우측 PNG와 왼쪽 MKV를 포함한 데이터는 로컬 검토용이며 배포하지 않습니다.

    python tools/encounter-validation/right_frames.py trial
    python tools/encounter-validation/stereo_road.py trial
    (cd tools/encounter-validation && python -m unittest test_stereo_road)

동일 프레임 번호와 10Hz 가정의 왼쪽 PTS를 확인하고 왼쪽 가장자리의 추가 패딩을 제거합니다. KITTI의 정렬된 영상과 P2·P3가 필요합니다. OpenCV StereoSGBM 양방향 시차가 1px 이내로 일치하는 픽셀을 사용합니다. 대응점의 좌우 가로 좌표 u와 v에 대해 Z = (P2[0,3] − P3[0,3] − u P2[2,3] + v P3[2,3]) / (u − v) 입니다. 단위는 m입니다. 박스 중심 가로·세로 40% 영역에 유효 픽셀이 24개 및 40% 이상이고 사분위 범위가 중앙값의 15% 이하이면 중앙값을 채택합니다. 가림 물체 자체가 일관된 시차를 가질 가능성이 남습니다.

분모는 기준 Z 2~40m인 객체·프레임입니다. reference_box는 정답 박스를, letterbox와 tiles는 정답과 대응한 기본 및 분할 추적 박스를 사용합니다. 누락과 시차 보류는 별도 기록합니다. center_m은 추정값에서 기준 중심 Z를 뺀 오차이고 front_bound_m은 회전된 3D 박스의 가장 작은 Z 기준 오차입니다. 어느 쪽도 보이는 표면의 픽셀별 실측값이 아닙니다. bias는 부호 있는 평균입니다. near와 far는 중심 15m 미만과 이상입니다. no_center_overlap_m은 다른 박스 안에 중심이 들어간 표본을 사후 제외한 중심 오차입니다. closing_mps는 1초간 동일 ID로 5개 표본 모두 유효할 때 양 끝 깊이 차이로 구한 접근 속도 오차입니다. stereo_ms_p50은 PC 회색조 변환·양방향 시차·삼각측량 시간 중앙값으로 검출이나 디코딩을 포함하지 않습니다.

이 실험은 두 카메라의 공간 시차입니다. 센서 내부 위상차 AF 데이터에 접근하지 않습니다. V50 광각·초광각에는 실제 내부 및 외부 파라미터, 왜곡 보정, 공통 시야 정렬, 노출 시점 동기화가 별도로 필요합니다. KITTI 보정값은 스마트폰에 사용할 수 없습니다.

center_relative는 중심 오차를 기준 중심 Z로 나눈 무차원 값입니다. mae에 100을 곱하면 평균 절대 상대오차(%)를 얻습니다.

### 관심 영역 시차 및 로컬 CSV

위의 좌우 프레임, 보정 ZIP과 기본 320 추적 파일을 준비합니다. Python 3.10 이상을 사용합니다.

    python tools/encounter-validation/bench_roi.py trial
    python tools/encounter-validation/depth_export.py trial 0 trial/depth00.csv
    python tools/encounter-validation/depth_export.py trial 20 trial/depth20.csv
    (cd tools/encounter-validation && python -m unittest test_stereo_roi test_stereo_road test_tracked)

depth_export.py는 KITTI 00, 20 검토용입니다. --mode tiles로 분할 추적 파일을 선택합니다. 정답 파일 없이 추적 ID, 종류, 추적 확정 여부, 표면 깊이 추정과 상태를 내보냅니다. 기존 파일은 덮어쓰지 않습니다. withheld는 깊이 미산출로 값이 비어 있습니다. experimental은 검토용 추정치이며 confirmed는 추적에만 해당합니다. 정답 대응 여부와 무관하게 모든 추적 출력을 기록하므로 검증 통계와 개수가 다릅니다.

bench_roi.py는 프레임마다 실행 순서를 순환합니다. full은 전체 시차, crop은 모든 추적 박스의 중앙 영역을 포함하는 직사각형을 좌우 136px 및 위아래 12px 확장한 양방향 시차입니다. 원본 x 좌표로 깊이를 계산합니다. sparse는 중앙에 5×4 격자를 놓고 9×9 패치를 수평 정규화 상관으로 대조합니다. 저대비·다중 봉우리·역방향 불일치를 거르고 6점 이상이 남고 사분위 범위가 중앙값의 15% 이하인 경우만 채택합니다.

평가 시점마다 보정된 영상과 추적 박스로 먼저 추정한 뒤 정답을 대조합니다. 시간은 회색조 변환부터 객체별 표면 깊이까지이며 디코딩·검출·추적은 제외합니다. paired_m과 full_paired_m은 해당 방식 및 전체 방식에서 모두 유효한 표본의 중심 기준 오차입니다. lost와 added는 전체 방식 대비 빠지거나 추가된 건수입니다. closing_mps는 유효한 5개 표본이 연속으로 같은 ID일 때만 집계합니다.

### 좌우 경계 재계산

    python tools/encounter-validation/bench_roi.py trial --edge
    python tools/encounter-validation/depth_export.py trial 0 trial/edge00.csv --edge
    python tools/encounter-validation/depth_export.py trial 20 trial/edge20.csv --edge
    (cd tools/encounter-validation && python -m unittest test_edge_depth test_stereo_roi test_stereo_road test_tracked)

SGBM의 128픽셀 탐색 범위 때문에 좌우 경계에서 양방향 유효 영역이 좁아집니다. 기본 영역 방식에서 보류된 박스의 중앙 영역이 영상 좌우 128픽셀에 닿을 때만 해당 가장자리 영역을 다시 분석합니다. 탐색용 여백을 0으로 채워 계산 범위를 확보하고 좌우 5×5 대응 패치가 원본을 벗어나면 제외합니다. 여백이 비용 집계에 영향을 줄 수 있으며 영상 밖의 물체를 추정할 수 없습니다. 박스 내부 유효 개수·분산 기준은 그대로 유지합니다.

--edge는 기본적으로 꺼져 있습니다. CSV의 edge_retry는 추가된 실험값이고 기존 결과는 그대로입니다. 속도 비교 실험에서만 모든 추정치를 연결해 영향을 확인하며 added_closing_mps는 1초 구간 5표본 중 하나 이상이 추가된 경우입니다. added_errors는 추가 거리의 중심 Z 기준 오차입니다. ms_p50과 ms_p95에는 기본 연산과 재계산이 모두 포함됩니다. 실시간 경고 및 앱에 적용하지 않습니다.

### 추적 누락과 3분할 평가

기본과 2분할 실행에 이어 같은 run-tracked.sh 명령에서 --tiles 대신 --triple을 사용합니다. 3분할은 너비 44% 영역을 왼쪽 끝, 중앙, 오른쪽 끝에 배치하고 기존 경계 필터와 중복 제거를 사용합니다. 320 모델을 평가했습니다. 아래 명령은 저장소 루트 기준입니다. combine_views.py는 동일 시점의 기본·2분할 후보를 함께 사용해 보는 별도 PC 실험으로 새 출력 파일에만 기록합니다.

    python tools/encounter-validation/combine_views.py trial
    for seq in 0 20; do
        b=trial/seq$seq-full--combined
        python tools/object-validation/track.py "$b.ndjson" "$b-track.ndjson" --decoder-classpath "trial/decoder.jar:$stdlib"
    done
    python tools/encounter-validation/miss_audit.py trial letterbox tiles combined triple
    python tools/encounter-validation/compare_views.py trial tiles triple

모든 거리에서 일대일 대응 후 2~40m 정답만 집계합니다. unmatched_all_ranges는 거리 정답에 연결되지 않아 거리 필터를 적용할 수 없는 미대응 출력이며 확정 오탐 수가 아닙니다. missed_classes는 정답 분류입니다. 이유는 추적 전 점수 약 0.26 이상 후보에 대해 다음 순서로 중복 없이 분류합니다.

- strong_candidate와 weak_candidate는 같은 그룹과 IoU 0.5 이상인 후보가 있지만 추적 결과에서 대응이 없는 경우입니다. 구분점은 0.40입니다.
- different_group은 다른 분류 그룹 후보와 IoU 0.5 이상입니다.
- partial_overlap은 같은 그룹 후보와 IoU 0.1 이상 0.5 미만입니다.
- no_close_candidate는 위 조건의 후보가 없습니다. 실제 객체 인식 실패의 원인까지 특정하지는 못합니다.

compare_views.py는 영역 방식과 경계 재계산을 포함한 거리 및 단안 속도 평가를 묶습니다. 서로 다른 유효 표본이므로 오차 차이만으로 우열을 판정하지 않습니다.

### 탑승자 추가 검출 실험

검토용 PC에서만 사용합니다. [TensorFlow EfficientDet Lite0 detection metadata v1](https://www.kaggle.com/models/tensorflow/efficientdet/TfLite/lite0-detection-metadata/1) COCO 사전 학습 모델을 별도 준비합니다. 기존 모델 기록상 카탈로그 Apache 2.0이며 SHA-256 2e04c53bfeac0ac2a30c057c7e2a777594ce39baaac35a92f74fb1e8c4fc4e0b가 일치하는 원본만 허용합니다. 가중치와 학습 데이터는 재배포하지 않습니다. 이전 검토 영상 00·20에 더해 16·17번에서 자전거 및 보행자 정답이 함께 있는 첫 26프레임을 선택했습니다. 아래 명령은 기존 실험 파일을 보존하도록 별도 trial 폴더에서 좌측 영상·정답 ZIP·디코더 준비 후 실행합니다.

    python tools/encounter-validation/clip.py 16 26 trial/seq16.mkv
    python tools/encounter-validation/clip.py 17 26 trial/seq17.mkv
    bash tools/encounter-validation/check-vru.sh trial /path/to/efficientdet-lite0.tflite "trial/decoder.jar:$stdlib" 0 20 16 17
    (cd tools/encounter-validation && python -m unittest test_vru_check)

Lyne 320 기본 출력의 사람과 이륜차 주변을 정사각형으로 잘라 320×320 RGB UINT8로 2차 추론합니다. 원래 보행자 후보와 IoU 0.5 이상인 사람과 하단에 겹친 이륜차가 모두 점수 0.5 이상이고 탑승 기하 조건이 맞을 때만 통합합니다. 자전거와 오토바이 후보가 경합하면 원래 분류를 유지합니다. 분류 변경 후 같은 Kotlin 추적기를 다시 실행합니다. 2차 모델은 추적 직전에만 사용하며 정답은 평가에서만 사용합니다.

사이클리스트 정답에는 BICYCLE만, 보행자 정답에는 PEDESTRIAN만 인정합니다. 기존 이륜차 그룹 평가와 구분합니다. 거리 제한 없이 IoU 0.5 일대일 대응을 적용하고 미확정 추적도 포함합니다. unmatched는 무시 영역을 제외한 미대응 출력입니다. gained와 lost는 동일 프레임·정답 ID 기준입니다. 카운터에서 빠진 항목은 0입니다. p50_ms와 p95_ms는 프레임당 추가 크롭과 추론 시간이며 최초 모델 로딩, 기본 검출과 추적은 제외합니다.

3분할은 별도 작업 폴더에 같은 영상과 ZIP을 준비한 뒤 check-vru.sh 명령의 클래스 경로 뒤, 번호 목록 앞에 --triple을 넣습니다. 기본과 3분할은 별도 실행이며 checks 및 verified 파일을 공유하지 마세요. 검토 대상 동영상과 모델만 각자 로컬에 준비하고 정답이나 원본을 외부로 전송하지 않습니다. 추가 모델과 Lyne 모델은 서로 다른 가중치이며 학습 데이터가 독립적이라는 보장은 없습니다.

### 추가 추론 횟수 제한

PC 실험에서 check-vru.sh의 --triple 뒤, 영상 번호 앞에 --one을 지정하면 프레임당 추가 추론을 최대 한 번 수행합니다. 원 검출은 모두 유지합니다. 보행자 분류 후보만 재검사하며 화면상 세로 길이, 동점이면 검출 점수 순으로 고릅니다. 같은 크롭을 요청한 후보는 결과를 공유합니다. 이전 프레임의 결과는 재사용하지 않습니다. 멀리 있거나 가려진 작은 탑승자의 재분류 기회가 줄어들 수 있어 기본 설정은 전체 추가 검사입니다.

세 영역 분석을 마친 폴더에 15번 구간도 추가합니다. 00·20·16·17번이 이미 있으면 다음처럼 재현할 수 있습니다.

    python tools/encounter-validation/clip.py 15 16 trial/seq15.mkv
    bash tools/encounter-validation/check-vru.sh trial /path/to/efficientdet-lite0.tflite "trial/decoder.jar:$stdlib" --triple 15
    python tools/encounter-validation/bench_vru_budget.py trial /path/to/efficientdet-lite0.tflite "trial/decoder.jar:$stdlib" 0 20 16 17 15

bench_vru_budget.py는 기본 검출을 고정하고 같은 영상에서 전체 검사와 1회 제한의 실행 순서를 교대로 바꿉니다. 양쪽 모두 LiteRT CPU 2스레드로 다시 추론한 뒤 Kotlin 추적기로 전달합니다. different_frames는 추적에 넣은 검출 목록(클래스·박스·점수)이 다른 프레임 수입니다. 시간은 워밍업 후 후보 선택, 추가 모델 전처리와 실행, 분류 변경까지만 포함합니다. Kotlin 추적, 원본 디코딩과 3분할 Lyne 비용은 제외합니다.

### 원거리 보행자와 이륜차 탐색

위 3분할 판독 자료와 15번을 준비하고 기존 후보에 의존하지 않는 EfficientDet 별도 검출을 시험합니다. 추가 모델 파일과 추적기 빌드는 앞부분과 같습니다. 두 추론 명령이 완료된 뒤 집계합니다.

    python tools/encounter-validation/far_probe.py trial /path/to/efficientdet-lite0.tflite 15 0 16 17 20
    python tools/encounter-validation/far_probe.py trial /path/to/efficientdet-lite0.tflite --narrow 15 16 17 0 20
    python tools/encounter-validation/far_score.py trial "trial/decoder.jar:$stdlib"
    (cd tools/encounter-validation && python -m unittest discover)

far는 영상 폭 28% 정사각형 3개, narrow는 14% 9개를 영상 중간 높이에 배치합니다. 추가 점수 0.50 이상, 원본 높이 35% 이하만 사용합니다. center는 좁은 영역 가운데 3개에서 0.26 이상 후보를 Kotlin 추적기에 전달합니다. 0.40 미만은 기존 추적 연장에만 쓰입니다. tiny는 center에서 높이 10% 이하만 추가합니다. 크롭 경계 2픽셀 이내, 기존 보행자·이륜차와 IoU 0.35 이상인 추가 후보는 제외합니다. 기존 박스와 점수는 수정하지 않습니다.

이전 탑승자 재분류와 별개인 실험입니다. 기본은 Lyne 320 3분할 단독입니다. 40m 이상과 미만을 나누고 KITTI occlusion 값이 양수이면 가림 표기로 집계합니다. 미대응 출력은 거리 정답을 알 수 없어 전체 거리에서 집계하며 오탐으로 확정하지 않습니다. 추가 시간은 각 영역 전처리 및 모델 실행 시간의 합이며 추적과 병합은 제외합니다. 모든 방식이 같은 영상에서 선택·검토된 탐색 결과입니다.

### 시간축 및 두 모델 일치 비교

공개 [TensorFlow EfficientDet Lite2 detection metadata v1](https://www.kaggle.com/models/tensorflow/efficientdet/TfLite/lite2-detection-metadata/1)을 PC 실험에만 사용합니다. Kaggle 모델 카탈로그의 해당 인스턴스 라이선스는 Apache 2.0입니다. COCO 계열 가중치이며 학습 이미지 권리나 국내 환경에서의 성능을 보장하지 않습니다. 파일 7,557,887바이트, SHA-256 6fd32c84ab1eb0f7e7f3a7a20a20d7df1530daa8378728f7c79571096286bd52. 모델과 데이터는 프로젝트에 포함하지 않습니다. 로컬에서 UINT8 RGB 448×448 입력과 FP32 25개 박스·클래스·점수 및 개수 출력을 확인했습니다. Lite0 입력은 320×320입니다.

위 좁은 영역 실험의 narrow 파일과 3분할 Kotlin 추적 파일을 준비합니다. 새 디렉터리에 모델을 풀고 아래를 실행합니다.

    mkdir -p trial/lite2
    curl -fsSL https://www.kaggle.com/api/v1/models/tensorflow/efficientdet/tfLite/lite2-detection-metadata/1/download -o trial/lite2/model.tar.gz
    tar xOf trial/lite2/model.tar.gz 1.tflite >trial/lite2/1.tflite
    python tools/encounter-validation/far_probe.py trial trial/lite2/1.tflite --narrow 15 0 16 17 20
    python tools/encounter-validation/bench_persistence.py trial "trial/decoder.jar:$stdlib"
    (cd tools/encounter-validation && python -m unittest discover)

center는 Lite0, lite2는 Lite2입니다. 전체 폭 14%의 중앙 3영역을 같은 프레임에서 비교합니다. agreement는 Lite2 후보에 대해 같은 영역의 Lite0에서 점수 0.40 이상, 클래스 일치, IoU 0.50 이상인 별도 후보가 있어야 합니다. 중복 대응을 허용하지 않고 원 점수를 유지합니다. 동일 학습 데이터 계열이라 두 모델의 오류가 독립적이라는 가정은 하지 않습니다.

숫자 1·2·3은 추가 후보에만 적용되는 최소 연속 표본 수입니다. 같은 클래스와 IoU 0.25 이상인 인접 후보를 일대일로 연결하고 350ms 초과 공백, 역순 또는 동일 시각, 해상도 변경, 누락 때 초기화합니다. 원래 검출은 그대로 전달합니다. 2·3표본 조건은 10Hz 원본의 250ms 간격 검토에서 최초 추가 출력을 약 0.2~0.3초 또는 0.5초 늦춥니다. Kotlin 추적 확정에는 별도 시간이 걸립니다. extra_ms는 각 크롭의 연산 시간을 합산한 값입니다. 두 모델은 별도 실행됐고 기기 성능 비교에 사용할 수 없습니다.

### 추적 번호 연속성

check-vru.sh의 00, 16, 17, 20 결과에서 단일 입력 letterbox와 추가 후보 검증 후 verified를 대조한다. letterbox와 triple 파일 내용이 같은 기존 실행은 두 독립 모델 비교로 볼 수 없다. 사용한 디렉터리에 두 입력이 있어야 한다.

    python tools/encounter-validation/identity.py DATA_DIR > identity.json
    python tools/encounter-validation/identity_view.py DATA_DIR 17 case.png

10Hz 원본의 시각으로 KITTI 정답을 찾고 기존 match 함수로 같은 분류군의 IoU 0.5 이상을 일대일 대응한다. 미확정 상자도 포함한다. adjacent는 연속 분석 표본에서 같은 정답이 대응된 횟수이며 returned는 대응이 끊겼다가 돌아온 횟수다. changed는 각각 번호가 바뀐 횟수다. reassigned는 같은 번호가 다른 정답과 대응된 횟수로 앞의 변경 건과 겹칠 수 있다. 겹치는 사람의 경계 상자 오차로도 변경이 집계될 수 있다. 공식 KITTI 점수나 전체 객체 정확도로 해석하지 않는다. 시각화는 첫 연속 변경 사례를 그리며 원본 10Hz 영상, FFmpeg, Pillow, Noto Sans CJK가 필요하다.

### 겹침 이후 번호 표시 비교

303d938과 현재 버전의 build-decoder.sh로 각각 추적기를 컴파일한다. 같은 검출 파일을 object-validation/track.py로 재생한 결과를 BEFORE와 AFTER 폴더에 seq17-full--verified-track.ndjson 등의 기존 이름으로 저장한다. 00, 16, 17, 20의 letterbox와 verified 입력이 필요하다.

    python tools/encounter-validation/identity_compare.py DATA_DIR BEFORE AFTER
    python tools/encounter-validation/merge_view.py DATA_DIR BEFORE AFTER pair.png

검출 상자와 분류가 완전히 같아야 비교한다. 모든 보행자 상자를 정답에 먼저 대응시킨 뒤 확정 번호가 있는 것만 집계한다. counts에서 누락된 사건은 0건이다. 번호 보류로 연속 대응이 감소할 수 있으므로 재할당, 공백 후 변경, 대응 수를 함께 본다. 시각화는 17번 0.8~1.5초의 303d938 번호 1과 3에 해당하는 상자만 강조한다.

### 겹친 보행자 분리 실험

별도 빈 작업 폴더에 기존 10Hz seqN.mkv, seqN-full--triple.ndjson, label_2.zip만 준비한다. N은 0, 15, 16, 17, 20이다. 원본 검출과 구분해 verified 파일을 새로 생성한다. 아래는 tools/encounter-validation에서 실행한다. CP는 build-decoder.sh로 만든 현재 Kotlin 디코더와 표준 라이브러리 클래스 경로다. MODEL은 vru_probe.py에서 해시를 검사하는 기존 EfficientDet Lite0 파일이다.

    python vru_probe.py "$DIR" "$MODEL" --triple 0 15 16 17 20
    python split_people.py "$DIR" 0 15 16 17 20
    for seq in 0 15 16 17 20; do
      for mode in triple verified; do
        base="$DIR/seq$seq-full--$mode"
        python ../object-validation/track.py "$base.ndjson" "$base-track.ndjson" --decoder-classpath "$CP"
      done
    done
    python vru_score.py "$DIR" --triple 0 15 16 17 20
    python split_view.py "$DIR" pair.png
    python -m unittest test_split_people test_identity

한 프레임에서 최대 한 후보를 분리한다. 두 보조 검출 모두 점수 0.6 이상이고 위치와 높이가 원래 상자에 부합해야 한다. 이미 따로 검출된 사람과 중복되거나 350ms 안의 직전 프레임에서 각자 다른 상자와 대응하지 못하면 원래 상자를 유지한다. split-first.json은 직전 프레임 조건 추가 전의 기록이다. 연속 확인은 전 시점의 분리 결과를 다시 사용할 수 있어 오류가 이어질 수 있다. 보조 검출은 PC 전용이며 단말 배포는 별도 검토한다.

### 겹침 의심 영역만 재추론

이전 절의 DIR, MODEL, CP 환경을 사용한다. OUT은 새 폴더로 지정한다. 비교 실행은 같은 프레임에서 전체 후보 처리와 선별 처리를 번갈아 먼저 실행한다. 각각 별도 이력을 유지한다. --gated 실행은 전체 후보 추론을 하지 않는다.

    python split_budget.py "$DIR" "$MODEL" 0 15 16 17 20 > costs.json
    python split_cost_view.py costs.json costs.png
    python split_budget.py --gated "$OUT" "$DIR" "$MODEL" 0 15 16 17 20 > selected.json
    for seq in 0 15 16 17 20; do
      name=seq$seq-full--verified
      python ../object-validation/track.py "$OUT/$name.ndjson" "$OUT/$name-track.ndjson" --decoder-classpath "$CP"
      cmp "$OUT/$name-track.ndjson" "$DIR/$name-track.ndjson"
    done
    python -m unittest test_split_budget test_split_people test_identity

이전 350ms의 두 보행자와 각각 IoU 0.1 이상인 넓은 상자 중 두 번째 겹침이 큰 후보 하나만 검사한다. 첫 시점, 긴 공백, 겹침 없음은 추가 모델을 건너뛴다. 동시에 두 쌍이 겹치면 하나를 놓칠 수 있다. 시간은 CPU 2스레드, 1회 준비 추론 이후 후보 선택부터 보조 검출과 분리 판단까지 측정한다. 영상 읽기, 기본 검출, 추적, 파일 기록은 제외한다. 전체 평균에는 건너뛴 시점이 포함된다.

### Android MP4 실험과 Kotlin 비교

MP4와 기본 Lyne 객체 모델을 선택한 뒤 일시정지한다. 상단의 ‘분리 Lite0’를 눌러 [EfficientDet Lite0 metadata v1](https://www.kaggle.com/models/tensorflow/efficientdet/TfLite/lite0-detection-metadata/1) TFLite 원본을 선택한다. 기존 모델 등록 문서에서 해당 가중치 변형의 Apache 2.0을 확인했다. 크기 4,563,519바이트, SHA-256 2e04c53bfeac0ac2a30c057c7e2a777594ce39baaac35a92f74fb1e8c4fc4e0b만 허용하며 파일은 저장소에 추가하지 않는다. 보조 기능은 로컬에서 선택한 현재 영상에만 적용된다. 가로로 밀어 다른 조작 항목을 볼 수 있다. ‘분리 끄기’로 해제한다.

연속 재생 또는 0.25초 전진 중 상단에 나타나는 ‘분리 대기’는 조건에 맞는 영역이 없음을, ‘기본 유지’는 보조 검출을 채택하지 않았음을, ‘2명 후보’는 두 상자를 채택했음을 뜻한다. 실패 시 기존 객체 검출을 유지한다. 두 사람으로 확정하거나 실시간 경고를 내지 않는다. 입력은 320×320 RGB UINT8, 출력은 FP32 박스 25개와 분류, 점수, 개수다. CPU 스레드 두 개를 사용한다.

저장한 checks 파일이 있는 위 DIR을 사용해 저장소 루트에서 다음을 실행한다. 검증용 TSV는 저장소 외부에 둔다.

    export DG_SPLIT_FIXTURE="$DIR/person-reference.tsv"
    export DG_SPLIT_MODEL="$MODEL"
    python tools/encounter-validation/split_fixture.py "$DIR" > "$DG_SPLIT_FIXTURE"
    ./gradlew :app:testDebugUnitTest -PdriveguardCameraReview=true --rerun-tasks

테스트는 원본 파일 해시와 PC의 보행자 검출값을 확인한다. Kotlin이 선택한 영역과 보행자 출력이 PC와 같은지 대조한다. Android Bitmap 리사이즈와 실제 휴대전화 Interpreter 출력은 별도 검증한다. 환경변수가 없으면 해당 비교 테스트는 건너뛴다.
