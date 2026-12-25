#!/usr/bin/env bash
# 下载内置离线 TTS 的二进制依赖（sherpa-onnx AAR + 中文多发音人模型）。
# 大二进制不入 Git；本地构建或 CI 构建前执行一次即可。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SHERPA_VERSION="${SHERPA_VERSION:-2.0.4}"
MODEL_NAME="${MODEL_NAME:-vits-icefall-zh-aishell3}"
CACHE="${OFFLINE_TTS_CACHE:-${HOME}/.cache/legado-offline-tts}"

AAR_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v${SHERPA_VERSION}/sherpa-onnx-${SHERPA_VERSION}.aar"
MODEL_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/${MODEL_NAME}.tar.bz2"
AAR_CACHE="${CACHE}/sherpa-onnx-${SHERPA_VERSION}.aar"
MODEL_CACHE="${CACHE}/${MODEL_NAME}.tar.bz2"

mkdir -p "${CACHE}" "${ROOT}/app/libs" "${ROOT}/app/src/main/assets/offline_tts/${MODEL_NAME}"

if [[ ! -s "${AAR_CACHE}" ]]; then
  echo "Downloading sherpa-onnx ${SHERPA_VERSION} AAR..."
  curl -fL --retry 3 -o "${AAR_CACHE}" "${AAR_URL}"
fi

if [[ ! -s "${MODEL_CACHE}" ]]; then
  echo "Downloading ${MODEL_NAME} model..."
  curl -fL --retry 3 -o "${MODEL_CACHE}" "${MODEL_URL}"
fi

echo "Repacking AAR (arm64-v8a + armeabi-v7a only)..."
python3 - "${AAR_CACHE}" "${ROOT}/app/libs/sherpa-onnx-${SHERPA_VERSION}.aar" <<'PY'
import sys, zipfile
src, dst = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as zout:
    for item in zin.infolist():
        if item.filename.startswith("jni/x86"):
            continue
        zout.writestr(item, zin.read(item.filename))
PY

echo "Extracting model assets..."
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR}"' EXIT
tar xjf "${MODEL_CACHE}" -C "${TMP_DIR}"
cp "${TMP_DIR}/${MODEL_NAME}/model.onnx" \
   "${TMP_DIR}/${MODEL_NAME}/lexicon.txt" \
   "${TMP_DIR}/${MODEL_NAME}/tokens.txt" \
   "${TMP_DIR}/${MODEL_NAME}/speakers.txt" \
   "${ROOT}/app/src/main/assets/offline_tts/${MODEL_NAME}/"

echo "Offline TTS assets ready: ${ROOT}/app/libs/sherpa-onnx-${SHERPA_VERSION}.aar"
echo "Model assets: ${ROOT}/app/src/main/assets/offline_tts/${MODEL_NAME}/"