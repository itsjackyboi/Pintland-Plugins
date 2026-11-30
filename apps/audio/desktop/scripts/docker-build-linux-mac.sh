#!/bin/bash
# Build the Linux (AppImage + deb) and macOS (arm64 + x64, ad-hoc signed)
# packages inside electron-builder's Linux image. Run from Windows with:
#
#   docker run --rm -v "<copy of desktop/>:/project" -w /project \
#     electronuserland/builder:20 bash scripts/docker-build-linux-mac.sh
#
# Why a container: electron-builder cannot make .deb files on Windows, and
# @electron/packager cannot make macOS bundles there either (they need
# symlinks). Apple Silicon refuses to run unsigned apps, so the macOS bundles
# are ad-hoc signed with rcodesign -- the same kind of signature 1.2 shipped
# with. Players still right-click > Open the first time (no Apple notarisation).
set -euo pipefail

command -v zip >/dev/null || (apt-get update -qq && apt-get install -y -qq zip >/dev/null)
npm ci --no-audit --no-fund

echo "== linux"
npx electron-builder --linux

echo "== macOS"
node scripts/build-mac.mjs

RCODESIGN_VERSION="${RCODESIGN_VERSION:-0.29.0}"
if ! command -v rcodesign >/dev/null; then
  url="https://github.com/indygreg/apple-platform-rs/releases/download/apple-codesign%2F${RCODESIGN_VERSION}/apple-codesign-${RCODESIGN_VERSION}-x86_64-unknown-linux-musl.tar.gz"
  curl -fsSL "$url" -o /tmp/rcodesign.tgz
  tar -xzf /tmp/rcodesign.tgz -C /tmp
  install /tmp/apple-codesign-*/rcodesign /usr/local/bin/rcodesign
fi
rcodesign --version

mkdir -p dist/release
for arch in arm64 x64; do
  app="dist/mac/Pintland Audio-darwin-${arch}/Pintland Audio.app"
  # Plain ad-hoc signature over the whole bundle (helpers and frameworks
  # included), exactly what 1.2 shipped (flags 0x2). NOT --code-signature-flags
  # runtime: the hardened runtime blocks V8's JIT unless entitlements are
  # granted, and Electron would crash at launch.
  rcodesign sign "$app" >/dev/null
  version=$(node -p "require('./package.json').version")
  name="Pintland-Audio-${version}-macOS-$([ "$arch" = arm64 ] && echo AppleSilicon || echo Intel).zip"
  # ditto-style zip that preserves symlinks (frameworks depend on them).
  (cd "dist/mac/Pintland Audio-darwin-${arch}" && zip -qry --symlinks "../../release/${name}" "Pintland Audio.app")
  echo "  dist/release/${name}"
done

cp dist/*.deb dist/*.AppImage dist/release/
ls -la dist/release
