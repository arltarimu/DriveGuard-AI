# DriveGuard AI

안드로이드 스마트폰에서 카메라와 센서를 활용하는 실험용 운전자 보조 프로젝트입니다. PC와 Android에서 실제 EfficientDet Lite0 모델로 MP4 영상을 분석하고, Android 후면 기본 카메라에도 같은 로컬 추론을 적용합니다. 한국어 UI에서 인식 박스, 추적 ID, 영상 시각, 시야 상태를 확인할 수 있습니다. MP4에서는 흰색·노란색 차선 표식과 두 경계 사이의 검토 영역을 표시합니다. 위험 후보는 별도로 켜는 재생 검토 기능입니다. 후면 카메라에서는 무음 MP4 순환 녹화와 수동 구간 보호 및 휴대폰 충격 후보에 따른 인접 구간 자동 보호를 지원합니다. 수동 관측 기반 결빙 조건 검토와 녹화 백업 ZIP을 제공합니다.

## 실행

- [납품 범위와 완료 조건](DELIVERY_STATUS.md)에서 마스터 지시서별 구현·검증 상태를 확인할 수 있습니다.
- Android 설치와 MP4 열기, 설정, 로그 내보내기는 [사용 가이드](USER_GUIDE.md)를 참고하세요.
- Windows 11과 Linux에서 PC 분석 및 APK를 재현하려면 [개발 환경](docs/DEVELOPMENT.md)을 참고하세요.
- 구현 범위와 다음 작업은 [진행 기록](PROGRESS.md), [요구사항](REQUIREMENTS.md), [로드맵](ROADMAP.md)에 있습니다.
- [테스트 결과](TEST_REPORT.md), [성능 기록](BENCHMARK.md), [기기 검증](HARDWARE_COMPATIBILITY.md)을 확인할 수 있습니다.

도로 안전에 관한 판단은 운전자가 해야 합니다. DriveGuard AI는 실험용이며 안전 인증을 받지 않았습니다.

## 구조

- `app/` Kotlin Android 앱, 카메라·MP4 입력, LiteRT, 화면 및 로컬 로그
- `core/` JVM에서 테스트 가능한 객체 추적 및 재생 검토 후보
- `pc/` Python 영상 분석, 인식 박스와 검토 후보, MP4·NDJSON 내보내기 및 백업 검증
- `training/` 노면 분류 학습과 INT8 변환용 스크립트. 학습 데이터는 별도 준비
- `scripts/`, `tests/` 빌드, 시험 영상 준비, 자동 검증
