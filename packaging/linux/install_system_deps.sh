#!/usr/bin/env bash
set -euo pipefail

MODE="${1:-ci}"
case "$MODE" in
    ci)
        PACKAGES=(desktop-file-utils ffmpeg libegl1 libgl1 libxkbcommon0 libdbus-1-3)
        ;;
    release)
        PACKAGES=(desktop-file-utils ffmpeg file libfuse2 libegl1 libgl1 libxkbcommon0 libdbus-1-3 patchelf unzip)
        ;;
    *)
        echo "Usage: $0 {ci|release}" >&2
        exit 1
        ;;
esac

set_ubuntu_mirror() {
    local primary="$1"
    if [[ -f /etc/apt/apt-mirrors.txt ]]; then
        printf '%s\n' \
            "$primary" \
            "https://mirrors.edge.kernel.org/ubuntu" \
            "https://archive.ubuntu.com/ubuntu" \
            "http://archive.ubuntu.com/ubuntu" \
            | awk '!seen[$0]++' \
            | sudo tee /etc/apt/apt-mirrors.txt >/dev/null
    fi

    local src
    for src in /etc/apt/sources.list /etc/apt/sources.list.d/ubuntu.sources; do
        if [[ -f "$src" ]]; then
            sudo sed -i -E \
                "s#https?://([a-z0-9-]+\\.)?(ec2\\.|azure\\.)?archive\\.ubuntu\\.com/ubuntu#${primary}#g; s#https?://mirrors\\.edge\\.kernel\\.org/ubuntu#${primary}#g" \
                "$src"
        fi
    done
}

APT_OPTS=(
    -o Acquire::http::Timeout=15
    -o Acquire::https::Timeout=15
    -o Acquire::Retries=1
    -o Acquire::ForceIPv4=true
)

attempt_apt_install() {
    sudo timeout 90 apt-get "${APT_OPTS[@]}" update && \
    sudo timeout 180 apt-get "${APT_OPTS[@]}" install -y --no-install-recommends "${PACKAGES[@]}"
}

# Replace slow cloud-specific mirrors upfront before the first apt attempt.
if grep -qsE "(ec2|azure)\.archive\.ubuntu\.com" /etc/apt/apt-mirrors.txt /etc/apt/sources.list.d/ubuntu.sources /etc/apt/sources.list 2>/dev/null; then
    echo "::notice::Replacing cloud-local apt mirror with archive.ubuntu.com"
    set_ubuntu_mirror "https://archive.ubuntu.com/ubuntu"
fi

if attempt_apt_install; then
    exit 0
fi

for fallback_mirror in "https://mirrors.edge.kernel.org/ubuntu" "http://archive.ubuntu.com/ubuntu"; do
    echo "::warning::apt-get failed or timed out; retrying with mirror ${fallback_mirror}"
    set_ubuntu_mirror "$fallback_mirror"
    sudo rm -rf /var/lib/apt/lists/*
    if attempt_apt_install; then
        exit 0
    fi
done

echo "::error::Failed to install system dependencies after trying all fallback mirrors." >&2
exit 1
