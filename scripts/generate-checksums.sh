#!/usr/bin/env bash
set -euo pipefail

# Tạo danh sách mã băm SHA-256 cho toàn bộ tệp phát hành trong thư mục đích
DIST_DIR="${1:-target/dist}"
OUTPUT_FILE="${2:-${DIST_DIR}/SHA256SUMS.txt}"

if [ ! -d "${DIST_DIR}" ]; then
    echo "Error: Distribution directory does not exist: ${DIST_DIR}" >&2
    exit 1
fi

TMP_FILE="$(mktemp)"
trap 'rm -f "${TMP_FILE}"' EXIT

if command -v sha256sum >/dev/null 2>&1; then
    HASH_CMD="sha256sum"
elif command -v shasum >/dev/null 2>&1; then
    HASH_CMD="shasum -a 256"
else
    echo "Error: Neither sha256sum nor shasum is available on this system." >&2
    exit 1
fi

(
    cd "${DIST_DIR}"
    shopt -s nullglob
    FILES=()
    for file in *.exe *.msi *.dmg *.pkg *.deb *.rpm *.zip *.tar.gz; do
        if [ -f "${file}" ]; then
            FILES+=("${file}")
        fi
    done

    if [ "${#FILES[@]}" -eq 0 ]; then
        echo "Error: No release artifacts found in ${DIST_DIR}." >&2
        exit 1
    fi

    ${HASH_CMD} "${FILES[@]}" > "${TMP_FILE}"
)

mv "${TMP_FILE}" "${OUTPUT_FILE}"
echo "Generated SHA-256 checksums at ${OUTPUT_FILE}:"
cat "${OUTPUT_FILE}"
