최신 변경 8ecce50 • 시각화 핵심 기능. DriveGuard-Lyne/tools/lane-validation/README.md 마지막 절부터 읽는다. PC YOLOP와 기본 단말용 보라색 경계 표시를 구분한다. checks/violet.log가 최신 빌드 기록이다.

# DriveGuard AI 인수인계 | 2026-12-14

**현재 검증 9/28. APK 생성 금지.** 23/28 이상과 별도 사전 검증 조건을 모두 충족해야 한다. assemble, package, install, 일반 build, APK가 생성되는 연결 테스트 및 CI를 실행하지 않는다. 원본 .github/workflows/ci.yml도 assembleDebug를 호출하므로 자동 실행에 유의한다. 이전 APK는 최신 결과물이 아니다. 이 ZIP은 개발 인계용이다.

## 다음 에이전트에게 복사할 지시문

> DriveGuard AI를 Lyne-ADAS 기반으로 이어서 개발하라. 00_START_HERE.md, 01_NEXT.md, DriveGuard-Lyne/docs/validation/READINESS.md와 legacy-DriveGuardAI/REQUIREMENTS.md를 먼저 읽어라. 현재 소스 8ecce50에서 시작하고 이전 앱으로 되돌리지 마라. 목표는 LG V50 단독 오프라인 위험 보조 시스템이다. 차량 제어 금지, 데이터 전송·유료·관리자 작업은 별도 승인 필요. 검증되지 않은 경고를 실시간에 켜지 마라. 7개 항목 23/28 이상과 사전 검증을 모두 충족하기 전 APK를 만들지 마라. 시각화를 핵심 기능으로 우선한다. 보라색 마스크의 곡선 정렬·깜빡임과 오표시를 검증한 뒤 미완료 보행자 분리 독립 구간 시험을 이어간다. KITTI 13·19·11의 시작 프레임 오프셋을 검증하고, 아래 절차에 따라 기존 조건을 바꾸지 말고 결과를 비교하라. 그래프와 실제 영상 오버레이를 보여주고 실패 사례도 기록하라. 이후 미완료 항목을 우선순위대로 계속 개발하라. 실물 장비가 없어도 다른 작업은 계속하라. 원본과 미커밋 변경을 보존하고 매 단계 Git과 한국어 문서로 남겨라.

## 무엇을 열어야 하는가

- DriveGuard-Lyne/ 가 현재 프로젝트. 브랜치 driveguard/lyne, HEAD 8ecce50ce996ff6d7c954cd220bbb437c4179c16. README는 업스트림 문서다. DRIVEGUARD.md는 초기 안내이며 최신 판단은 docs/validation/READINESS.md의 날짜순 후반 기록과 아래 제한을 우선한다.
- legacy-DriveGuardAI/ 는 이전 프로젝트 d6e026e의 참조본이다. REQUIREMENTS.md는 마스터 요구 요약, AGENTS.md는 개발 원칙, MODEL_REGISTRY.md는 모델 자료다. 이전 앱의 빌드·배포 문구는 현재 금지 조건을 대체하지 않는다. 요구사항 요약은 원 대화 전문이 아니다.
- work-in-progress/ 는 기본 소스에 적용되지 않은 파일이다. clip.py 전체본과 clip.patch는 같은 변경이다. 둘 중 하나만 사용한다. run-split-window.sh는 새 파일이다. legacy-uncommitted.diff와 legacy/는 구 앱의 별도 수정으로 새 프로젝트와 합치지 않는다.
- checks/에는 최근 Android JVM 검사 XML과 실행 로그, 인계 시 재실행한 Python 검사 51개, 오프라인 차선 좌표 뷰어 lanes.html, 자차 궤적 및 보조 추론 비용 그래프가 있다. 뷰어는 원본 도로 영상이나 실기기 캡처가 아니다.
- history/에는 커밋별 원본 해시와 제목, 작성자 정보를 가린 변경 패치, 소스 트리 해시, 제외 가중치 SHA-256이 있다. APK, 키, 계정, SDK, 캐시, 도로 원본, 모델 가중치 파일은 포함하지 않았다. 외부 모델은 라이선스와 사용 조건을 별도로 확인한다.

## Git 복구

동일 워크스페이스가 있으면 /workspace/DriveGuard-Lyne에서 git status와 git rev-parse HEAD부터 확인한다. 기존 작업 트리에 패치를 중복 적용하지 않는다. 새 환경에서는 ZIP의 소스만 열어 검토하거나 아래처럼 **별도 빈 경로**에 원본을 복구한다. Git Bash 기준 ZIP 루트에서 실행한다. 원본 저장소의 모델 다운로드도 수반하므로 라이선스 검토 후 사용한다.

    git clone --no-checkout https://github.com/Sherin-SEF-AI/Lyne-ADAS.git restored
    cd restored
    git switch -c driveguard/lyne e3affdec59334aa2a742f5cc66721b39e480735b
    git am ../history/changes.mbox
    git rev-parse "HEAD^{tree}"
    sha256sum -c ../history/omitted-models.sha256

최종 트리 6c90f05ac17ff98a3a978db5965a05f8540e1117와 일치해야 한다. 복구 후 반드시 대조한다. 새 커밋의 작성자 및 시각 정보 차이로 커밋 자체의 해시는 달라진다. 원격 push 금지. 오프라인 스냅샷만 사용할 경우 원본 .tflite와 .pt가 없어 일부 실험은 실행할 수 없다.

## 재현 환경

Linux 클라우드, JDK 17 계열 권장, Android SDK 36, minSdk 26. 저장소 wrapper는 Gradle 8.11.1이고 마지막 클라우드 검사는 별도 8.9와 오프라인 의존성 캐시를 사용했다. 새 환경에서 동일 빌드 재현 미확인. Windows 11/RTX 5070 PC, LG V50 LM-V500N, BMW 118d 실물 검증은 모두 대기. 기존 클라우드는 KVM이 없어 에뮬레이터 실행 미완료. 로컬 캐시 경로와 /dev/shm 파일은 영구 자료가 아니다.

    cd DriveGuard-Lyne
    python -m venv .venv
    source .venv/bin/activate
    python -m pip install -r tools/object-validation/requirements.txt
    python -m unittest discover -s tools/encounter-validation
    python -m unittest discover -s tools/lane-validation
    python -m unittest discover -s tools/object-validation
    bash gradlew :app:testDebugUnitTest -PdriveguardCameraReview=true

Windows는 .venv\Scripts\activate 와 gradlew.bat 사용. FFmpeg, OpenCV, Pillow, Kotlin 컴파일용 Gradle lib가 필요하다. 상세 절차는 tools/ 아래 세 검증 디렉터리와 ego-validation/README.md 참조. 선택형 DG_SPLIT_FIXTURE, DG_SPLIT_MODEL이 없으면 해당 테스트가 추가로 건너뛰어진다. 원래 /workspace에서는 work/android-env, work/gradle-8.9/bin/gradle, work/cloud-maven.init.gradle와 --offline --max-workers=2 조합을 사용했다. 새 환경에 클라우드 전용 저장소 설정을 복사하지 않는다.
