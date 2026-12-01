#!/usr/bin/env bash
# 배포 서버에 색인할 실제 자료를 한 폴더로 모은다. 사용법: scripts/build-seed.sh "<S32K312EVB 파일 모음 경로>" [출력 폴더=seed-docs]
# 색인: docker compose run --rm -v "$PWD/seed-docs:/seed:ro" app --app.ingest-dir=/seed --spring.main.web-application-type=none
set -euo pipefail
SRC=${1:?S32K312EVB 파일 모음 경로를 주세요}
OUT=${2:-seed-docs}
mkdir -p "$OUT"

# 보드 자료
for f in S32K312EVB-Q172-HW-UM.pdf S32K312EVB-Q172_PackRevA3_Schematic.pdf S32K312_IOMUX.xlsx HC-SR04.pdf; do
  cp "$SRC/$f" "$OUT/"
done

# RTD(MCAL) 모듈: 사용자 매뉴얼 + S32K344 예제(S32K312와 같은 S32K3 계열, LED 핀 PTA29 동일)
for m in Dio Port Adc Mcu Gpt Pwm Icu Spi I2c Uart Can_43_FLEXCAN; do
  d=$(ls -d "$SRC"/RTD/${m}_TS_* | head -1)
  cp "$d"/doc/*_UM.pdf "$OUT/"
  for ex in "$d"/examples/S32DS/S32K3XX/*S32K344; do
    n=$(basename "$ex")
    case "$n" in *_Ip_*) continue ;; esac  # MCAL보다 한 단계 아래(IP 계층) 예제는 제외
    # 파일 이름이 문서 키라서 main.c가 서로 덮어쓰지 않게 예제 이름을 붙인다.
    cp "$ex/src/main.c" "$OUT/${n}_main.c"
    [ -f "$ex/description.txt" ] && cp "$ex/description.txt" "$OUT/${n}_description.txt"
  done
done

ls -1 "$OUT" | wc -l | xargs echo "files:"
du -sh "$OUT"
