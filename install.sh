#!/bin/sh
# Installs the wiremap command-line tool from the latest GitHub release.
#
#   curl -fsSL https://raw.githubusercontent.com/ghostdogpr/wiremap/main/install.sh | sh
#
# It installs into ~/.local/bin, or the directory in WIREMAP_INSTALL_DIR, and a release other than the latest with
# WIREMAP_VERSION (such as v0.1.0):
#
#   curl -fsSL https://raw.githubusercontent.com/ghostdogpr/wiremap/main/install.sh | WIREMAP_INSTALL_DIR=/usr/local/bin sh
#
# It supports Linux with glibc 2.34 or later and zlib (x86_64, aarch64) and macOS (Apple Silicon, Intel). On Windows,
# download wiremap-windows-x86_64.zip from the release page instead.
set -eu

# The whole script is in a function, so that a download cut short runs nothing.
main() {
  repo="ghostdogpr/wiremap"
  base_url="${WIREMAP_BASE_URL:-https://github.com/$repo/releases}"
  install_dir="${WIREMAP_INSTALL_DIR:-$HOME/.local/bin}"
  version="${WIREMAP_VERSION:-latest}"

  case "$(uname -s)" in
    Linux) os=linux ;;
    Darwin) os=macos ;;
    *) fail "unsupported system $(uname -s): on Windows, download wiremap-windows-x86_64.zip from https://github.com/$repo/releases/latest" ;;
  esac

  case "$(uname -m)" in
    x86_64 | amd64) arch=x86_64 ;;
    arm64 | aarch64) arch=aarch64 ;;
    *) fail "unsupported architecture $(uname -m)" ;;
  esac

  # An Intel shell under Rosetta reports x86_64 on Apple Silicon, where the native binary is the better choice.
  if [ "$os" = macos ] && [ "$arch" = x86_64 ] && [ "$(sysctl -n sysctl.proc_translated 2> /dev/null || echo 0)" = 1 ]; then
    arch=aarch64
  fi

  asset="wiremap-$os-$arch.tar.gz"
  if [ "$version" = latest ]; then
    url="$base_url/latest/download/$asset"
  else
    url="$base_url/download/$version/$asset"
  fi

  command -v curl > /dev/null || fail "curl is required"
  command -v tar > /dev/null || fail "tar is required"
  if command -v sha256sum > /dev/null; then
    sha256="sha256sum"
  elif command -v shasum > /dev/null; then
    sha256="shasum -a 256"
  else
    fail "sha256sum or shasum is required to check the download"
  fi

  tmp="$(mktemp -d)"
  stage=""
  trap 'rm -rf "$tmp" ${stage:+"$stage"}' EXIT
  trap 'exit 1' INT TERM

  echo "Downloading $url"
  curl -fsSL "$url" -o "$tmp/$asset" || fail "could not download $url"
  curl -fsSL "$url.sha256" -o "$tmp/$asset.sha256" || fail "could not download $url.sha256"

  expected="$(cut -d ' ' -f 1 < "$tmp/$asset.sha256")"
  actual="$($sha256 "$tmp/$asset" | cut -d ' ' -f 1)" || fail "could not compute the checksum of $asset"
  [ -n "$expected" ] && [ "$actual" = "$expected" ] || fail "checksum mismatch for $asset"

  tar -xzf "$tmp/$asset" -C "$tmp" wiremap || fail "$asset holds no wiremap binary"

  mkdir -p "$install_dir" || fail "could not create $install_dir"
  [ -w "$install_dir" ] || fail "$install_dir is not writable: choose another directory with WIREMAP_INSTALL_DIR"
  [ ! -d "$install_dir/wiremap" ] || fail "$install_dir/wiremap is a directory"
  # Stage the binary in a directory of its own next to the target, check that it runs there (the temporary directory
  # may not allow running programs), then rename it over the target, so that a failure leaves any installed wiremap as
  # it was.
  stage="$(mktemp -d "$install_dir/.wiremap.XXXXXX")" || fail "could not write to $install_dir"
  cp "$tmp/wiremap" "$stage/wiremap" || fail "could not write to $install_dir"
  chmod 755 "$stage/wiremap"
  installed="$("$stage/wiremap" --version)" || fail "the downloaded wiremap does not run on this machine"
  mv -f "$stage/wiremap" "$install_dir/wiremap" || fail "could not write to $install_dir"
  echo "Installed $installed to $install_dir/wiremap"

  case ":$PATH:" in
    *":$install_dir:"*) ;;
    *)
      echo
      echo "$install_dir is not on your PATH. Add it, for example with this line in your shell's profile:"
      echo
      echo "  export PATH=\"$install_dir:\$PATH\""
      ;;
  esac
}

fail() {
  echo "wiremap install: $*" >&2
  exit 1
}

main "$@"
