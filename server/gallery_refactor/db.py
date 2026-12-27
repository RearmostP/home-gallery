"""SQLite layer for the gallery refactor. Stdlib only.

The server never holds plaintext keys or content: wrapped keys and
encrypted metadata are opaque BLOBs here.
"""
from __future__ import annotations

import hashlib
import sqlite3
import threading
import uuid
from pathlib import Path

from .users import ConflictError

SCHEMA = Path(__file__).resolve().parent.parent / "schema.sql"

# Default albums created with every user: the general gallery,
# favorites, and the private album. Private to the owner only -- no
# members, no sharing. Sharing exists only for albums the user
# creates (regular). The private album's key is wrapped only by a
# special passphrase typed at every open (never stored on the phone,
# never wrapped by masterKey); main/favorites keys are wrapped by
# masterKey on the phone. There is deliberately no 'trash' default
# album at this stage.
DEFAULT_ALBUM_KINDS = ("main", "favorites", "private")
# Kinds a client may create manually through create_album / POST /albums.
MANUAL_ALBUM_KINDS = ("regular", "ai")


class DefaultAlbumError(PermissionError):
    """A default (main/favorites) album's membership may not change."""


def new_id() -> str:
    return uuid.uuid4().hex


class GalleryDB:
    def __init__(self, path: str | Path):
        self.path = Path(path)
        self.path.parent.mkdir(parents=True, exist_ok=True)
        # One connection per thread: a single shared connection let
        # concurrent handlers interleave transactions and wedge each
        # other (uploads hung in user_for_session/create_file while
        # GETs still worked, 2026-12-24). WAL + busy_timeout lets
        # per-thread connections queue instead of failing.
        self._local = threading.local()
        self.conn.execute("PRAGMA journal_mode = WAL")
        # Serializes the multi-row speed-stage operations
        # (move/copy/trash/idempotent create) on the shared connection.
        self._lock = threading.RLock()
        self._migrate_users()
        self._migrate_albums()
        self._migrate_files_client_upload()
        self._migrate_blobs_shared_path()
        self.conn.executescript(SCHEMA.read_text(encoding="utf-8"))
        self.conn.commit()
        # Idempotent backfill: users created before default albums
        # existed get their main+favorites on service start, exactly
        # once (partial unique index + existence check).
        self.backfill_default_albums()

    @property
    def conn(self) -> sqlite3.Connection:
        c = getattr(self._local, "conn", None)
        if c is None:
            c = sqlite3.connect(self.path, timeout=30.0)
            c.row_factory = sqlite3.Row
            c.execute("PRAGMA foreign_keys = ON")
            c.execute("PRAGMA busy_timeout = 30000")
            self._local.conn = c
        return c

    def _migrate_users(self) -> None:
        """Rebuild users without email/phone (removed 2026-12-22:
        private gallery, everyone knows everyone) and with optional
        tailscale_id, preserving rows and internal ids. Fresh
        databases skip this; schema.sql creates the new shape."""
        cols = {r[1]: r for r in self.conn.execute("PRAGMA table_info(users)")}
        if not cols:
            return
        tailscale_not_null = bool(cols.get("tailscale_id", (0,) * 4)[3])
        if "email" not in cols and "phone" not in cols and not tailscale_not_null:
            return
        self.conn.execute("PRAGMA foreign_keys = OFF")
        try:
            with self.conn:
                for idx in ("idx_users_email", "idx_users_phone",
                            "idx_users_public_key"):
                    self.conn.execute(f"DROP INDEX IF EXISTS {idx}")
                self.conn.execute(
                    "CREATE TABLE users_new ("
                    " id TEXT PRIMARY KEY,"
                    " first_name TEXT NOT NULL, last_name TEXT NOT NULL,"
                    " tailscale_id TEXT UNIQUE,"
                    " public_key BLOB NOT NULL, fingerprint TEXT NOT NULL,"
                    " created_at TEXT NOT NULL"
                    "  DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')))")
                self.conn.execute(
                    "INSERT INTO users_new(id, first_name, last_name,"
                    " tailscale_id, public_key, fingerprint, created_at)"
                    " SELECT id, first_name, last_name, tailscale_id,"
                    " COALESCE(public_key, CAST(id AS BLOB)),"
                    " COALESCE(fingerprint, ''), created_at FROM users")
                self.conn.execute("DROP TABLE users")
                self.conn.execute("ALTER TABLE users_new RENAME TO users")
        finally:
            self.conn.execute("PRAGMA foreign_keys = ON")

    def _migrate_albums(self) -> None:
        """Rebuild albums so kind 'private' is allowed (added
        2026-12-22: private album with a special passphrase). Old
        databases have a CHECK without it; rows and ids are kept."""
        row = self.conn.execute(
            "SELECT sql FROM sqlite_master WHERE type='table'"
            " AND name='albums'").fetchone()
        if row is None or "'private'" in (row[0] or ""):
            return
        self.conn.execute("PRAGMA foreign_keys = OFF")
        try:
            with self.conn:
                self.conn.execute("DROP INDEX IF EXISTS"
                                  " idx_albums_default_owner_kind")
                self.conn.execute(
                    "CREATE TABLE albums_new ("
                    " id TEXT PRIMARY KEY,"
                    " owner_id TEXT NOT NULL REFERENCES users(id),"
                    " kind TEXT NOT NULL DEFAULT 'regular'"
                    "  CHECK (kind IN ('regular','ai','main',"
                    "   'favorites','private','trash')),"
                    " physical_dir_id TEXT NOT NULL UNIQUE,"
                    " encrypted_meta BLOB,"
                    " created_at TEXT NOT NULL DEFAULT"
                    "  (strftime('%Y-%m-%dT%H:%M:%fZ','now')))")
                self.conn.execute(
                    "INSERT INTO albums_new(id, owner_id, kind,"
                    " physical_dir_id, encrypted_meta, created_at)"
                    " SELECT id, owner_id, kind, physical_dir_id,"
                    " encrypted_meta, created_at FROM albums")
                self.conn.execute("DROP TABLE albums")
                self.conn.execute(
                    "ALTER TABLE albums_new RENAME TO albums")
        finally:
            self.conn.execute("PRAGMA foreign_keys = ON")

    def _migrate_files_client_upload(self) -> None:
        """Add files.client_upload_id (speed stage, 2026-12-24) to an
        existing database. The partial unique index comes from
        schema.sql, which runs after this, so the column must exist
        first. Fresh databases skip this."""
        cols = {r[1] for r in
                self.conn.execute("PRAGMA table_info(files)")}
        if cols and "client_upload_id" not in cols:
            self.conn.execute(
                "ALTER TABLE files ADD COLUMN client_upload_id TEXT")
            self.conn.commit()

    def _migrate_blobs_shared_path(self) -> None:
        """Drop UNIQUE on blobs.relative_path (speed stage): with CAS
        storage several blob rows share one physical blob
        (copy/dedup), which the old unique constraint forbade.
        Rebuilds the table preserving every row/id; indexes are
        recreated by schema.sql right after. Fresh databases and
        already-migrated ones skip this."""
        if not self.conn.execute(
                "PRAGMA table_info(blobs)").fetchone():
            return
        has_unique_path = False
        for idx in self.conn.execute("PRAGMA index_list(blobs)"):
            # idx: seq, name, unique, origin, partial
            if not idx[2]:
                continue
            cols = [r[2] for r in self.conn.execute(
                f"PRAGMA index_info({idx[1]!r})")]
            if cols == ["relative_path"]:
                has_unique_path = True
        if not has_unique_path:
            return
        self.conn.execute("PRAGMA foreign_keys = OFF")
        try:
            with self.conn:
                self.conn.execute(
                    "CREATE TABLE blobs_new ("
                    " id TEXT PRIMARY KEY,"
                    " file_id TEXT NOT NULL REFERENCES files(id)"
                    "  ON DELETE CASCADE,"
                    " kind TEXT NOT NULL CHECK (kind IN ('original',"
                    "  'thumb200','thumb800','thumb1600','meta')),"
                    " relative_path TEXT NOT NULL,"
                    " size INTEGER NOT NULL CHECK (size >= 0),"
                    " sha256 TEXT NOT NULL,"
                    " UNIQUE (file_id, kind))")
                self.conn.execute(
                    "INSERT INTO blobs_new(id, file_id, kind,"
                    " relative_path, size, sha256)"
                    " SELECT id, file_id, kind, relative_path, size,"
                    " sha256 FROM blobs")
                self.conn.execute("DROP TABLE blobs")
                self.conn.execute(
                    "ALTER TABLE blobs_new RENAME TO blobs")
        finally:
            self.conn.execute("PRAGMA foreign_keys = ON")

    def close_thread_connection(self) -> None:
        """Close this thread's connection, if it opened one.

        ThreadingHTTPServer handles each request on its own thread;
        without this, every request thread left its SQLite file
        descriptors open for the life of the process. The
        per-thread connection + WAL design itself is deliberate
        (2026-12-24 upload wedge) and stays."""
        conn = getattr(self._local, "conn", None)
        if conn is not None:
            self._local.conn = None
            conn.close()

    def close(self) -> None:
        self.close_thread_connection()

    # -- users ---------------------------------------------------------
    def create_user(self, *, first_name: str, last_name: str,
                    public_key: bytes,
                    tailscale_id: str | None = None) -> tuple[dict, bool]:
        """Insert a new user. Returns (user, created).

        No password ever reaches this layer: it stays on the phone.
        No email/phone either -- private gallery, name only. A retry
        with the same public key and name returns the existing user
        (created=False); a conflicting public key raises ConflictError.
        tailscale_id is a legacy link only and is no longer set from
        the connection: with a shared family auth key everyone would
        arrive as the same Tailscale account, so it must never decide
        identity or block a second family member from signing up.

        The default albums (main, favorites, private) are created in the
        same transaction as a new user; an identical retry creates no
        duplicates and completes any missing default album.
        """
        fingerprint = hashlib.sha256(public_key).hexdigest()[:16]
        existing = self._find_conflict(public_key, tailscale_id)
        if existing is not None:
            same = (
                existing["public_key"] == public_key
                and existing["first_name"] == first_name
                and existing["last_name"] == last_name
                and (tailscale_id is None
                     or existing["tailscale_id"] in (None, tailscale_id)))
            if same:
                with self.conn:
                    # Never link a tailscale_id on a repeat signup
                    # (2026-12-26): signup is unauthenticated and
                    # name + public key are public, so linking the
                    # caller's X-Tailscale-Id here would let anyone
                    # act as this user in IDENTITY=local mode. The
                    # link is only set when the user is first created
                    # (dev/local intake).
                    # Complete missing default albums, never duplicate.
                    self._ensure_default_albums(existing["id"])
                return self.get_user(existing["id"]), False
            raise ConflictError(
                "a user with this public key already exists")
        uid = new_id()
        try:
            with self.conn:
                self.conn.execute(
                    "INSERT INTO users(id, first_name, last_name,"
                    " tailscale_id, public_key, fingerprint)"
                    " VALUES (?,?,?,?,?,?)",
                    (uid, first_name, last_name, tailscale_id,
                     public_key, fingerprint))
                self._ensure_default_albums(uid)
        except sqlite3.IntegrityError as exc:
            raise ConflictError(str(exc)) from exc
        return self.get_user(uid), True

    def _find_conflict(self, public_key, tailscale_id):
        row = self.conn.execute(
            "SELECT * FROM users WHERE public_key=?"
            " OR (? IS NOT NULL AND tailscale_id=?) LIMIT 1",
            (public_key, tailscale_id, tailscale_id)).fetchone()
        return dict(row) if row else None

    def get_user(self, user_id: str) -> dict | None:
        row = self.conn.execute("SELECT * FROM users WHERE id=?", (user_id,)).fetchone()
        return dict(row) if row else None

    def get_user_by_tailscale(self, tailscale_id: str) -> dict | None:
        if not tailscale_id:
            return None
        row = self.conn.execute(
            "SELECT * FROM users WHERE tailscale_id=?", (tailscale_id,)).fetchone()
        return dict(row) if row else None

    def list_users(self) -> list[dict]:
        # Directory for sharing and for picking a user at login, by
        # clear name. Public key and fingerprint are public by design.
        rows = self.conn.execute(
            "SELECT id, first_name, last_name, public_key, fingerprint"
            " FROM users ORDER BY first_name, last_name").fetchall()
        return [dict(r) for r in rows]

    def set_wrapped_master_key(self, user_id: str, kind: str,
                               wrapped: bytes, salt: bytes | None = None,
                               kdf_params: str | None = None) -> None:
        self.conn.execute(
            "INSERT INTO user_keys(user_id, kind, wrapped_master_key, salt, kdf_params)"
            " VALUES (?,?,?,?,?) ON CONFLICT(user_id, kind) DO UPDATE SET"
            " wrapped_master_key=excluded.wrapped_master_key, salt=excluded.salt,"
            " kdf_params=excluded.kdf_params",
            (user_id, kind, wrapped, salt, kdf_params))
        self.conn.commit()

    # -- login / vault ---------------------------------------------------
    def get_users_by_name(self, first_name: str,
                          last_name: str) -> list[dict]:
        """Locate account(s) for login by exact name. The app normally
        picks from the directory and sends user_id; a name shared by
        two users is ambiguous and must be picked, not guessed."""
        rows = self.conn.execute(
            "SELECT * FROM users WHERE first_name=? AND last_name=?",
            (first_name, last_name)).fetchall()
        return [dict(r) for r in rows]

    def _insert_vault_rows(self, user_id: str, vault: dict,
                           *, upsert: bool) -> None:
        """Insert the four vault rows on the current connection,
        inside the caller's transaction. With upsert=False these
        are plain INSERTs: an existing row fails the whole write
        instead of being overwritten."""
        conflict_key = (
            " ON CONFLICT(user_id, kind) DO UPDATE SET"
            " wrapped_master_key=excluded.wrapped_master_key,"
            " salt=excluded.salt, kdf_params=excluded.kdf_params"
            if upsert else "")
        conflict_user = (
            " ON CONFLICT(user_id) DO UPDATE SET"
            if upsert else "")
        for kind in ("password", "recovery"):
            wrap = vault[kind + "_wrap"]
            self.conn.execute(
                "INSERT INTO user_keys(user_id, kind, wrapped_master_key,"
                " salt, kdf_params) VALUES (?,?,?,?,?)"
                + conflict_key,
                (user_id, kind, wrap["wrapped"], wrap.get("salt"),
                 wrap.get("kdf_params")))
        self.conn.execute(
            "INSERT INTO identity_keys(user_id, wrapped_private_key)"
            " VALUES (?,?)"
            + (conflict_user
               + " wrapped_private_key=excluded.wrapped_private_key"
               if upsert else ""),
            (user_id, vault["identity_wrapped"]))
        self.conn.execute(
            "INSERT INTO vault_verifiers(user_id, verifier_hash)"
            " VALUES (?,?)"
            + (conflict_user
               + " verifier_hash=excluded.verifier_hash"
               if upsert else ""),
            (user_id, vault["verifier_hash"]))

    def set_vault(self, user_id: str, vault: dict) -> None:
        """Replace the phone-made vault wraps. All values are opaque:
        masterKey wrapped by password and by the paper recovery key,
        the private key wrapped by masterKey, and a proof verifier.
        The server can open none of them.

        Callers must already have proven ownership (vault proof);
        this overwrites. Serialized with set_vault_if_absent under
        the same lock so a first-vault write and a replacement can
        never interleave."""
        with self._lock, self.conn:
            self._insert_vault_rows(user_id, vault, upsert=True)

    def set_vault_if_absent(self, user_id: str, vault: dict) -> bool:
        """Store a FIRST vault only when the user has no vault rows.

        Returns True when stored. The check and the write are one
        BEGIN IMMEDIATE transaction under the vault lock, with plain
        INSERTs (no upsert): a concurrent first-vault write either
        waits and then sees the rows, or fails on the primary key
        and rolls back -- it can never overwrite a vault that
        landed between check and write (race fixed 2026-12-26).

        Only for a brand-new account at signup. A repeat signup
        (created=False) must not call this at all: it is
        unauthenticated and name + public key are public, so
        completing a missing vault there would hand the account to
        whoever sent it (see POST /users)."""
        with self._lock:
            conn = self.conn
            began = False
            try:
                if not conn.in_transaction:
                    conn.execute("BEGIN IMMEDIATE")
                    began = True
                for table in ("user_keys", "identity_keys",
                              "vault_verifiers"):
                    row = conn.execute(
                        f"SELECT 1 FROM {table} WHERE user_id=?"
                        " LIMIT 1", (user_id,)).fetchone()
                    if row is not None:
                        if began:
                            conn.rollback()
                        return False
                self._insert_vault_rows(user_id, vault, upsert=False)
                if began:
                    conn.commit()
                return True
            except sqlite3.IntegrityError:
                if began:
                    conn.rollback()
                return False

    def get_vault(self, user_id: str) -> dict | None:
        keys = {r["kind"]: dict(r) for r in self.conn.execute(
            "SELECT kind, wrapped_master_key, salt, kdf_params"
            " FROM user_keys WHERE user_id=?", (user_id,)).fetchall()}
        identity = self.conn.execute(
            "SELECT wrapped_private_key FROM identity_keys WHERE user_id=?",
            (user_id,)).fetchone()
        if not {"password", "recovery"} <= set(keys) or identity is None:
            return None
        return {
            "password_wrap": {"wrapped": keys["password"]["wrapped_master_key"],
                         "salt": keys["password"]["salt"],
                         "kdf_params": keys["password"]["kdf_params"]},
            "recovery_wrap": {"wrapped": keys["recovery"]["wrapped_master_key"],
                         "salt": keys["recovery"]["salt"],
                         "kdf_params": keys["recovery"]["kdf_params"]},
            "identity_wrapped": identity[0],
        }

    def get_identity_wrapped(self, user_id: str) -> bytes | None:
        row = self.conn.execute(
            "SELECT wrapped_private_key FROM identity_keys WHERE user_id=?",
            (user_id,)).fetchone()
        return row[0] if row else None

    def check_vault_proof(self, user_id: str, proof_hex: str) -> bool:
        """proof = HMAC-SHA256(masterKey, 'gallery-vault-proof-v1') hex.
        Only its SHA-256 is stored, so neither masterKey nor the
        password ever reaches the server."""
        import hmac as _hmac
        row = self.conn.execute(
            "SELECT verifier_hash FROM vault_verifiers WHERE user_id=?",
            (user_id,)).fetchone()
        if row is None:
            return False
        try:
            proof = bytes.fromhex(proof_hex)
        except (ValueError, TypeError):
            return False
        digest = hashlib.sha256(proof).hexdigest()
        return _hmac.compare_digest(digest, row[0])

    def update_password_wrap(self, user_id: str, wrap: dict) -> None:
        self.set_wrapped_master_key(
            user_id, "password", wrap["wrapped"], wrap.get("salt"),
            wrap.get("kdf_params"))

    # -- account sessions ------------------------------------------------
    # Identity is the gallery account (2026-12-24). The phone proves
    # it opened the vault (check_vault_proof) and gets a random
    # bearer token; only its SHA-256 is stored, bound to the user
    # and client kind. The Tailscale account of the connection --
    # which, with a shared family auth key, is the same for
    # everyone -- plays no part in who the server thinks you are.
    SESSION_TTL_DAYS = 30
    # last_seen_at / sliding expiry are refreshed at most this
    # often: a thumbnail grid fires many authenticated requests,
    # and each one used to take a write lock on the database.
    SESSION_TOUCH_MINUTES = 5

    def create_session(self, user_id: str, client: str) -> tuple[str, str]:
        """Issue a session token. Returns (token, expires_at). The
        raw token is returned once and never stored."""
        import secrets
        token = secrets.token_urlsafe(32)
        token_hash = hashlib.sha256(token.encode()).hexdigest()
        with self._lock, self.conn:
            # Opportunistic cleanup of this user's expired sessions.
            self.conn.execute(
                "DELETE FROM sessions WHERE user_id=?"
                " AND expires_at <= strftime('%Y-%m-%dT%H:%M:%fZ','now')",
                (user_id,))
            self.conn.execute(
                "INSERT INTO sessions(token_hash, user_id, client,"
                " expires_at) VALUES (?,?,?,"
                " strftime('%Y-%m-%dT%H:%M:%fZ','now',?))",
                (token_hash, user_id, client,
                 f"+{self.SESSION_TTL_DAYS} days"))
            expires = self.conn.execute(
                "SELECT expires_at FROM sessions WHERE token_hash=?",
                (token_hash,)).fetchone()[0]
        return token, expires

    def user_for_session(self, token: str, client: str) -> dict | None:
        """Resolve a bearer token to its user, or None. The token is
        bound to the client kind it was issued for: an ai token
        presented as gallery (or the reverse) is not a session.
        Use slides expiry forward once half the TTL has passed, so
        a phone that keeps uploading in the background does not get
        logged out mid-queue; a token idle for the full TTL dies."""
        if not token:
            return None
        token_hash = hashlib.sha256(token.encode()).hexdigest()
        with self._lock:
            row = self.conn.execute(
                "SELECT user_id, client, expires_at FROM sessions"
                " WHERE token_hash=?", (token_hash,)).fetchone()
            if row is None or row["client"] != client:
                return None
            now = self.conn.execute(
                "SELECT strftime('%Y-%m-%dT%H:%M:%fZ','now')"
            ).fetchone()[0]
            if row["expires_at"] <= now:
                with self.conn:
                    self.conn.execute(
                        "DELETE FROM sessions WHERE token_hash=?",
                        (token_hash,))
                return None
            half = self.SESSION_TTL_DAYS // 2
            with self.conn:
                # Touch at most once per SESSION_TOUCH_MINUTES
                # (or when the sliding expiry actually needs to
                # move); other requests are read-only.
                self.conn.execute(
                    "UPDATE sessions SET last_seen_at=?,"
                    " expires_at=CASE WHEN expires_at <"
                    "  strftime('%Y-%m-%dT%H:%M:%fZ','now',?)"
                    " THEN strftime('%Y-%m-%dT%H:%M:%fZ','now',?)"
                    " ELSE expires_at END"
                    " WHERE token_hash=?"
                    " AND (last_seen_at <="
                    "   strftime('%Y-%m-%dT%H:%M:%fZ','now',?)"
                    "  OR expires_at <"
                    "   strftime('%Y-%m-%dT%H:%M:%fZ','now',?))",
                    (now, f"+{half} days",
                     f"+{self.SESSION_TTL_DAYS} days", token_hash,
                     f"-{self.SESSION_TOUCH_MINUTES} minutes",
                     f"+{half} days"))
            return self.get_user(row["user_id"])

    def revoke_session(self, token: str) -> None:
        if not token:
            return
        token_hash = hashlib.sha256(token.encode()).hexdigest()
        with self._lock, self.conn:
            self.conn.execute(
                "DELETE FROM sessions WHERE token_hash=?", (token_hash,))

    def revoke_user_sessions(self, user_id: str) -> int:
        """Password change / recovery: every existing session dies;
        the phone that just proved the vault asks for a fresh one."""
        with self._lock, self.conn:
            cur = self.conn.execute(
                "DELETE FROM sessions WHERE user_id=?", (user_id,))
            return cur.rowcount

    # -- albums --------------------------------------------------------
    def _insert_album(self, owner_id: str, kind: str,
                      encrypted_meta: bytes | None = None,
                      wrapped_album_key: bytes | None = None) -> str:
        """Insert an album plus its owner membership. Caller owns the
        transaction. The owner is a member with full non-delete rights;
        delete is owner policy."""
        album_id, physical = new_id(), new_id()
        self.conn.execute(
            "INSERT INTO albums(id, owner_id, kind, physical_dir_id, encrypted_meta)"
            " VALUES (?,?,?,?,?)",
            (album_id, owner_id, kind, physical, encrypted_meta))
        self.conn.execute(
            "INSERT INTO album_members(album_id, user_id, can_view, can_upload,"
            " can_download, wrapped_album_key, shared_by) VALUES (?,?,1,1,1,?,?)",
            (album_id, owner_id, wrapped_album_key, owner_id))
        return album_id

    def _ensure_default_albums(self, owner_id: str) -> None:
        """Create any missing main/favorites albums for a user.
        Caller owns the transaction. Idempotent: existing default
        albums (and their owner membership / wrapped key) are left
        untouched; a missing owner membership is restored.

        wrapped_album_key stays NULL until the phone first opens the
        album: it generates the albumKey there and stores only the
        wrap (masterKey for main/favorites, the special passphrase
        for private). No album key is ever invented on the server.
        """
        for kind in DEFAULT_ALBUM_KINDS:
            row = self.conn.execute(
                "SELECT id FROM albums WHERE owner_id=? AND kind=?",
                (owner_id, kind)).fetchone()
            if row is None:
                self._insert_album(owner_id, kind)
            else:
                self.conn.execute(
                    "INSERT OR IGNORE INTO album_members(album_id, user_id,"
                    " can_view, can_upload, can_download, wrapped_album_key,"
                    " shared_by) VALUES (?,?,1,1,1,NULL,?)",
                    (row[0], owner_id, owner_id))

    def ensure_default_albums(self, owner_id: str) -> list[dict]:
        with self.conn:
            self._ensure_default_albums(owner_id)
        return self.list_default_albums(owner_id)

    def backfill_default_albums(self) -> None:
        """Give every existing user their default albums. Runs on
        startup; safe to run repeatedly."""
        user_ids = [r[0] for r in
                    self.conn.execute("SELECT id FROM users").fetchall()]
        with self.conn:
            for user_id in user_ids:
                self._ensure_default_albums(user_id)

    def list_default_albums(self, owner_id: str) -> list[dict]:
        rows = self.conn.execute(
            "SELECT id, kind, owner_id, physical_dir_id, created_at"
            " FROM albums WHERE owner_id=?"
            " AND kind IN ('main','favorites','private')"
            " ORDER BY CASE kind WHEN 'main' THEN 0"
            " WHEN 'favorites' THEN 1 ELSE 2 END",
            (owner_id,)).fetchall()
        return [dict(r) for r in rows]

    def create_album(self, owner_id: str, kind: str = "regular",
                     encrypted_meta: bytes | None = None,
                     wrapped_album_key: bytes | None = None) -> dict:
        """Manual album creation. Only regular/ai: main, favorites and
        private are created automatically with the user and cannot be
        created by hand; trash does not exist at this stage either."""
        if kind not in MANUAL_ALBUM_KINDS:
            raise ValueError(
                f"album kind {kind!r} cannot be created manually; "
                "main, favorites and private are default albums "
                "created with the user, and only regular (or ai) "
                "albums are manual")
        with self.conn:
            album_id = self._insert_album(
                owner_id, kind, encrypted_meta, wrapped_album_key)
        return self.get_album(album_id)

    def get_album(self, album_id: str) -> dict | None:
        row = self.conn.execute("SELECT * FROM albums WHERE id=?", (album_id,)).fetchone()
        return dict(row) if row else None

    def list_albums_for_user(self, user_id: str) -> list[dict]:
        rows = self.conn.execute(
            "SELECT a.*, m.can_view, m.can_upload, m.can_download,"
            " m.wrapped_album_key,"
            " (SELECT COUNT(*) FROM album_members mm"
            "  WHERE mm.album_id=a.id) AS member_count,"
            " (SELECT COUNT(*) FROM files f WHERE f.album_id=a.id"
            "  AND f.deleted_at IS NULL) AS file_count"
            " FROM albums a"
            " JOIN album_members m ON m.album_id=a.id"
            " WHERE m.user_id=? AND m.can_view=1 ORDER BY a.created_at",
            (user_id,)).fetchall()
        out=[]
        for r in rows:
            d=dict(r); d["is_shared"]=1 if d["member_count"]>1 else 0; out.append(d)
        return out

    def update_album_meta(self, album_id: str, owner_id: str,
                          encrypted_meta: bytes) -> dict:
        album=self.get_album(album_id)
        if album is None: raise ValueError("album not found")
        if album["owner_id"] != owner_id:
            raise DefaultAlbumError("only the owner manages the album")
        with self.conn:
            self.conn.execute("UPDATE albums SET encrypted_meta=? WHERE id=?",
                              (encrypted_meta, album_id))
        return self.get_album(album_id)

    def list_members(self, album_id: str) -> list[dict]:
        rows=self.conn.execute(
            "SELECT m.user_id, u.first_name, u.last_name, u.fingerprint,"
            " m.can_view, m.can_upload, m.can_download"
            " FROM album_members m JOIN users u ON u.id=m.user_id"
            " WHERE m.album_id=? ORDER BY u.first_name, u.last_name",
            (album_id,)).fetchall()
        return [dict(r) for r in rows]

    def set_album_key(self, album_id: str, owner_id: str,
                      wrapped_album_key: bytes,
                      encrypted_meta: bytes | None = None) -> dict:
        """Store the owner's wrapped albumKey (first open of an
        encrypted album). The wrap is opaque: masterKey-wrapped for
        main/favorites/regular, special-passphrase-wrapped for
        private. Replacing a different wrap is refused once the album
        has files, so a stray write cannot orphan encrypted photos;
        an empty album may be re-keyed (e.g. forgotten private
        passphrase before anything was uploaded)."""
        album = self.get_album(album_id)
        if album is None:
            raise ValueError("album not found")
        if album["owner_id"] != owner_id:
            raise DefaultAlbumError("only the owner sets the album key")
        member = self.membership(album_id, owner_id)
        existing = member["wrapped_album_key"] if member else None
        if existing is not None and existing != wrapped_album_key:
            count = self.conn.execute(
                "SELECT COUNT(*) FROM files WHERE album_id=?"
                " AND deleted_at IS NULL", (album_id,)).fetchone()[0]
            if count:
                raise ConflictError(
                    "album already has a key and files; refusing to "
                    "replace the wrapped album key")
        with self.conn:
            self.conn.execute(
                "INSERT INTO album_members(album_id, user_id, can_view,"
                " can_upload, can_download, wrapped_album_key, shared_by)"
                " VALUES (?,?,1,1,1,?,?)"
                " ON CONFLICT(album_id, user_id) DO UPDATE SET"
                " wrapped_album_key=excluded.wrapped_album_key",
                (album_id, owner_id, wrapped_album_key, owner_id))
            if encrypted_meta is not None:
                self.conn.execute(
                    "UPDATE albums SET encrypted_meta=? WHERE id=?",
                    (encrypted_meta, album_id))
        return self.get_album(album_id)

    def membership(self, album_id: str, user_id: str) -> dict | None:
        row = self.conn.execute(
            "SELECT * FROM album_members WHERE album_id=? AND user_id=?",
            (album_id, user_id)).fetchone()
        return dict(row) if row else None

    def add_member(self, album_id: str, user_id: str, shared_by: str,
                   wrapped_album_key: bytes | None,
                   can_upload: bool = False, can_download: bool = True) -> dict:
        # Default albums are private to the owner: nobody else may be
        # added, at the DB layer too (the HTTP layer rejects earlier).
        # Re-adding/updating the owner themself stays allowed.
        album = self.get_album(album_id)
        if album is None:
            raise ValueError("album not found")
        if album["kind"] != "regular" and user_id != album["owner_id"]:
            raise DefaultAlbumError(
                "only regular albums can be shared; main/favorites/"
                "private are private to the owner")
        # View is the minimum permission; upload/download imply it.
        self.conn.execute(
            "INSERT INTO album_members(album_id, user_id, can_view, can_upload,"
            " can_download, wrapped_album_key, shared_by) VALUES (?,?,1,?,?,?,?)"
            " ON CONFLICT(album_id, user_id) DO UPDATE SET can_view=1,"
            " can_upload=excluded.can_upload, can_download=excluded.can_download,"
            " wrapped_album_key=excluded.wrapped_album_key",
            (album_id, user_id, int(can_upload), int(can_download),
             wrapped_album_key, shared_by))
        self.conn.commit()
        return self.membership(album_id, user_id)

    def remove_member(self, album_id: str, user_id: str) -> None:
        # The owner can never be removed from their own default album.
        # (The HTTP layer rejects every member change on default
        # albums; here a stray non-owner row could still be cleaned.)
        album = self.get_album(album_id)
        if album is not None and user_id == album["owner_id"]:
            raise DefaultAlbumError(
                "the owner cannot be removed from their own album")
        self.conn.execute(
            "DELETE FROM album_members WHERE album_id=? AND user_id=?",
            (album_id, user_id))
        self.conn.commit()

    def rotate_album_key(self, album_id: str, owner_id: str,
                         remove_user_id: str,
                         owner_wrapped: bytes,
                         encrypted_meta: bytes | None,
                         member_wraps: dict, file_wraps: dict) -> None:
        """True revocation when a member is removed (2026-12-24).

        The phone generated a fresh albumKey and re-wrapped every
        fileKey (photos themselves are not re-encrypted), the album
        meta, its own wrap and a sealed wrap per remaining member.
        All of it lands in one transaction together with removing
        the member, so the removed member's old albumKey opens
        nothing the server still serves. Photos they already
        downloaded stay downloaded -- nothing can recall those.
        The wrap sets must cover exactly the remaining members and
        exactly every file of the album (trash included), or the
        whole rotation is refused.
        """
        album = self.get_album(album_id)
        if album is None:
            raise ValueError("album not found")
        if album["kind"] != "regular":
            raise DefaultAlbumError("only regular albums can be shared")
        if album["owner_id"] != owner_id:
            raise DefaultAlbumError("only the owner rotates the album key")
        if remove_user_id == owner_id:
            raise DefaultAlbumError(
                "the owner cannot be removed from their own album")
        if not owner_wrapped:
            raise ValueError("wrapped_album_key required")
        members = {r["user_id"] for r in self.conn.execute(
            "SELECT user_id FROM album_members WHERE album_id=?",
            (album_id,)).fetchall()}
        if remove_user_id not in members:
            raise ValueError("member not found")
        remaining = members - {remove_user_id, owner_id}
        if set(member_wraps) != remaining or not all(
                member_wraps.values()):
            raise ValueError(
                "member wraps must cover exactly the remaining members")
        file_ids = {r["id"] for r in self.conn.execute(
            "SELECT id FROM files WHERE album_id=?",
            (album_id,)).fetchall()}
        if set(file_wraps) != file_ids or not all(file_wraps.values()):
            raise ValueError(
                "file wraps must cover exactly every file of the album")
        with self.conn:
            self.conn.execute(
                "DELETE FROM album_members WHERE album_id=? AND user_id=?",
                (album_id, remove_user_id))
            self.conn.execute(
                "UPDATE album_members SET wrapped_album_key=?"
                " WHERE album_id=? AND user_id=?",
                (owner_wrapped, album_id, owner_id))
            for uid, wrap in member_wraps.items():
                self.conn.execute(
                    "UPDATE album_members SET wrapped_album_key=?"
                    " WHERE album_id=? AND user_id=?",
                    (wrap, album_id, uid))
            for fid, wrap in file_wraps.items():
                self.conn.execute(
                    "UPDATE files SET wrapped_file_key=? WHERE id=?",
                    (wrap, fid))
            if encrypted_meta is not None:
                self.conn.execute(
                    "UPDATE albums SET encrypted_meta=? WHERE id=?",
                    (encrypted_meta, album_id))

    # -- files / blobs ---------------------------------------------------
    def create_file(self, album_id: str, uploaded_by: str, size_encrypted: int,
                    sha256: str, wrapped_file_key: bytes,
                    encrypted_meta: bytes | None = None,
                    client_upload_id: str | None = None) -> dict:
        file_id, blob_id = new_id(), new_id()
        self.conn.execute(
            "INSERT INTO files(id, album_id, physical_blob_id, size_encrypted,"
            " sha256, encrypted_meta, wrapped_file_key, uploaded_by,"
            " client_upload_id)"
            " VALUES (?,?,?,?,?,?,?,?,?)",
            (file_id, album_id, blob_id, size_encrypted, sha256,
             encrypted_meta, wrapped_file_key, uploaded_by, client_upload_id))
        self.conn.commit()
        return self.get_file(file_id)

    def find_file_by_client_upload(self, album_id: str,
                                   client_upload_id: str) -> dict | None:
        row = self.conn.execute(
            "SELECT * FROM files WHERE album_id=? AND client_upload_id=?",
            (album_id, client_upload_id)).fetchone()
        return dict(row) if row else None

    def create_file_idempotent(self, album_id: str, uploaded_by: str,
                               size_encrypted: int, sha256: str,
                               wrapped_file_key: bytes,
                               encrypted_meta: bytes | None = None,
                               client_upload_id: str | None = None
                               ) -> tuple[dict, bool]:
        """(record, created). With a client_upload_id, a retry in the
        same album returns the existing file instead of a duplicate
        (partial unique index is the backstop under races)."""
        with self._lock:
            if client_upload_id:
                existing = self.find_file_by_client_upload(
                    album_id, client_upload_id)
                if existing is not None:
                    return existing, False
            try:
                return self.create_file(
                    album_id, uploaded_by, size_encrypted, sha256,
                    wrapped_file_key, encrypted_meta,
                    client_upload_id), True
            except sqlite3.IntegrityError:
                self.conn.rollback()
                if client_upload_id:
                    existing = self.find_file_by_client_upload(
                        album_id, client_upload_id)
                    if existing is not None:
                        return existing, False
                raise

    def move_files(self, target_album_id: str,
                   items: list[tuple[str, bytes]]) -> int:
        """Move files to another album in one transaction: only
        album_id + the fileKey re-wrapped for the target albumKey
        change; blobs are not touched (CAS path has no album in it).
        A trashed file (deleted_at set) rejects the whole move.
        Permission checks are the caller's job."""
        with self._lock, self.conn:
            for file_id, wrapped_file_key in items:
                cur = self.conn.execute(
                    "UPDATE files SET album_id=?, wrapped_file_key=?"
                    " WHERE id=? AND deleted_at IS NULL",
                    (target_album_id, wrapped_file_key, file_id))
                if cur.rowcount != 1:
                    raise ValueError(
                        f"file {file_id} not found or in trash")
        return len(items)

    def copy_files(self, target_album_id: str, uploaded_by: str,
                   items: list[dict]) -> list[dict]:
        """Copy files into another album in one transaction. Each item:
        {file_id, wrapped_file_key, encrypted_meta (bytes|None),
        meta_given (bool)}. New file rows (size/sha from the source,
        meta from the request when given else from the source) plus
        blob rows pointing at the same CAS relative_paths -- the
        physical blobs are shared, nothing is re-uploaded.
        Permission checks are the caller's job."""
        new_ids = []
        with self._lock, self.conn:
            for item in items:
                src = self.get_file(item["file_id"])
                if src is None:
                    raise ValueError(f"file {item['file_id']} not found")
                file_id = new_id()
                meta = item["encrypted_meta"] if item.get("meta_given") \
                    else src["encrypted_meta"]
                self.conn.execute(
                    "INSERT INTO files(id, album_id, physical_blob_id,"
                    " size_encrypted, sha256, encrypted_meta,"
                    " wrapped_file_key, uploaded_by)"
                    " VALUES (?,?,?,?,?,?,?,?)",
                    (file_id, target_album_id, new_id(),
                     src["size_encrypted"], src["sha256"], meta,
                     item["wrapped_file_key"], uploaded_by))
                for blob in self.list_blobs(src["id"]):
                    self.conn.execute(
                        "INSERT INTO blobs(id, file_id, kind,"
                        " relative_path, size, sha256)"
                        " VALUES (?,?,?,?,?,?)",
                        (new_id(), file_id, blob["kind"],
                         blob["relative_path"], blob["size"],
                         blob["sha256"]))
                new_ids.append(file_id)
        return [self.get_file(fid) for fid in new_ids]

    def trash_files(self, file_ids: list[str]) -> int:
        """Soft-delete many files in one transaction. Already-trashed
        files are not counted again. Permission checks are the
        caller's job."""
        trashed = 0
        with self._lock, self.conn:
            for file_id in file_ids:
                cur = self.conn.execute(
                    "UPDATE files SET"
                    " deleted_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')"
                    " WHERE id=? AND deleted_at IS NULL", (file_id,))
                trashed += cur.rowcount
        return trashed

    def get_file(self, file_id: str) -> dict | None:
        row = self.conn.execute("SELECT * FROM files WHERE id=?", (file_id,)).fetchone()
        return dict(row) if row else None

    def list_files(self, album_id: str) -> list[dict]:
        # Only files whose thumb200 already arrived: a file row is
        # created before its blobs upload, and showing it meanwhile
        # gives broken placeholders in the grid. It appears as soon
        # as the small thumbnail lands (uploaded first by the app).
        rows = self.conn.execute(
            "SELECT * FROM files WHERE album_id=? AND deleted_at IS NULL"
            " AND EXISTS (SELECT 1 FROM blobs WHERE blobs.file_id=files.id"
            " AND blobs.kind='thumb200')"
            " ORDER BY created_at", (album_id,)).fetchall()
        return [dict(r) for r in rows]

    def add_blob(self, file_id: str, kind: str, relative_path: str,
                 size: int, sha256: str) -> dict:
        blob_id = new_id()
        self.conn.execute(
            "INSERT INTO blobs(id, file_id, kind, relative_path, size, sha256)"
            " VALUES (?,?,?,?,?,?) ON CONFLICT(file_id, kind) DO UPDATE SET"
            " relative_path=excluded.relative_path, size=excluded.size,"
            " sha256=excluded.sha256",
            (blob_id, file_id, kind, relative_path, size, sha256))
        self.conn.commit()
        row = self.conn.execute(
            "SELECT * FROM blobs WHERE file_id=? AND kind=?",
            (file_id, kind)).fetchone()
        return dict(row)

    def get_blob(self, file_id: str, kind: str) -> dict | None:
        row = self.conn.execute(
            "SELECT * FROM blobs WHERE file_id=? AND kind=?",
            (file_id, kind)).fetchone()
        return dict(row) if row else None

    def soft_delete_file(self, file_id: str) -> None:
        self.conn.execute(
            "UPDATE files SET deleted_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')"
            " WHERE id=?", (file_id,))
        self.conn.commit()

    def list_trash(self, owner_id: str, include_private: bool=False) -> list[dict]:
        # Private trash is excluded by default: it must not appear in
        # the general trash without the private album password. The
        # client asks for it explicitly only from inside the opened
        # private album. Content stays encrypted either way.
        sql=("SELECT f.*, a.kind AS album_kind FROM files f"
             " JOIN albums a ON a.id=f.album_id"
             " WHERE a.owner_id=? AND f.deleted_at IS NOT NULL")
        if not include_private:
            sql += " AND a.kind != 'private'"
        sql += " ORDER BY f.deleted_at DESC"
        return [dict(r) for r in self.conn.execute(sql,(owner_id,)).fetchall()]

    def restore_file(self, file_id: str) -> None:
        self.conn.execute("UPDATE files SET deleted_at=NULL WHERE id=?",(file_id,))
        self.conn.commit()

    def list_blobs(self, file_id: str) -> list[dict]:
        return [dict(r) for r in self.conn.execute(
            "SELECT * FROM blobs WHERE file_id=?",(file_id,)).fetchall()]

    def list_all_blobs(self) -> list[dict]:
        return [dict(r) for r in self.conn.execute(
            "SELECT * FROM blobs ORDER BY relative_path").fetchall()]

    def update_blob_path(self, blob_id: str, relative_path: str) -> None:
        self.conn.execute(
            "UPDATE blobs SET relative_path=? WHERE id=?",
            (relative_path, blob_id))
        self.conn.commit()

    def count_blob_path(self, relative_path: str) -> int:
        return self.conn.execute(
            "SELECT COUNT(*) FROM blobs WHERE relative_path=?",
            (relative_path,)).fetchone()[0]

    def list_referenced_blob_paths(self) -> set[str]:
        """Every relative_path some blobs row still references.
        The CAS orphan sweep (blobs.sweep_orphans) deletes physical
        files outside this set; one query feeds the whole sweep."""
        return {r[0] for r in self.conn.execute(
            "SELECT DISTINCT relative_path FROM blobs").fetchall()}

    def delete_album(self, album_id: str, owner_id: str) -> None:
        """Delete an empty regular album (undo of a ZIP upload that
        created it). Owner-only, never a default/trash album, and
        refused while any file row remains -- including trashed
        ones, whose blobs would otherwise be orphaned on disk.
        The caller deletes the album's photos first; an album that
        gained other photos since is kept, not emptied."""
        album = self.get_album(album_id)
        if album is None:
            raise ValueError("album not found")
        if album["owner_id"] != owner_id:
            raise DefaultAlbumError("only the owner deletes an album")
        if album["kind"] in DEFAULT_ALBUM_KINDS or album["kind"] == "trash":
            raise DefaultAlbumError(
                "default albums cannot be deleted")
        with self._lock, self.conn:
            count = self.conn.execute(
                "SELECT COUNT(*) FROM files WHERE album_id=?",
                (album_id,)).fetchone()[0]
            if count:
                raise ConflictError(
                    f"album still has {count} files; not deleted")
            self.conn.execute(
                "DELETE FROM album_members WHERE album_id=?", (album_id,))
            self.conn.execute(
                "DELETE FROM albums WHERE id=?", (album_id,))

    def delete_file_permanent(self, file_id: str) -> list[dict]:
        """Delete the file + its blob rows. Returns only the blob
        rows whose physical file is now orphaned (no remaining row
        references that relative_path) -- with CAS sharing, deleting
        one copy must not delete a blob another file still uses.
        The caller deletes those physical files."""
        blobs = self.list_blobs(file_id)
        orphaned = []
        with self._lock, self.conn:
            self.conn.execute("DELETE FROM blobs WHERE file_id=?", (file_id,))
            self.conn.execute("DELETE FROM files WHERE id=?", (file_id,))
            seen = set()
            for blob in blobs:
                rel = blob["relative_path"]
                if rel in seen:
                    continue
                seen.add(rel)
                if self.count_blob_path(rel) == 0:
                    orphaned.append(blob)
        return orphaned
