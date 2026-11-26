#!/bin/sh
set -eu
MCP_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
MCP_EXECUTABLE="$MCP_DIR/build/install/mat-mcp/bin/mat-mcp"
if [ ! -x "$MCP_EXECUTABLE" ]; then
    printf '%s\n' "MAT MCP needs a build. From the MAT_MCP project run: ./gradlew test installDist" >&2
    exit 1
fi
if [ -z "${JAVA_HOME:-}" ] && [ -d "/Applications/Android Studio.app/Contents/jbr/Contents/Home" ]; then
    JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    export JAVA_HOME
fi
exec "$MCP_EXECUTABLE" "$@"
