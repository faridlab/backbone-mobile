#!/usr/bin/env bash
# Fails when code from `metaphor schema generate:kotlin` no longer builds against this app.
#
# Copies the repository to a temporary folder, generates from codegen-check/ into the copy, then
# compiles it and runs the generated tests. Nothing generated is left in the repository.
#
# Usage: scripts/check-generated-code.sh [gradle arguments...]
#   METAPHOR_SCHEMA  the generator binary; default: metaphor-schema on the PATH
set -euo pipefail

generator=${METAPHOR_SCHEMA:-metaphor-schema}
command -v "$generator" >/dev/null || { echo "generator not found: $generator" >&2; exit 1; }
repo=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

(cd "$repo" && git ls-files -z --cached --others --exclude-standard | xargs -0 tar -cf -) | tar -xf - -C "$work"
if [[ -f $repo/local.properties ]]; then cp "$repo/local.properties" "$work/"; fi

cd "$work"
for schema in codegen-check/*/; do
  "$generator" kotlin generate "$(basename "$schema")" \
    --module-path "$work/codegen-check" \
    --output-path "$work/shared/src/commonMain" \
    --no-deps
done

# Fail on a generator that wrote nothing, which would otherwise pass.
test -n "$(find "$work/shared/src/commonMain/kotlin" -path '*/generated/records/*.kt' -print -quit)"

if [[ $# -eq 0 ]]; then set -- --console=plain; fi
./gradlew :shared:testDebugUnitTest --tests '*.generated.*' "$@"
