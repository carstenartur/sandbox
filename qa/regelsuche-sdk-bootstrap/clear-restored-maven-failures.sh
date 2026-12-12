#!/usr/bin/env bash
set -euo pipefail

# Failed transfers are retry state, not reusable dependencies. Keep all artifacts.
maven_repository="${1:?Pass the restored Maven repository directory}"
if [[ -d "$maven_repository" ]]; then
  find -H "$maven_repository" -type f -name '*.lastUpdated' -delete
fi
