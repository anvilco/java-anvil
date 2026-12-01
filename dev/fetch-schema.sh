#!/usr/bin/env bash
# Refreshes the API specs the generated types come from: the @anvilco/types
# dependency in dev/package.json, bumped to the latest published version
# (https://www.npmjs.com/package/@anvilco/types), or the one given.
#
# Needs no API key. Then run `npm run generate` in dev/ to regenerate the types
# under src/main/java/com/useanvil/anvil.
#
# Usage: dev/fetch-schema.sh [@anvilco/types version]   (defaults to latest)
set -euo pipefail

PACKAGE="@anvilco/types"
VERSION="${1:-latest}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
INSTALLED="$ROOT/dev/node_modules/$PACKAGE"

(cd "$ROOT/dev" && npm install --save-exact --no-audit --no-fund "$PACKAGE@$VERSION" >/dev/null)
RESOLVED="$(node -p "JSON.parse(require('fs').readFileSync('$INSTALLED/package.json','utf8')).version")"
echo "dev/package.json depends on $PACKAGE@$RESOLVED, which ships the GraphQL schema and the OpenAPI spec"
echo "Now run: cd dev && npm run generate"
