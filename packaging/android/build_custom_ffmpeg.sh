#!/usr/bin/env bash
set -euo pipefail

# Build a minimal standalone arm64-v8a FFmpeg binary (libffmpeg.so) for the
# Zardit FFmpeg Companion Addon APK.
#
# Enabled capabilities ONLY:
#   - Audio decoding: aac, aac_latm, mp3, opus, vorbis, flac, pcm
#   - Audio encoding: libmp3lame (128-320 kbps MP3 + ID3v2), native aac (fallback)
#   - Cover art:      jpeg/png/webp/bmp decode -> mjpeg encode (ID3 attached pic)
#   - Subtitles:      srt/webvtt/ass decode -> mov_text/srt/webvtt encode (soft MP4 tracks)
#   - Mux/Remux:      mp4/mov, matroska/webm, ogg, mpegts/hls, mp3 (-c copy + faststart)
#   - Protocols:      local file & pipe only (no network/TLS/fonts/video-encoders)

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/../.." && pwd)"
OUT_DIR="$ROOT_DIR/android/ffmpeg-addon/src/main/jniLibs/arm64-v8a"
OUT_BIN="$OUT_DIR/libffmpeg.so"

LAME_VERSION="3.100"
LAME_URL="https://downloads.sourceforge.net/project/lame/lame/${LAME_VERSION}/lame-${LAME_VERSION}.tar.gz"
LAME_SHA256="ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e"

FFMPEG_VERSION="n7.1.1"
FFMPEG_URL="https://github.com/FFmpeg/FFmpeg/archive/refs/tags/${FFMPEG_VERSION}.tar.gz"
FFMPEG_SHA256="f117507dc501f2a6c11f9241d8d0c3213846cfad91764361af37befd6b6c523d"

API_LEVEL=24

find_ndk() {
  for cand in "${ANDROID_NDK_HOME:-}" "${ANDROID_NDK_ROOT:-}" "${ANDROID_NDK:-}"; do
    if [[ -n "$cand" && -d "$cand/toolchains/llvm/prebuilt/linux-x86_64" ]]; then
      echo "$cand"
      return 0
    fi
  done
  for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "/usr/local/lib/android/sdk"; do
    if [[ -d "$sdk/ndk" ]]; then
      local latest
      latest="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
      if [[ -n "$latest" && -d "$latest/toolchains/llvm/prebuilt/linux-x86_64" ]]; then
        echo "$latest"
        return 0
      fi
    fi
  done
  return 1
}

NDK_DIR="$(find_ndk || true)"
if [[ -z "$NDK_DIR" ]]; then
  echo "ERROR: Android NDK (linux-x86_64) not found. Set ANDROID_NDK_HOME or install NDK under ANDROID_HOME/ndk." >&2
  exit 1
fi

TOOLCHAIN="$NDK_DIR/toolchains/llvm/prebuilt/linux-x86_64"
TARGET="aarch64-linux-android"
CC="$TOOLCHAIN/bin/${TARGET}${API_LEVEL}-clang"
CXX="$TOOLCHAIN/bin/${TARGET}${API_LEVEL}-clang++"
AR="$TOOLCHAIN/bin/llvm-ar"
RANLIB="$TOOLCHAIN/bin/llvm-ranlib"
STRIP="$TOOLCHAIN/bin/llvm-strip"
NM="$TOOLCHAIN/bin/llvm-nm"

WORK_DIR="${WORK_DIR:-$(mktemp -d /tmp/zardit-ffmpeg-build.XXXXXX)}"
CLEAN_WORK="${CLEAN_WORK:-1}"
trap 'if [[ "$CLEAN_WORK" == "1" ]]; then rm -rf "$WORK_DIR"; fi' EXIT

SRC_DIR="$WORK_DIR/src"
LAME_PREFIX="$WORK_DIR/lame-install"
FFMPEG_PREFIX="$WORK_DIR/ffmpeg-install"
mkdir -p "$SRC_DIR" "$LAME_PREFIX" "$FFMPEG_PREFIX" "$OUT_DIR"

NPROC="$(nproc 2>/dev/null || echo 4)"

download_verify() {
  local url="$1"
  local expected_sha="$2"
  local dest="$3"
  curl -fL --retry 3 --retry-delay 2 -o "$dest" "$url"
  echo "$expected_sha  $dest" | sha256sum -c -
}

echo "[1/3] Downloading and verifying lame-${LAME_VERSION} and ffmpeg-${FFMPEG_VERSION}..."
download_verify "$LAME_URL" "$LAME_SHA256" "$SRC_DIR/lame.tar.gz"
download_verify "$FFMPEG_URL" "$FFMPEG_SHA256" "$SRC_DIR/ffmpeg.tar.gz"

tar -xzf "$SRC_DIR/lame.tar.gz" -C "$SRC_DIR"
tar -xzf "$SRC_DIR/ffmpeg.tar.gz" -C "$SRC_DIR"

echo "[2/3] Building static libmp3lame for ${TARGET}..."
pushd "$SRC_DIR/lame-${LAME_VERSION}" >/dev/null
# Ensure modern config.sub/config.guess recognize aarch64-linux-android cleanly if needed.
CC="$CC" AR="$AR" RANLIB="$RANLIB" NM="$NM" \
  CFLAGS="-Os -fPIC -fPIE" \
  ./configure \
    --prefix="$LAME_PREFIX" \
    --host=aarch64-unknown-linux-gnu \
    --enable-static \
    --disable-shared \
    --disable-frontend \
    --disable-gtktest \
    --disable-decoder
make -j"$NPROC"
make install
popd >/dev/null

echo "[3/3] Building minimal stripped ffmpeg for ${TARGET}..."
pushd "$SRC_DIR/FFmpeg-${FFMPEG_VERSION}" >/dev/null
./configure \
  --prefix="$FFMPEG_PREFIX" \
  --target-os=android \
  --arch=aarch64 \
  --cpu=armv8-a \
  --enable-cross-compile \
  --cc="$CC" \
  --cxx="$CXX" \
  --ar="$AR" \
  --ranlib="$RANLIB" \
  --nm="$NM" \
  --strip="$STRIP" \
  --pkg-config=false \
  --enable-small \
  --enable-pic \
  --disable-everything \
  --disable-doc \
  --disable-htmlpages \
  --disable-manpages \
  --disable-podpages \
  --disable-txtpages \
  --disable-ffplay \
  --disable-ffprobe \
  --disable-avdevice \
  --disable-postproc \
  --disable-network \
  --disable-debug \
  --disable-vulkan \
  --enable-ffmpeg \
  --enable-avcodec \
  --enable-avformat \
  --enable-avfilter \
  --enable-swresample \
  --enable-swscale \
  --enable-avutil \
  --enable-libmp3lame \
  --enable-zlib \
  --enable-protocol=file,pipe \
  --enable-demuxer=mov,matroska,ogg,aac,mp3,mpegts,flac,wav,image2,image_jpeg_pipe,image_png_pipe,image_webp_pipe,srt,webvtt,ass,ffmetadata,concat \
  --enable-muxer=mp3,mp4,mov,srt,webvtt,ffmetadata \
  --enable-decoder=aac,aac_latm,mp3,mp3float,opus,vorbis,flac,pcm_s16le,pcm_s24le,pcm_f32le,mjpeg,png,webp,bmp,srt,subrip,webvtt,ass,text,movtext \
  --enable-encoder=libmp3lame,aac,mjpeg,movtext,srt,webvtt \
  --enable-parser=aac,aac_latm,mpegaudio,opus,vorbis,h264,hevc,vp9,av1,mjpeg,png,webp \
  --enable-bsf=aac_adtstoasc,h264_mp4toannexb,hevc_mp4toannexb,extract_extradata,dump_extra,vp9_superframe,av1_frame_split \
  --enable-filter=aresample,aformat,anull,abuffersink,abuffer,format,scale,null,buffersink,buffer \
  --extra-cflags="-Os -fPIE -I${LAME_PREFIX}/include" \
  --extra-ldflags="-pie -L${LAME_PREFIX}/lib"

grep -q "^#define CONFIG_MOVTEXT_ENCODER 1$" config_components.h &&
  grep -q "ff_movtext_encoder" libavcodec/codec_list.c || {
  echo "ERROR: CONFIG_MOVTEXT_ENCODER was not enabled by FFmpeg configure." >&2
  exit 1
}

grep -q "^#define CONFIG_FFMETADATA_DEMUXER 1$" config_components.h &&
  grep -q "^#define CONFIG_CONCAT_DEMUXER 1$" config_components.h || {
  echo "ERROR: ffmetadata/concat demuxers were not enabled by FFmpeg configure." >&2
  exit 1
}

make -j"$NPROC"
cp ffmpeg "$OUT_BIN"
"$STRIP" --strip-unneeded "$OUT_BIN"
chmod 755 "$OUT_BIN"
popd >/dev/null

echo "Built slim FFmpeg binary:"
ls -lh "$OUT_BIN"
file "$OUT_BIN" || true
readelf -d "$OUT_BIN" | grep NEEDED || true
