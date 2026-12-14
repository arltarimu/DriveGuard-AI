# 1초 자차 위치 검증

공식 [KITTI Odometry](https://www.cvlibs.net/datasets/kitti/eval_odometry.php) 00~10의 카메라 자세와 촬영 시각만 사용합니다. 데이터는 KITTI의 CC BY-NC-SA 3.0 조건을 확인하고 비상업 연구에 사용하세요. 원본 데이터와 영상은 소스·앱에 포함하지 않습니다. Geiger, Lenz, Urtasun, CVPR 2012.

저장소 루트에서 비어 있는 실험 폴더를 지정합니다. JDK 17, Gradle 8.9 배포본의 Kotlin 컴파일러, Python 3, Bash, unzip이 필요합니다.

    mkdir -p trial
    curl -fL https://s3.eu-central-1.amazonaws.com/avg-kitti/data_odometry_poses.zip -o trial/gt.zip
    curl -fL https://s3.eu-central-1.amazonaws.com/avg-kitti/data_odometry_calib.zip -o trial/times.zip
    KOTLIN_COMPILER_LIBS=/path/to/gradle-8.9/lib bash tools/ego-validation/all.sh trial > trial/result.json

SHA-256 기준값

- gt.zip a969190799bb3fc4a15f5f0675b1ee6b7067292599b3269bdafc1e5ba883b9e1
- times.zip fa45d2bbff828776e6df689b161415fb7cd719345454b6d3567c2ff81fa4d075

전방 카메라 좌표에서 x는 우측, z는 전방입니다. 현재와 세 프레임 전 자세 차이로 평면 속도와 회전율을 구합니다. 현재까지의 관측만 예측에 사용합니다. 실제 시각 기준 1초 뒤 위치는 인접 기준 자세의 평면 위치를 선형 보간합니다. 속도만 적용한 직진 조건과 같은 속도에서 회전율을 추가한 조건을 동일한 시점에 대조합니다. 평균과 95백분위는 유효 시점별 평면 거리 오차입니다. 전후 표본 확보를 위해 각 시퀀스 처음 3장과 끝 10장을 뺀 뒤, 입력 물리 범위와 시간 간격을 확인합니다. 회전 구간은 입력 회전율 절댓값이 0.1rad/s 이상인 시점입니다.

초기 00번 결과 ego00-nominal.json은 [evo의 00번 파일](https://raw.githubusercontent.com/MichaelGrupp/evo/master/test/data/KITTI_00_gt.txt)과 10Hz 고정 간격으로 구한 참고값입니다. 공식 파일과 SHA-256이 동일했습니다. 실제 촬영 시각을 사용한 ego-kitti.json을 우선합니다. 01~10은 추가 검사입니다. 연속 시점은 서로 겹치며 독립적인 운전 사건 수를 뜻하지 않습니다. 이 검사는 위치 기록을 입력과 정답으로 나누어 사용한 운동 모델 실험입니다. GPS·IMU의 지연·오차, 카메라 외부 보정과 영상 투영은 별도 검증이 필요합니다.

### 가속도 실험

all.sh의 JSON 출력을 report.json으로 저장한 뒤 아래 명령으로 그림을 만든다. NumPy, Pillow와 Linux Noto Sans CJK 글꼴이 필요하다.

    python tools/ego-validation/plot.py DATA_DIR report.json trajectory.png

과거 약 0.4초간 변화가 선형에 가까울 때만 가속도와 회전율을 고정해 속도 벡터를 적분한다. 기록 간격이 150ms를 넘거나 가속도 범위와 잔차 검사를 실패하면 기존 등속 모델을 쓴다. 08번에서 회전율 절댓값 0.2rad/s 초과, 속도 5m/s 초과 중 오차 감소 및 증가가 각각 가장 큰 예시다. 궤적 끝은 Kotlin 계산값과 일치하는지 확인한다. 중간 경로는 같은 식을 파이썬으로 재계산한다. 기존 시퀀스를 개발에 재사용했으며 별도 독립 시험은 아니다.

### 회전율 변화 비교

MP4를 일시정지하고 영상과 시각이 일치하는 센서 CSV를 불러온 후 ‘회전 실험’을 누른다. ‘기본 진로로’를 누르면 같은 시점에서 기존 계산으로 돌아간다. 재생을 시작하면 기본으로 초기화한다. 실험 중에는 등속 모델을 전제로 하는 교차 분석을 숨긴다. 전체화면에서는 기본 계산만 표시한다.

최근 0.19~0.34초의 회전율 기울기를 추정한다. 표본 사이 간격이 150ms를 넘거나 잔차 및 물리 범위 검사를 통과하지 못하면 회전율을 고정한다. 가속도 보정은 별도로 판단한다. 20구간 중점 적분으로 최대 1초까지 계산한다. 이력 부족 등으로 두 보정이 모두 제외되면 기본과 같은 선이 보인다. 00번에서 2~4프레임과 변화량 배율을 탐색했으며 나머지 구간도 이전 개발에 사용했다.

    python tools/ego-validation/yaw_plot.py report.json yaw.png

Pillow와 Noto Sans CJK로 all.sh의 요약 JSON을 그린다. 가로 막대는 차선 오차가 아닌 자차의 1초 후 횡방향 위치 오차를 나타낸다.

### CSV 처리 상태 검증

실험을 켜면 계산에 사용한 값에 따라 기본 진로, 가속도만, 회전율 변화만, 가속도와 회전율 변화를 구분한다. 센서 기록이 없거나 150ms를 초과하면 보류한다. 입력 범위 초과 및 화면에 표시 가능한 점 두 개 미만도 구분한다.

    bash tools/ego-validation/all.sh DATA_DIR > report.json 2> modes.log
    python tools/ego-validation/modes.py modes.log > modes.csv

ProjectionAudit.kt가 과거 자세에서 구한 입력을 DG1 CSV로 변환해 앱 파서로 다시 읽는다. 시험용 화각 80×48도, 높이 1.4m, 피치 3도를 사용한다. 기준 시각마다 기본과 실험 결과를 대조하며 동일한 모델의 보정값으로 표시 상태를 검사한다. 정답 위치와 비교하는 독립 검사가 아니며 실제 화면의 픽셀 위치는 검증하지 않는다.
