#!/usr/bin/env bash
# Deploy the gallery server to the home computing center (port 8769).
# Server workspace: /srv/gallery-server/dev/server, live data: /srv/gallery-server/data.
# No archive (removed 2026-12-24): replaces code in place, restarts gallery twice (the second
# restart proves the default-album backfill is idempotent), and prints
# counts only -- never user names, emails or phone numbers.
set -euo pipefail

cd "$(dirname "$0")"
SSH="$HOME/workspace/ai-server/ssh-center.sh"
# Base URL of your own gallery server, e.g. http://100.x.x.x:8769
# (no personal address is baked into this script).
: "${GALLERY_BASE:?set GALLERY_BASE to your gallery server base URL}"

python3 -m unittest discover -s tests

TARBALL="$(mktemp /tmp/gallery-refactor-XXXXXX.tar.gz)"
trap 'rm -f "$TARBALL"' EXIT
tar --exclude='__pycache__' --exclude='*.bak*' -czf "$TARBALL" \
    schema.sql API.md LIFECYCLE.md README.md deploy-center.sh \
    gallery_refactor tests

"$SSH" 'cat > /tmp/gallery-refactor-deploy.tar.gz' < "$TARBALL"

"$SSH" "GALLERY_BASE='$GALLERY_BASE' bash -s" <<'REMOTE'
set -euo pipefail
STAGING="$(mktemp -d /tmp/gallery-refactor-staging-XXXXXX)"
tar -xzf /tmp/gallery-refactor-deploy.tar.gz -C "$STAGING"
cp -a "$STAGING/." /srv/gallery-server/dev/server/
find /srv/gallery-server/dev/server -name __pycache__ -type d -prune \
    -exec rm -rf {} +
rm -rf "$STAGING" /tmp/gallery-refactor-deploy.tar.gz

# Identity is the gallery account session, not the Tailscale account
# (2026-12-24): the shared family auth key only opens the network.
UNIT="$HOME/.config/systemd/user/gallery.service"
if grep -q '^Environment=IDENTITY=' "$UNIT"; then
    sed -i 's/^Environment=IDENTITY=.*/Environment=IDENTITY=account/' "$UNIT"
else
    sed -i '/^ExecStart=/i Environment=IDENTITY=account' "$UNIT"
fi
sed -i 's|^WorkingDirectory=.*|WorkingDirectory=/srv/gallery-server/dev/server|' "$UNIT"
systemctl --user daemon-reload
grep '^Environment=IDENTITY=' "$UNIT"

verify() {
    for _ in $(seq 1 30); do
        if curl -sf -m 3 $GALLERY_BASE/health >/dev/null; then
            break
        fi
        sleep 1
    done
    curl -sf -m 5 $GALLERY_BASE/health
    echo
    python3 - <<'PY'
import sqlite3
conn = sqlite3.connect(
    "file:/srv/gallery-server/data/gallery.db?mode=ro", uri=True)
q = lambda sql: conn.execute(sql).fetchone()[0]
print("users:", q("SELECT COUNT(*) FROM users"))
print("main albums:", q("SELECT COUNT(*) FROM albums WHERE kind='main'"))
print("favorites albums:",
      q("SELECT COUNT(*) FROM albums WHERE kind='favorites'"))
print("private albums:",
      q("SELECT COUNT(*) FROM albums WHERE kind='private'"))
print("users without exactly three default albums:", q(
    "SELECT COUNT(*) FROM users u WHERE (SELECT COUNT(*) FROM albums a"
    " WHERE a.owner_id=u.id"
    " AND a.kind IN ('main','favorites','private')) != 3"))
print("default albums without exactly one member:", q(
    "SELECT COUNT(*) FROM albums a"
    " WHERE a.kind IN ('main','favorites','private')"
    " AND (SELECT COUNT(*) FROM album_members m"
    "      WHERE m.album_id=a.id) != 1"))
print("non-owner members on default albums:", q(
    "SELECT COUNT(*) FROM album_members m JOIN albums a ON a.id=m.album_id"
    " WHERE a.kind IN ('main','favorites','private')"
    " AND m.user_id != a.owner_id"))
print("default albums with wrapped_album_key NULL:", q(
    "SELECT COUNT(*) FROM album_members m JOIN albums a ON a.id=m.album_id"
    " WHERE a.kind IN ('main','favorites','private')"
    " AND m.wrapped_album_key IS NULL"))
print("encrypted files:", q("SELECT COUNT(*) FROM files"))
print("sessions table:", q(
    "SELECT COUNT(*) FROM sqlite_master"
    " WHERE type='table' AND name='sessions'"))
PY
    # Without a session token the network alone is not an identity.
    code="$(curl -s -o /dev/null -w '%{http_code}' -m 5 \
        -H 'X-Client: gallery' $GALLERY_BASE/albums)"
    echo "unauthenticated /albums: HTTP $code (expect 403)"
    test "$code" = "403"
}

restart_service() {
    systemctl --user restart gallery
}

restart_service
echo "--- after first restart (backfill) ---"
verify
restart_service
echo "--- after second restart (idempotency) ---"
verify
REMOTE

echo "deploy done"
