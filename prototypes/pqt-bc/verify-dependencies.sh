#!/bin/sh
# Supply the artifact files from Maven Central; never silently replace the expected digests.
set -eu
root="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
cd "$1"
sha256sum --check "$root/dependencies.sha256"
