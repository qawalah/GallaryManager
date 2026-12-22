#!/usr/bin/env bash
# Dumps real answers from a running Photo Manager server into the test fixtures.
#
# The contract tests (ReadingTest) read THESE, not hand-written JSON: a fixture
# somebody typed only proves the client agrees with what they believed the
# server sends. A diff in app/src/test/resources/fixtures is the client
# contract moving.
#
# Use a server with the SAMPLE library (Setup > Sample library > Point Setup at
# it), never a real one - these files are committed.
#
#   tools/fixtures.sh http://localhost:8080 /path/to/one/photo.JPG /path/to/library/root
set -euo pipefail
B="${1:?server address}"; P="${2:?a photo path from that server}"; ROOT="${3:?library root}"
OUT="$(cd "$(dirname "$0")/.." && pwd)/app/src/test/resources/fixtures"
mkdir -p "$OUT"
q() { python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1]))' "$1"; }
get() { curl -sf "$B$1" | python3 -m json.tool > "$OUT/$2.json"; echo "  $2"; }
get "/api/client" client
get "/api/dashboard" dashboard
get "/api/timeline?limit=5" timeline
get "/api/timeline?limit=5&by=folder" timeline-folder
get "/api/timeline?limit=5&stars_to=0" timeline-unrated
get "/api/albums" albums
get "/api/choices" choices
get "/api/inside?path=&limit=5" inside-top
get "/api/inside?path=$(q "$ROOT")&limit=5&deep=1" inside-deep
get "/api/item?path=$(q "$P")" item
get "/api/photo?path=$(q "$P")" photo
get "/api/tasks" tasks
# /api/tasks is every feature's form - fifteen thousand lines. The client reads
# only `keys`, so only that is kept.
python3 - "$OUT/tasks.json" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
json.dump({"keys": d["keys"], "release": d.get("release", "")}, open(sys.argv[1], "w"), indent=4)
PY
curl -sf -X POST "$B/api/photo" -d "{\"do\":\"stars\",\"path\":$(python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "$P"),\"value\":3}" \
  | python3 -m json.tool > "$OUT/photo-post.json"; echo "  photo-post"
# A delete and its undo, so the moves are read in the shape the server really
# sends. Needs a `#recycle` folder at the top of the sample library.
curl -sf -X POST "$B/api/photo" -d "{\"do\":\"delete\",\"path\":$(python3 -c 'import json,sys;print(json.dumps(sys.argv[1]))' "$P")}" \
  | python3 -m json.tool > "$OUT/photo-delete.json"; echo "  photo-delete"
python3 - "$B" "$OUT/photo-delete.json" <<'PY'
import json, sys, urllib.request
moves = json.load(open(sys.argv[2]))["moves"]
urllib.request.urlopen(urllib.request.Request(sys.argv[1] + "/api/photo",
    data=json.dumps({"do": "undo", "moves": moves}).encode(), method="POST"))
PY
echo "  (and put back)"
