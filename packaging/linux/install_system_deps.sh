#!/usr/bin/env bash
set -euo pipefail

MODE="${1:-ci}"
case "$MODE" in
    ci)
        PACKAGES=(desktop-file-utils ffmpeg libegl1 libgl1 libxkbcommon0 libdbus-1-3)
        ;;
    release)
        PACKAGES=(desktop-file-utils file libfuse2 libegl1 libgl1 libxkbcommon0 libdbus-1-3 patchelf unzip)
        ;;
    *)
        echo "Usage: $0 {ci|release}" >&2
        exit 1
        ;;
esac

if [[ -f /etc/apt/apt-mirrors.txt ]] && grep -q "ec2\.archive\.ubuntu\.com" /etc/apt/apt-mirrors.txt; then
    echo "::notice::Replacing degraded EC2 apt mirror in /etc/apt/apt-mirrors.txt"
    printf '%s\n' \
        "https://archive.ubuntu.com/ubuntu" \
        "http://archive.ubuntu.com/ubuntu" \
        "https://mirrors.edge.kernel.org/ubuntu" \
        | sudo tee /etc/apt/apt-mirrors.txt >/dev/null
fi

if [[ -f /etc/apt/sources.list.d/ubuntu.sources ]] && grep -q "ec2\.archive\.ubuntu\.com" /etc/apt/sources.list.d/ubuntu.sources; then
    echo "::notice::Replacing degraded EC2 apt mirror in /etc/apt/sources.list.d/ubuntu.sources"
    sudo sed -i -E 's|https?://[a-z0-9-]+\.ec2\.archive\.ubuntu\.com/ubuntu|https://archive.ubuntu.com/ubuntu|g' \
        /etc/apt/sources.list.d/ubuntu.sources
fi

APT_OPTS=(
    -o Acquire::http::Timeout=15
    -o Acquire::https::Timeout=15
    -o Acquire::Retries=2
    -o Acquire::ForceIPv4=true
)

sudo timeout 180 apt-get "${APT_OPTS[@]}" update
sudo timeout 300 apt-get "${APT_OPTS[@]}" install -y --no-install-recommends "${PACKAGES[@]}"
