#!/usr/bin/env bash
set -euo pipefail

REPO="${MANA_UPDATE_REPO:-arcanite24/mana-at-home}"
INSTALL_DIR="${MANA_INSTALL_DIR:-$HOME/.local/bin}"
PUBKEY="${MANA_UPDATE_PUBKEY:-6f6dfe3870e00761d4af3bed5a4f658d4f6f3fd99aec687096593912dec1c298}"

os=$(uname -s | tr '[:upper:]' '[:lower:]')
arch=$(uname -m)
case "$os-$arch" in
  linux-x86_64)  asset="playmat-worker-linux-amd64" ;;
  linux-aarch64) asset="playmat-worker-linux-arm64" ;;
  darwin-arm64)  asset="playmat-worker-macos-arm64" ;;
  *) echo "Unsupported platform: $os-$arch" >&2; exit 1 ;;
esac

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

base="https://github.com/${REPO}/releases/latest/download"
echo "Downloading ${asset} and signed checksums from ${REPO}..."
curl -fsSL "${base}/SHA256SUMS.txt" -o "${tmp}/SHA256SUMS.txt"
curl -fsSL "${base}/SHA256SUMS.txt.sig" -o "${tmp}/SHA256SUMS.txt.sig"
curl -fsSL "${base}/${asset}" -o "${tmp}/${asset}"

expected=$(awk -v f="$asset" '$2==f || $2=="*"f {print $1}' "${tmp}/SHA256SUMS.txt")
if [ -z "$expected" ]; then
  echo "Asset ${asset} not listed in SHA256SUMS.txt" >&2
  exit 1
fi
if command -v sha256sum >/dev/null 2>&1; then
  actual=$(sha256sum "${tmp}/${asset}" | awk '{print $1}')
else
  actual=$(shasum -a 256 "${tmp}/${asset}" | awk '{print $1}')
fi
if [ "$actual" != "$expected" ]; then
  echo "SHA-256 mismatch: expected ${expected}, got ${actual}" >&2
  exit 1
fi

chmod +x "${tmp}/${asset}"
"${tmp}/${asset}" verify-sig --sums "${tmp}/SHA256SUMS.txt" --sig "${tmp}/SHA256SUMS.txt.sig" --pubkey "${PUBKEY}"

mkdir -p "$INSTALL_DIR"
mv "${tmp}/${asset}" "${INSTALL_DIR}/playmat-worker"

REPO_DIR="${MANA_REPO_DIR:-$HOME/.local/share/mana-repo}"
echo "Downloading pinned card suites (mana-repo-suites.tar.gz)..."
curl -fsSL "${base}/mana-repo-suites.tar.gz" -o "${tmp}/mana-repo-suites.tar.gz"
expected_suites=$(awk '$2=="mana-repo-suites.tar.gz" || $2=="*mana-repo-suites.tar.gz" {print $1}' "${tmp}/SHA256SUMS.txt")
if [ -n "$expected_suites" ]; then
  if command -v sha256sum >/dev/null 2>&1; then
    actual_suites=$(sha256sum "${tmp}/mana-repo-suites.tar.gz" | awk '{print $1}')
  else
    actual_suites=$(shasum -a 256 "${tmp}/mana-repo-suites.tar.gz" | awk '{print $1}')
  fi
  if [ "$actual_suites" != "$expected_suites" ]; then
    echo "Suite archive SHA-256 mismatch" >&2
    exit 1
  fi
fi
mkdir -p "$REPO_DIR"
tar -xzf "${tmp}/mana-repo-suites.tar.gz" -C "$REPO_DIR"

echo "Installed verified playmat-worker to ${INSTALL_DIR}/playmat-worker (suites in ${REPO_DIR})"
echo ""
echo "Next step: install as a background service with local UI (http://127.0.0.1:17195):"
echo "  ${INSTALL_DIR}/playmat-worker install-service --coordinator https://mana.deimos.studio --name $(hostname -s) --token-file ~/.config/mana/worker.token --repo ${REPO_DIR} --when idle --ui --auto-update"
