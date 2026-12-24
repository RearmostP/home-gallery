-- Home gallery refactor, stage 1. SQLite, one file.
-- Server stores opaque encrypted blobs and wrapped keys only.
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS users (
    id             TEXT PRIMARY KEY,               -- internal UUID, used everywhere
    first_name     TEXT NOT NULL,
    last_name      TEXT NOT NULL,
    -- Private gallery: no email/phone at all (removed 2026-12-22).
    -- Everyone knows everyone; login picks the user by name from the
    -- directory and the local password opens the vault on the phone.
    -- No password is stored here; it stays on the phone.
    tailscale_id   TEXT UNIQUE,                    -- legacy link only; identity is the gallery account session (see sessions), never the Tailscale account
    public_key     BLOB NOT NULL,                  -- X25519 public key, public by design
    fingerprint    TEXT NOT NULL,                  -- short fingerprint for out-of-band check
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_users_public_key
    ON users(public_key);

CREATE TABLE IF NOT EXISTS user_keys (
    user_id        TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind           TEXT NOT NULL CHECK (kind IN ('password','recovery')),
    wrapped_master_key BLOB NOT NULL,              -- masterKey wrapped; server cannot open
    salt           BLOB,
    kdf_params     TEXT,                           -- JSON: Argon2id parameters
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    PRIMARY KEY (user_id, kind)
);

-- Final vault flow (decided 2026-12-22): password opens the vault on
-- setup / a new device, biometrics (Android Keystore, phone-only)
-- unlock day to day, and a paper recovery key is the recovery path.
-- masterKey is wrapped by the password and by the recovery key
-- (user_keys kinds 'password'/'recovery'); the X25519 private key is
-- wrapped by masterKey (identity_keys). Login picks the user
-- by name/id from the directory; the password opens the vault locally.
CREATE TABLE IF NOT EXISTS identity_keys (
    user_id        TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    wrapped_private_key BLOB NOT NULL,             -- private key wrapped by masterKey
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

CREATE TABLE IF NOT EXISTS vault_verifiers (
    user_id        TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    -- SHA-256 of HMAC-SHA256(masterKey, 'gallery-vault-proof-v1').
    -- Lets the phone prove it opened the vault (e.g. to replace the
    -- password wrap after recovery) without sending masterKey or the
    -- password. masterKey is random 256-bit, so this hash is not a
    -- password oracle.
    verifier_hash  TEXT NOT NULL,
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

-- Account sessions (2026-12-24): identity is the gallery account,
-- not the Tailscale account. The network (a manually defined auth
-- key shared by the family) only carries traffic; who you are in
-- the gallery is proven on the phone by opening the vault with your
-- own name+password, then sending the vault proof once to POST
-- /session. The server issues a random token and stores only its
-- SHA-256 here, bound to the user and to the client kind
-- (gallery|ai), so an ai-scoped token cannot be replayed as the
-- gallery client. Tokens expire; use renews them (sliding), and
-- sign-out / password change revokes them.
CREATE TABLE IF NOT EXISTS sessions (
    token_hash TEXT PRIMARY KEY,                 -- SHA-256 hex of the bearer token
    user_id    TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    client     TEXT NOT NULL CHECK (client IN ('gallery','ai')),
    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    last_seen_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    expires_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sessions_user ON sessions(user_id);

CREATE TABLE IF NOT EXISTS albums (
    id             TEXT PRIMARY KEY,               -- random UUID, navigation id
    owner_id       TEXT NOT NULL REFERENCES users(id),
    kind           TEXT NOT NULL DEFAULT 'regular'
                   CHECK (kind IN ('regular','ai','main','favorites','private','trash')),
    physical_dir_id TEXT NOT NULL UNIQUE,          -- random id of on-disk directory
    encrypted_meta BLOB,                           -- album name etc., encrypted with albumKey
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

CREATE TABLE IF NOT EXISTS album_members (
    album_id       TEXT NOT NULL REFERENCES albums(id) ON DELETE CASCADE,
    user_id        TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    can_view       INTEGER NOT NULL DEFAULT 1 CHECK (can_view IN (0,1)),
    can_upload     INTEGER NOT NULL DEFAULT 0 CHECK (can_upload IN (0,1)),
    can_download   INTEGER NOT NULL DEFAULT 0 CHECK (can_download IN (0,1)),
    -- Delete is owner-only by policy; deliberately no can_delete column.
    wrapped_album_key BLOB,                        -- albumKey sealed to member public key
    shared_by      TEXT REFERENCES users(id),
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    PRIMARY KEY (album_id, user_id),
    CHECK (can_view = 1 OR (can_upload = 0 AND can_download = 0))
);

CREATE TABLE IF NOT EXISTS files (
    id             TEXT PRIMARY KEY,               -- random UUID per file
    album_id       TEXT NOT NULL REFERENCES albums(id) ON DELETE CASCADE,
    physical_blob_id TEXT NOT NULL UNIQUE,         -- random id of primary blob on disk
    size_encrypted INTEGER NOT NULL CHECK (size_encrypted >= 0),
    sha256         TEXT NOT NULL,                  -- hash of encrypted blob, for integrity
    encrypted_meta BLOB,                           -- name, taken-at, location, flags
    wrapped_file_key BLOB NOT NULL,                -- fileKey wrapped with albumKey
    uploaded_by    TEXT REFERENCES users(id),
    client_upload_id TEXT,                         -- phone-generated upload id; retry-safe (see partial unique index)
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
    deleted_at     TEXT
);

CREATE TABLE IF NOT EXISTS blobs (
    id             TEXT PRIMARY KEY,
    file_id        TEXT NOT NULL REFERENCES files(id) ON DELETE CASCADE,
    kind           TEXT NOT NULL
                   CHECK (kind IN ('original','thumb200','thumb800','thumb1600','meta')),
    relative_path  TEXT NOT NULL,                  -- CAS: blobs/aa/bb/<sha256>.enc; many rows may share one physical blob (copy/dedup), so NOT unique
    size           INTEGER NOT NULL CHECK (size >= 0),
    sha256         TEXT NOT NULL,
    UNIQUE (file_id, kind)
);

-- Exactly one default album of each kind per user: the general gallery
-- ('main'), 'favorites' and the private album ('private'), created
-- with the user. They are private to the owner (no members/sharing);
-- sharing is only for regular albums. The private album's albumKey is
-- wrapped only by a special passphrase typed on the phone at every
-- open (never stored, never wrapped by masterKey), so it does not
-- appear in the main gallery and the vault alone cannot open it.
-- No 'trash' default album at this stage.
CREATE UNIQUE INDEX IF NOT EXISTS idx_albums_default_owner_kind
    ON albums(owner_id, kind) WHERE kind IN ('main','favorites','private');
CREATE INDEX IF NOT EXISTS idx_albums_owner ON albums(owner_id);
CREATE INDEX IF NOT EXISTS idx_members_user ON album_members(user_id);
CREATE INDEX IF NOT EXISTS idx_files_album ON files(album_id, deleted_at);
CREATE INDEX IF NOT EXISTS idx_blobs_file ON blobs(file_id);
CREATE INDEX IF NOT EXISTS idx_blobs_relative_path ON blobs(relative_path);
-- Idempotent upload: one file per (album, client_upload_id) when the
-- phone sends one; NULLs (old rows, copies) never collide.
CREATE UNIQUE INDEX IF NOT EXISTS idx_files_client_upload
    ON files(album_id, client_upload_id)
    WHERE client_upload_id IS NOT NULL;
