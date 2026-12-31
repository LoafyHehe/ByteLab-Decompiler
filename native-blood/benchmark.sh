#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
BLOOD_DIR="${ROOT_DIR}/native-blood"
TARGET_FILE="${1:-}"
OUT_DIR="${2:-${BLOOD_DIR}/bench-out}"
mkdir -p "${OUT_DIR}"

JSON_OUT="${OUT_DIR}/benchmark-results.json"
MD_OUT="${OUT_DIR}/benchmark-results.md"

now_ms() {
  python3 - <<'PY' 2>/dev/null || date +%s000
import time
print(int(time.time() * 1000))
PY
}

measure_cmd() {
  local label="$1"
  shift
  local log_file="${OUT_DIR}/${label}.log"
  local start_ms end_ms elapsed status
  start_ms="$(now_ms)"
  if "$@" >"${log_file}" 2>&1; then
    status="ok"
  else
    status="failed"
  fi
  end_ms="$(now_ms)"
  elapsed=$(( end_ms - start_ms ))
  echo "${label}|${status}|${elapsed}"
}

RESULTS=()

if command -v blood >/dev/null 2>&1; then
  BLOOD_VER="$(blood --version 2>/dev/null || echo 'unknown')"
  RESULTS+=("$(measure_cmd "blood_check" bash -c "cd '${BLOOD_DIR}' && blood check")")
  RESULTS+=("$(measure_cmd "blood_test"  bash -c "cd '${BLOOD_DIR}' && blood test")")
  RESULTS+=("$(measure_cmd "blood_run"   bash -c "cd '${BLOOD_DIR}' && blood run")")
else
  BLOOD_VER="not_installed"
  RESULTS+=("blood_check|skipped|0")
  RESULTS+=("blood_test|skipped|0")
  RESULTS+=("blood_run|skipped|0")
fi

if [ -n "${TARGET_FILE}" ] && [ -f "${TARGET_FILE}" ]; then
  if [ -x "${ROOT_DIR}/native-rust/target/release/bytelab-cli" ]; then
    RESULTS+=("$(measure_cmd "rust_triage"  "${ROOT_DIR}/native-rust/target/release/bytelab-cli" triage "${TARGET_FILE}")")
    RESULTS+=("$(measure_cmd "rust_entropy" "${ROOT_DIR}/native-rust/target/release/bytelab-cli" entropy "${TARGET_FILE}")")
  else
    RESULTS+=("rust_triage|skipped|0")
    RESULTS+=("rust_entropy|skipped|0")
  fi

  if command -v python3 >/dev/null 2>&1 && [ -f "${ROOT_DIR}/python-tools/bytelab_toolkit.py" ]; then
    RESULTS+=("$(measure_cmd "python_media_audit" python3 "${ROOT_DIR}/python-tools/bytelab_toolkit.py" media-audit "${TARGET_FILE}")")
  else
    RESULTS+=("python_media_audit|skipped|0")
  fi
fi

# Emit Markdown report (includes compiler log snippets for any failing step)
{
  echo "# ByteLab Benchmark Report"
  echo ""
  echo "- Blood version: \`${BLOOD_VER}\`"
  echo "- Target file: \`${TARGET_FILE:-synthetic-only}\`"
  echo ""
  echo "| Benchmark | Status | Elapsed (ms) |"
  echo "| --- | --- | ---: |"
  for row in "${RESULTS[@]}"; do
    IFS='|' read -r name status elapsed <<< "${row}"
    echo "| \`${name}\` | ${status} | ${elapsed} |"
  done

  for row in "${RESULTS[@]}"; do
    IFS='|' read -r name status elapsed <<< "${row}"
    log_file="${OUT_DIR}/${name}.log"
    if [ "${status}" = "failed" ] && [ -s "${log_file}" ]; then
      echo ""
      echo "## Failure Log: \`${name}\`"
      echo ""
      echo '```text'
      tail -n 60 "${log_file}"
      echo '```'
    fi
  done
} > "${MD_OUT}"

# Emit JSON report
{
  echo "{"
  echo "  \"blood_version\": \"${BLOOD_VER}\","
  echo "  \"target_file\": \"${TARGET_FILE:-synthetic-only}\","
  echo "  \"results\": ["
  local_idx=0
  total="${#RESULTS[@]}"
  for row in "${RESULTS[@]}"; do
    IFS='|' read -r name status elapsed <<< "${row}"
    local_idx=$(( local_idx + 1 ))
    comma=","
    if [ "${local_idx}" -eq "${total}" ]; then comma=""; fi
    echo "    { \"name\": \"${name}\", \"status\": \"${status}\", \"elapsed_ms\": ${elapsed} }${comma}"
  done
  echo "  ]"
  echo "}"
} > "${JSON_OUT}"

cat "${MD_OUT}"
echo ""
echo "Saved JSON : ${JSON_OUT}"
echo "Saved MD   : ${MD_OUT}"
