#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
echo "Starting PulseClean Laptop Optimizer on http://127.0.0.1:8090 ..."
exec "$SCRIPT_DIR/gradlew" bootRun
