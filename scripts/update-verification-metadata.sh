#!/usr/bin/env bash
# Regenerates gradle/verification-metadata.xml (SHA-256 of every resolved artifact) from scratch.
# Run after any dependency or plugin change (including Dependabot PRs), then review the diff:
# new or changed checksums must correspond to the versions you meant to change.
set -euo pipefail
cd "$(dirname "$0")/.."
rm -f gradle/verification-metadata.xml
# The configuration cache would skip resolving some classpaths and leave them out of the file.
# A warm local cache can still skip artifacts that CI resolves on a cold cache (for example
# kotlinx-coroutines-bom 1.8.0 for build-logic). If CI reports one, check its checksum against
# Maven Central and add it by hand.
./gradlew --write-verification-metadata sha256 --no-configuration-cache buildEnvironment build --continue --max-workers=2
git --no-pager diff --stat -- gradle/verification-metadata.xml
