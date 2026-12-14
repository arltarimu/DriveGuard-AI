# 실제 야간 저조도 보정 검증

BDD100K 검증 세트는 실제 주행에서 추출한 정지 이미지, 시간대, 장면, 날씨, 객체 박스를 제공합니다. 공개 FiftyOne 변환본에서 검증용 주석과 선택한 JPEG만 내려받아 연구 목적으로 로컬에서 사용했습니다. 촬영 영상의 전체 시퀀스는 제공된 이미지 평가 범위에 포함되지 않습니다. [BDD100K 논문](https://arxiv.org/abs/1805.04687) · [고정 변환본과 데이터 고지](https://huggingface.co/datasets/dgural/bdd100k/blob/c2e7f266756bcd07b87f1a45a35937c8eac20241/README.md)

변환본의 데이터 고지는 연구·교육·비영리 용도를 허용하고 상업용 권한을 별도로 규정합니다. BDD100K 소스코드의 BSD-3-Clause 조건과 구별했습니다. 원본 JPEG와 원본 주석은 배포 파일에서 제외합니다. [데이터 이용 조건](https://doc.bdd100k.com/license.html#license)

## 재현

`docs/DEVELOPMENT.md`의 PC 의존성을 준비합니다. 다음 Bash 명령은 주석과 선정한 이미지를 프로젝트 밖 시험 디렉터리에 저장합니다. 데이터 고지에 따라 사용합니다.

```bash
root=/path/to/local-bdd-validation
source_url=https://huggingface.co/datasets/dgural/bdd100k/resolve/c2e7f266756bcd07b87f1a45a35937c8eac20241
mkdir -p "$root/data"
curl -fLsS "$source_url/samples.json" -o "$root/samples.json"
printf '%s  %s\n' 1e8853904e2926c434557bb90a36b1638ac03ebb77adfc21f04d821a6a998a09 \
  "$root/samples.json" | sha256sum -c -
python -m pc.evaluate_lighting "$root/samples.json" --list-images > "$root/paths.txt"
while IFS= read -r image_path; do
  curl -fLsS "$source_url/$image_path" -o "$root/$image_path" || break
done < "$root/paths.txt"
python -m pc.evaluate_lighting "$root/samples.json" --image-root "$root" \
  > "$root/night-comparison.json"
```

맑은 날의 `daytime`, `dawn/dusk`, `night` 각각에서 `city street`, `highway`당 20장을 선택합니다. 파일명 SHA-256 순으로 고정하고, 서로 다른 조건 사이에도 파일명의 첫 8자리 접두어를 중복 사용하지 않습니다. 해당 접두어는 중복 가능성을 줄이는 기준이며 촬영 경로 식별자가 아닙니다. 모델 출력과 상관없이 표본을 선정했습니다.

박스 크기·가림 필터 없이 모델이 지원하는 7개 클래스를 IoU 0.50에서 평가합니다. BDD100K의 `pedestrian`, `rider`는 모두 모델의 `PERSON`에 대응합니다. 두 모드는 동일 이미지의 실행 순서를 번갈아 처리하며, 감마 선택 모드에도 저조도가 아닌 입력은 원본을 사용합니다. 평가 중 재학습과 임계값 조정은 하지 않았습니다. 클래스별·시간대별 집계와 모델·주석 SHA-256이 JSON에 포함됩니다. [실측 결과](../BENCHMARK.md)
