#!/usr/bin/env bash
# Stops the local test server (if running), copies the fresh jar in, and starts it again.
# Usage: tools/restart_test_server.sh   (run from the project root, after ./gradlew build)
set -e
cd "$(dirname "$0")/.."
python tools/rcon.py stop >/dev/null 2>&1 || true
for i in $(seq 1 30); do
  python -c "import socket,sys; s=socket.socket(); sys.exit(0 if s.connect_ex(('127.0.0.1',25575)) else 1)" && break
  sleep 1
done
cp build/libs/PintlandHorror-*.jar testserver/plugins/
cd testserver
nohup java -Xms1G -Xmx2G -jar paper.jar --nogui > console.log 2>&1 &
for i in $(seq 1 90); do grep -q "Done (" console.log 2>/dev/null && exit 0; sleep 2; done
echo "server did not finish starting" >&2
exit 1
