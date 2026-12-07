#!/usr/bin/env bash
set -euo pipefail

operation="$1"
gradle_home="$2"
archive="$3"

case "$operation" in
  pack)
    tar -C "$gradle_home" --exclude='*.lock' --exclude='*.lck' --exclude='gc.properties' \
      -cf "$archive" caches/modules-2 wrapper/dists
    ;;
  restore)
    mkdir "$gradle_home"
    tar -C "$gradle_home" -xf "$archive"
    rm -- "$archive"
    ;;
  *)
    exit 2
    ;;
esac
