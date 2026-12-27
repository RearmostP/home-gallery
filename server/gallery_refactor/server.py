"""Packet service for the gallery refactor.

Two clients, X-Client: gallery|ai, as today. HTTP by default; HTTPS is
opt-in and off by default (traffic already runs inside Tailscale and the
content is album-encrypted).

New-user intake (POST /users) follows RearmostP's flow: first + last name
and a public key from the phone. No email, no phone -- a private
gallery where everyone knows everyone; login picks the user by name
from the directory (GET /users) and the local password opens the
vault. The
password stays on the phone and is rejected if sent. Tailscale linking
is optional: the server must also work without Tailscale (future GitHub
use), with the server address configured in the app settings. Every
user gets default albums with the account -- 'main' (general
gallery), 'favorites' and 'private' -- private to the owner, with no
members and no sharing; sharing is only for regular albums the user
creates. Encrypted albums: the phone generates albumKey, wraps it
with masterKey (main/favorites/regular) or, for 'private', only with
a special passphrase typed at every open and never stored; fileKey
per file wraps with albumKey and photo/thumbs/meta are encrypted on
the phone before upload. The server holds no key and no plaintext.

Identity (2026-12-24): the gallery account, not the Tailscale
account. The family reaches the server through one manually defined
Tailscale auth key -- that key only opens the network, and everyone
arriving through it looks like the same Tailscale account, so whois
identity would make the whole family one user. Instead each person
signs in to the gallery with their own name+password: the phone
opens the vault locally and sends the vault proof once to
POST /session, which returns a random bearer token (only its
SHA-256 is stored, bound to user + client kind, 30-day sliding
expiry). Every other request carries Authorization: Bearer <token>
and is authorized as that gallery account. Sign-out
(DELETE /session) and password change revoke tokens.

Identity modes: "account" (production) requires a session token;
"local" (tests/dev only) additionally trusts the X-Tailscale-Id
header so the test suite can act as a user without a vault, and must
never be exposed outside a trusted boundary.

The server stores and returns opaque encrypted blobs and wrapped keys.
It never decrypts, never makes thumbnails, never reads EXIF.

Speed stage (2026-12-24): blobs are content-addressed
(blobs/aa/bb/<sha256>.enc, dedup; old album/file paths migrate on
startup), so moving a file between albums is one transaction that
only re-wraps fileKey for the target albumKey (POST /files/move),
copying shares the physical blob (POST /files/copy), trash is bulk
(POST /files/trash), upload retries are idempotent via
client_upload_id, and blob GETs carry ETag/Cache-Control immutable
for phone-side caching. A physical blob is deleted only when no
blobs row references it any more.
"""
from __future__ import annotations

import base64
import json
import mmap
import re
import ssl
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

from .blobs import BlobStore, migrate_to_cas, sweep_orphans
from .db import DEFAULT_ALBUM_KINDS, DefaultAlbumError, GalleryDB
from .permissions import Denied, require
from .users import (ConflictError, ValidationError, validate_login,
                    validate_new_user, validate_vault)

# Failed vault-proof attempts per (user, source IP): the proof is a
# 256-bit HMAC, so guessing is not the threat; this only stops a
# broken or hostile client from hammering /session and /vault/password.
_proof_failures: dict[tuple[str, str], list[float]] = {}
PROOF_FAILURE_LIMIT = 20
PROOF_FAILURE_WINDOW = 600.0

# Request size limits (2026-12-26): the app caps a photo at 95MB,
# so a single encrypted blob (original + GCM overhead) fits well
# under 128MiB. Anything larger is rejected with 413 before the
# body is read, instead of being loaded whole into memory. JSON
# control bodies (albums, move/copy item lists, wraps) are far
# smaller; the base64 JSON blob bridge gets the blob limit plus
# base64 inflation.
MAX_BLOB_BYTES = 128 * 1024 * 1024
MAX_JSON_BYTES = 16 * 1024 * 1024
MAX_BLOB_JSON_BYTES = MAX_BLOB_BYTES * 4 // 3 + 1024 * 1024
DOWNLOAD_CHUNK_BYTES = 256 * 1024


class RequestTooLarge(Exception):
    """Content-Length over the limit for this route (-> 413)."""


class LengthRequired(Exception):
    """Upload without Content-Length (-> 411). Without a declared
    length the body cannot be bounded or streamed, and treating it
    as 0 silently stored an empty blob (2026-12-26)."""


def b64d(value):
    return base64.b64decode(value) if value else None


def b64e(value):
    return base64.b64encode(value).decode() if isinstance(value, (bytes, bytearray)) else value


# JSON string escapes (RFC 8259): a client may legally write the
# base64 '/' as \/, embed \n line breaks, or use \uXXXX for any
# character. The streaming blob reader must decode those exactly
# like json.loads did, without holding the whole body in RAM.
_JSON_ESCAPES = {
    ord('"'): b'"', ord("\\"): b"\\", ord("/"): b"/",
    ord("b"): b"\b", ord("f"): b"\f", ord("n"): b"\n",
    ord("r"): b"\r", ord("t"): b"\t",
}
# URL-safe base64 (- and _) is accepted and mapped to the standard
# alphabet: the sha256 check still verifies the decoded content,
# so accepting both spellings cannot store different bytes.
_B64_TRANSLATE = bytes.maketrans(b"-_", b"+/")
_B64_WHITESPACE = b" \t\r\n\x0b\x0c"
_B64_INVALID = re.compile(rb"[^A-Za-z0-9+/=]")
# Raw control characters (incl. a literal newline) are invalid inside
# a JSON string -- json.loads rejects them -- so the data scanner
# stops on them too; only the escaped spelling (\n) is whitespace.
_JSON_SPECIAL = re.compile(rb'["\\\x00-\x1f]')
_HEX4 = re.compile(rb"[0-9a-fA-F]{4}\Z")


def _clean_b64_chunk(chunk: bytes) -> bytes:
    cleaned = chunk.translate(_B64_TRANSLATE, delete=_B64_WHITESPACE)
    if _B64_INVALID.search(cleaned):
        raise ValueError("invalid base64 in data")
    return cleaned


def _json_data_b64_chunks(mm, start: int):
    """Yield cleaned base64 chunks from the JSON string at ``start``
    in the mmap ``mm`` (just past its opening quote), decoding JSON
    escapes as they are met. Only one slice is in heap at a time.
    Raises ValueError on an unterminated string, a bad escape, or a
    character that is not base64/whitespace once unescaped."""
    pos = start
    while True:
        special = _JSON_SPECIAL.search(mm, pos)
        if special is None:
            raise ValueError("unterminated data string")
        idx = special.start()
        # Plain run up to the next quote/backslash, in slices so a
        # huge unescaped string is never copied whole.
        while pos < idx:
            step = min(65536, idx - pos)
            cleaned = _clean_b64_chunk(mm[pos:pos + step])
            pos += step
            if cleaned:
                yield cleaned
        if mm[idx] == ord('"'):
            return
        if mm[idx] < 0x20:
            raise ValueError("raw control character in data string")
        # Backslash escape.
        if idx + 1 >= len(mm):
            raise ValueError("unterminated data string")
        esc = mm[idx + 1]
        if esc in _JSON_ESCAPES:
            raw = _JSON_ESCAPES[esc]
            pos = idx + 2
        elif esc == ord("u"):
            hex_digits = mm[idx + 2:idx + 6]
            if not _HEX4.match(hex_digits):
                raise ValueError("invalid \\u escape in data")
            code = int(hex_digits, 16)
            pos = idx + 6
            if 0xD800 <= code <= 0xDBFF:
                # High surrogate: only valid paired with \uDC00-DFFF.
                low_hex = mm[pos + 2:pos + 6]
                if mm[pos:pos + 2] != b"\\u" or not _HEX4.match(low_hex):
                    raise ValueError("unpaired surrogate in data")
                low = int(low_hex, 16)
                if not 0xDC00 <= low <= 0xDFFF:
                    raise ValueError("unpaired surrogate in data")
                code = 0x10000 + ((code - 0xD800) << 10) + (low - 0xDC00)
                pos += 6
            elif 0xDC00 <= code <= 0xDFFF:
                raise ValueError("unpaired surrogate in data")
            raw = chr(code).encode("utf-8")
        else:
            raise ValueError("invalid escape in data")
        cleaned = _clean_b64_chunk(raw)
        if cleaned:
            yield cleaned


# Structural JSON validation for the blob bridge (2026-12-26): the
# body must be one JSON object, exactly like json.loads required,
# but scanned in place on the mmap so a ~171MB body is never copied
# to heap. Only the top-level "data" string span and "sha256" value
# are collected; every other value is validated and skipped. Keys
# are compared after escape decoding ("da\u0074a" is "data"), a
# duplicate "data" key is rejected instead of silently taking the
# first, and raw control characters inside any string are invalid.
_JSON_WS = b" \t\r\n"
_JSON_NUMBER = re.compile(
    rb"-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
_JSON_MAX_DEPTH = 200
_NON_ASCII = re.compile(rb"[^\x00-\x7f]")


def _json_skip_ws(mm, pos: int) -> int:
    end = len(mm)
    while pos < end and mm[pos] in _JSON_WS:
        pos += 1
    return pos


def _json_scan_string(mm, pos: int, collect_max: int = 0):
    """Scan the JSON string whose opening quote is at ``pos``.

    Returns (end, text): ``end`` just past the closing quote, and
    the escape-decoded text when it fits ``collect_max`` characters
    (else None; collect_max=0 collects nothing). Validates escapes,
    raw control characters and UTF-8 like json.loads, in slices.
    """
    start = pos + 1
    pos = start
    parts: list[str] | None = [] if collect_max else None
    collected = 0
    while True:
        special = _JSON_SPECIAL.search(mm, pos)
        if special is None:
            raise ValueError("unterminated string in JSON body")
        idx = special.start()
        # Plain run: validate UTF-8 (and collect) in slices. A
        # pure-ASCII run (the base64 data string) needs neither.
        run = pos
        if parts is None and not _NON_ASCII.search(mm, run, idx):
            run = idx
        while run < idx:
            step = min(65536, idx - run)
            # Do not split a multi-byte sequence at a slice edge:
            # back off over continuation bytes when more follows.
            while step > 1 and run + step < idx and \
                    mm[run + step] & 0xC0 == 0x80:
                step -= 1
            try:
                text = mm[run:run + step].decode("utf-8")
            except UnicodeDecodeError:
                raise ValueError("invalid UTF-8 in JSON body")
            if parts is not None:
                collected += len(text)
                if collected > collect_max:
                    parts = None
                else:
                    parts.append(text)
            run += step
        byte = mm[idx]
        if byte == ord('"'):
            return idx + 1, ("".join(parts)
                             if parts is not None else None)
        if byte < 0x20:
            raise ValueError("raw control character in JSON string")
        # Backslash escape.
        if idx + 1 >= len(mm):
            raise ValueError("unterminated string in JSON body")
        esc = mm[idx + 1]
        if esc in _JSON_ESCAPES:
            char = _JSON_ESCAPES[esc].decode()
            pos = idx + 2
        elif esc == ord("u"):
            hex_digits = mm[idx + 2:idx + 6]
            if not _HEX4.match(hex_digits):
                raise ValueError("invalid \\u escape in JSON body")
            code = int(hex_digits, 16)
            pos = idx + 6
            if 0xD800 <= code <= 0xDBFF and \
                    mm[pos:pos + 2] == b"\\u":
                low_hex = mm[pos + 2:pos + 6]
                if _HEX4.match(low_hex):
                    low = int(low_hex, 16)
                    if 0xDC00 <= low <= 0xDFFF:
                        code = (0x10000 + ((code - 0xD800) << 10)
                                + (low - 0xDC00))
                        pos += 6
            char = chr(code)
        else:
            raise ValueError("invalid escape in JSON body")
        if parts is not None:
            collected += 1
            if collected > collect_max:
                parts = None
            else:
                parts.append(char)


def _json_scan_value(mm, pos: int, depth: int) -> int:
    """Validate one JSON value at ``pos``; return just past it."""
    if depth > _JSON_MAX_DEPTH:
        raise ValueError("JSON body nested too deeply")
    pos = _json_skip_ws(mm, pos)
    if pos >= len(mm):
        raise ValueError("unexpected end of JSON body")
    byte = mm[pos]
    if byte == ord('"'):
        end, _ = _json_scan_string(mm, pos)
        return end
    if byte == ord("{"):
        pos = _json_skip_ws(mm, pos + 1)
        if pos < len(mm) and mm[pos] == ord("}"):
            return pos + 1
        while True:
            pos = _json_skip_ws(mm, pos)
            if pos >= len(mm) or mm[pos] != ord('"'):
                raise ValueError("object key must be a string")
            pos, _ = _json_scan_string(mm, pos)
            pos = _json_skip_ws(mm, pos)
            if pos >= len(mm) or mm[pos] != ord(":"):
                raise ValueError("expected ':' in JSON object")
            pos = _json_scan_value(mm, pos + 1, depth + 1)
            pos = _json_skip_ws(mm, pos)
            if pos < len(mm) and mm[pos] == ord(","):
                pos += 1
                continue
            if pos < len(mm) and mm[pos] == ord("}"):
                return pos + 1
            raise ValueError("expected ',' or '}' in JSON object")
    if byte == ord("["):
        pos = _json_skip_ws(mm, pos + 1)
        if pos < len(mm) and mm[pos] == ord("]"):
            return pos + 1
        while True:
            pos = _json_scan_value(mm, pos, depth + 1)
            pos = _json_skip_ws(mm, pos)
            if pos < len(mm) and mm[pos] == ord(","):
                pos += 1
                continue
            if pos < len(mm) and mm[pos] == ord("]"):
                return pos + 1
            raise ValueError("expected ',' or ']' in JSON array")
    for literal in (b"true", b"false", b"null"):
        if mm[pos:pos + len(literal)] == literal:
            return pos + len(literal)
    match = _JSON_NUMBER.match(mm, pos)
    if match is not None:
        return match.end()
    raise ValueError("invalid JSON value in body")


def _json_blob_fields(mm):
    """Validate the spooled body as one JSON object on the mmap.

    Returns (data_start, sha256): ``data_start`` is the offset just
    past the opening quote of the top-level "data" string (None
    when absent or not a string), ``sha256`` its top-level string
    value when it is 64 hex chars (else None). Raises ValueError
    on any structural invalidity or a duplicate "data" key.
    """
    pos = 0
    if mm[:3] == b"\xef\xbb\xbf":  # UTF-8 BOM, as json.loads allows
        pos = 3
    pos = _json_skip_ws(mm, pos)
    if pos >= len(mm) or mm[pos] != ord("{"):
        raise ValueError("JSON body must be an object")
    pos = _json_skip_ws(mm, pos + 1)
    data_start = None
    data_seen = False
    sha256 = None
    if pos < len(mm) and mm[pos] == ord("}"):
        pos += 1
    else:
        while True:
            pos = _json_skip_ws(mm, pos)
            if pos >= len(mm) or mm[pos] != ord('"'):
                raise ValueError("object key must be a string")
            pos, key = _json_scan_string(mm, pos, collect_max=64)
            pos = _json_skip_ws(mm, pos)
            if pos >= len(mm) or mm[pos] != ord(":"):
                raise ValueError("expected ':' in JSON object")
            pos = _json_skip_ws(mm, pos + 1)
            if key == "data":
                if data_seen:
                    raise ValueError("duplicate data field")
                data_seen = True
                if pos < len(mm) and mm[pos] == ord('"'):
                    data_start = pos + 1
                    pos, _ = _json_scan_string(mm, pos)
                else:
                    pos = _json_scan_value(mm, pos, 1)
            elif key == "sha256":
                if pos < len(mm) and mm[pos] == ord('"'):
                    pos, value = _json_scan_string(
                        mm, pos, collect_max=128)
                    sha256 = value if value is not None and \
                        re.fullmatch(r"[0-9a-fA-F]{64}",
                                     value) else None
                else:
                    sha256 = None
                    pos = _json_scan_value(mm, pos, 1)
            else:
                pos = _json_scan_value(mm, pos, 1)
            pos = _json_skip_ws(mm, pos)
            if pos < len(mm) and mm[pos] == ord(","):
                pos += 1
                continue
            if pos < len(mm) and mm[pos] == ord("}"):
                pos += 1
                break
            raise ValueError("expected ',' or '}' in JSON object")
    if _json_skip_ws(mm, pos) != len(mm):
        raise ValueError("trailing data after JSON object")
    return data_start, sha256


def public(row: dict) -> dict:
    return {k: b64e(v) for k, v in row.items()}


def public_vault(vault: dict) -> dict:
    return {
        "password_wrap": public(vault["password_wrap"]),
        "recovery_wrap": public(vault["recovery_wrap"]),
        "identity_wrapped": b64e(vault["identity_wrapped"]),
    }


class App:
    def __init__(self, data_dir: str | Path, identity: str = "local"):
        self.data_dir = Path(data_dir)
        self.identity = identity
        self.db = GalleryDB(self.data_dir / "gallery.db")
        self.blobs = BlobStore(self.data_dir)
        # CAS migration (speed stage): repoint old
        # blobs/<album>/<file> rows to blobs/aa/bb/<sha256>.enc.
        # Idempotent; missing files are skipped and logged.
        self.blob_migration = migrate_to_cas(self.db, self.blobs)


def make_handler(app: App):
    class Handler(BaseHTTPRequestHandler):
        # HTTP/1.0 on purpose: one request per connection, so an
        # unread body on an error path can never poison the next
        # request. Content-Length is still sent on every reply.
        def log_message(self, fmt, *args):
            # Access log for diagnosis: method/path/status only,
            # never bodies, headers or credentials.
            try:
                line = (f"{time.strftime('%Y-%m-%dT%H:%M:%S')} "
                        f"{self.client_address[0]} "
                        f"{self.command} {self.path} "
                        f"{fmt % args if args else fmt}\n")
                with open(app.data_dir / "access.log", "a") as fh:
                    fh.write(line)
            except Exception:
                pass

        def send_json(self, code, obj):
            body = json.dumps(obj).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def handle_one_request(self):
            # One SQLite connection per request thread, closed when
            # the request ends (2026-12-26): thread-per-request
            # otherwise leaks file descriptors for the process
            # lifetime. Keep-alive simply reopens on next request.
            try:
                super().handle_one_request()
            finally:
                app.db.close_thread_connection()

        def content_length(self, limit, *, required=False):
            """Declared body length, checked against ``limit``
            before anything is read. Raises RequestTooLarge (413),
            LengthRequired (411, uploads only) or ValueError (400
            on a malformed header)."""
            raw = self.headers.get("Content-Length")
            if raw is None:
                if required:
                    raise LengthRequired(
                        "Content-Length required for upload")
                return 0
            try:
                length = int(raw)
            except ValueError:
                raise ValueError("bad Content-Length")
            if length < 0:
                raise ValueError("bad Content-Length")
            if length > limit:
                # The unread body must not be parsed as the next
                # request on a keep-alive connection.
                self.close_connection = True
                raise RequestTooLarge(
                    f"request body over {limit} bytes")
            return length

        def read_json(self, limit=MAX_JSON_BYTES):
            length = self.content_length(limit)
            return json.loads(self.rfile.read(length) or b"{}")

        def read_json_blob(self, expected_sha256):
            """Store a base64-in-JSON blob without holding it in RAM.

            The AI-app bridge sends {"data": "<base64>",
            "sha256": "..."}; at the 128MiB blob cap that JSON is
            ~171MB, and read_json + b64decode held it several times
            over. Instead: spool the body to a temp file in chunks,
            mmap it (page cache, not heap), locate the data string,
            and base64-decode it in aligned slices into a second
            temp file that BlobStore.put_stream then hashes/stores
            in chunks. The body must be one structurally valid JSON
            object, validated by scanning the mmap (duplicate
            "data" rejected, keys matched after escape decoding,
            raw control characters in strings invalid). JSON
            escapes inside data (slash, newline, unicode escapes)
            are decoded while scanning, and URL-safe base64 (-/_)
            is accepted and mapped to the standard alphabet; the
            sha256 check verifies the decoded bytes either way.
            Peak heap is one slice. Returns
            (relative_path, digest, size), or None when the JSON
            carries no data field."""
            length = self.content_length(MAX_BLOB_JSON_BYTES,
                                         required=True)
            with tempfile.TemporaryFile() as spool:
                remaining = length
                while remaining > 0:
                    chunk = self.rfile.read(min(1024 * 1024, remaining))
                    if not chunk:
                        raise ValueError(
                            "request body shorter than Content-Length")
                    spool.write(chunk)
                    remaining -= len(chunk)
                spool.flush()
                if length == 0:
                    return None
                with mmap.mmap(spool.fileno(), 0,
                               access=mmap.ACCESS_READ) as mm:
                    # The body must be one structurally valid JSON
                    # object (scanned on the mmap, never copied);
                    # keys match after escape decoding and a
                    # duplicate "data" is rejected.
                    data_start, body_sha256 = _json_blob_fields(mm)
                    if data_start is None:
                        return None
                    expected = expected_sha256 or body_sha256
                    with tempfile.TemporaryFile() as decoded:
                        size = 0
                        pending = bytearray()
                        # Scan the data string in place, decoding
                        # JSON escapes (\/, \n, \uXXXX, ...) and
                        # mapping URL-safe -/_ as chunks arrive;
                        # the string itself is never copied whole.
                        for chunk in _json_data_b64_chunks(
                                mm, data_start):
                            pending += chunk
                            if len(pending) < 65536:
                                continue
                            # Decode only whole 4-char groups; the
                            # tail (with any padding) stays pending.
                            whole = len(pending) // 4 * 4
                            if whole == len(pending):
                                whole -= 4  # padding may still come
                            if whole > 0:
                                raw = base64.b64decode(
                                    bytes(pending[:whole]),
                                    validate=True)
                                del pending[:whole]
                                size += len(raw)
                                if size > MAX_BLOB_BYTES:
                                    raise RequestTooLarge(
                                        f"blob over {MAX_BLOB_BYTES}"
                                        " bytes")
                                decoded.write(raw)
                        if pending:
                            raw = base64.b64decode(
                                bytes(pending), validate=True)
                            size += len(raw)
                            if size > MAX_BLOB_BYTES:
                                raise RequestTooLarge(
                                    f"blob over {MAX_BLOB_BYTES} bytes")
                            decoded.write(raw)
                        if size == 0:
                            return None
                        decoded.seek(0)
                        rel, digest = app.blobs.put_stream(
                            decoded, size, expected)
                        return rel, digest, size

        def _store_blob_row(self, path, expected):
            """Store one blob and land its DB row. Caller holds
            app.blobs.lock across both, so the orphan sweep cannot
            delete a dedup-hit orphan in between."""
            if "application/json" in (
                    self.headers.get("Content-Type") or ""):
                # AI app bridge can only send text bodies, so it
                # uploads the same opaque blob base64-wrapped.
                stored = self.read_json_blob(expected)
                if stored is None:
                    raise ValueError("data required")
                rel, digest, size = stored
            else:
                # Raw upload: length required and checked before
                # reading, body streamed to disk in chunks. No
                # Content-Length is 411, not an empty blob stored
                # with 201.
                length = self.content_length(
                    MAX_BLOB_BYTES, required=True)
                rel, digest = app.blobs.put_stream(
                    self.rfile, length, expected)
                size = length
            return app.db.add_blob(path[1], path[3], rel, size, digest)

        @property
        def client(self):
            return self.headers.get("X-Client", "gallery")

        def bearer_token(self):
            auth = self.headers.get("Authorization") or ""
            if auth.lower().startswith("bearer "):
                return auth[7:].strip()
            return ""

        def current_user(self):
            # A session token decides who you are. The Tailscale
            # account of the connection never does: with the shared
            # family auth key it is the same for everyone.
            token = self.bearer_token()
            if token:
                return app.db.user_for_session(token, self.client)
            if app.identity == "local":
                # Tests/dev only: act as the user linked to this id.
                tailscale_id = self.headers.get("X-Tailscale-Id")
                if tailscale_id:
                    return app.db.get_user_by_tailscale(tailscale_id)
            return None

        def proof_rate_limited(self, user_id):
            now = time.time()
            key = (user_id, self.client_address[0])
            if len(_proof_failures) > 1024:
                for k in [k for k, v in _proof_failures.items()
                          if not v or now - v[-1] >= PROOF_FAILURE_WINDOW]:
                    del _proof_failures[k]
            recent = [t for t in _proof_failures.get(key, [])
                      if now - t < PROOF_FAILURE_WINDOW]
            if recent:
                _proof_failures[key] = recent
            else:
                _proof_failures.pop(key, None)
            return len(recent) >= PROOF_FAILURE_LIMIT

        def note_proof_failure(self, user_id):
            key = (user_id, self.client_address[0])
            _proof_failures.setdefault(key, []).append(time.time())

        def check_proof(self, user_id, proof):
            """Vault proof with a failure throttle. Sends 429 and
            returns None when throttled; True/False otherwise."""
            if self.proof_rate_limited(user_id):
                self.send_json(429, {"error": "too many failed "
                                              "attempts; wait a bit"})
                return None
            ok = app.db.check_vault_proof(user_id, proof or "")
            if not ok:
                self.note_proof_failure(user_id)
            return ok

        def issue_session(self, user_id):
            token, expires = app.db.create_session(user_id, self.client)
            return {"session_token": token, "session_expires_at": expires}

        def need_user(self):
            user = self.current_user()
            if user is None:
                self.send_json(403, {"error": "unknown user"})
            return user

        def need_gallery(self):
            if self.client != "gallery":
                raise Denied("only the gallery client does this")

        def parse_file_items(self, body, *, with_meta=False):
            """Validate move/copy items: [{file_id, wrapped_file_key
            (base64), encrypted_meta (base64, copy only, optional)}].
            Returns (target_album_id, items) with keys decoded;
            duplicates by file_id collapse to the first entry.
            Raises ValueError on a malformed body (-> 400)."""
            target = body.get("target_album_id")
            raw_items = body.get("items")
            if not isinstance(target, str) or not target:
                raise ValueError("target_album_id required")
            if not isinstance(raw_items, list):
                raise ValueError("items must be a list")
            items, seen = [], set()
            for raw in raw_items:
                if not isinstance(raw, dict):
                    raise ValueError("each item must be an object")
                file_id = raw.get("file_id")
                if not isinstance(file_id, str) or not file_id:
                    raise ValueError("file_id required per item")
                if file_id in seen:
                    continue
                seen.add(file_id)
                if not isinstance(raw.get("wrapped_file_key"), str):
                    raise ValueError("wrapped_file_key required per item")
                wrapped = b64d(raw.get("wrapped_file_key"))
                if not wrapped:
                    raise ValueError("wrapped_file_key required per item")
                item = {"file_id": file_id, "wrapped_file_key": wrapped}
                if with_meta:
                    meta = raw.get("encrypted_meta")
                    if meta is not None and not isinstance(meta, str):
                        raise ValueError("encrypted_meta must be base64")
                    item["meta_given"] = meta is not None
                    item["encrypted_meta"] = b64d(meta)
                items.append(item)
            return target, items

        def load_files(self, items):
            """Fetch the source record per item; sends 404 and returns
            None if any file does not exist."""
            records = []
            for item in items:
                record = app.db.get_file(item["file_id"])
                if record is None:
                    self.send_json(404, {"error": "file not found",
                                         "file_id": item["file_id"]})
                    return None
                records.append(record)
            return records

        def resolve_login_account(self, body):
            """user_id from the picker, or exact first+last name.
            Returns (account, error_response_sent)."""
            selector = validate_login(body)
            if selector.startswith("name:"):
                first, last = selector[5:].split("\x1f", 1)
                matches = app.db.get_users_by_name(first, last)
                if not matches:
                    self.send_json(404, {"error": "no account with this name"})
                    return None, True
                if len(matches) > 1:
                    self.send_json(409, {
                        "error": "ambiguous_name",
                        "message": "more than one user has this name; "
                                   "pick from the list",
                        "users": [{"id": m["id"],
                                   "first_name": m["first_name"],
                                   "last_name": m["last_name"],
                                   "fingerprint": m["fingerprint"]}
                                  for m in matches]})
                    return None, True
                return matches[0], False
            account = app.db.get_user(selector)
            if account is None:
                self.send_json(404, {"error": "no account with this id"})
                return None, True
            return account, False

        def do_GET(self):
            path = urlparse(self.path).path.strip("/").split("/")
            try:
                if path == ["health"]:
                    return self.send_json(200, {"ok": True, "service": "gallery"})
                if path == ["users"]:
                    # Directory for the login picker and sharing by clear
                    # name. Private gallery on a private network; names,
                    # public keys and fingerprints only -- there is no
                    # email/phone to expose.
                    return self.send_json(
                        200, {"users": [public(u) for u in app.db.list_users()]})
                user = self.need_user()
                if not user:
                    return
                if path == ["me"]:
                    safe = {k: user[k] for k in (
                        "id", "first_name", "last_name", "fingerprint")}
                    return self.send_json(200, {"user": safe})
                if path == ["identity"]:
                    # The signed-in user's own X25519 private key,
                    # wrapped by their masterKey. The phone opens it
                    # locally to unseal shared album keys; the server
                    # cannot open it. Gallery client only.
                    self.need_gallery()
                    wrapped = app.db.get_identity_wrapped(user["id"])
                    if wrapped is None:
                        return self.send_json(
                            404, {"error": "no identity key"})
                    return self.send_json(200, {
                        "identity_wrapped": b64e(wrapped),
                        "public_key": b64e(user["public_key"])})
                if path == ["albums"]:
                    albums = app.db.list_albums_for_user(user["id"])
                    if self.client == "ai":
                        # The AI client never sees the default albums
                        # (main/favorites/private); private exists
                        # only in the gallery client's menu.
                        albums = [a for a in albums
                                  if a["kind"] not in DEFAULT_ALBUM_KINDS
                                  and a["kind"] != "trash"]
                    return self.send_json(200, {"albums": [public(a) for a in albums]})
                if path == ["trash"]:
                    if self.client != "gallery":
                        raise Denied("only the gallery client sees trash")
                    qs = parse_qs(urlparse(self.path).query)
                    include_private = qs.get("include_private", ["0"])[0] == "1"
                    files = app.db.list_trash(user["id"], include_private)
                    return self.send_json(200, {"files": [public(f) for f in files]})
                if len(path) == 3 and path[0] == "albums" and path[2] == "members":
                    require(app.db, self.client, user["id"], path[1], "view")
                    return self.send_json(
                        200, {"members": app.db.list_members(path[1])})
                if len(path) == 3 and path[0] == "albums" and path[2] == "files":
                    require(app.db, self.client, user["id"], path[1], "view")
                    files = app.db.list_files(path[1])
                    return self.send_json(200, {"files": [public(f) for f in files]})
                if len(path) == 4 and path[0] == "files" and path[2] == "blob":
                    record = app.db.get_file(path[1])
                    if record is None:
                        return self.send_json(404, {"error": "file not found"})
                    # Viewing (thumbnails) needs view; only the
                    # original is a download. A view-only member
                    # still sees the album, just cannot take the
                    # full photo out.
                    require(app.db, self.client, user["id"],
                            record["album_id"],
                            "download" if path[3] == "original"
                            else "view")
                    blob = app.db.get_blob(path[1], path[3])
                    if blob is None:
                        return self.send_json(404, {"error": "blob not found"})
                    # CAS content never changes under its sha256, so
                    # the phone may cache it forever (private: it is
                    # still this user's encrypted photo). Permission
                    # was checked above, before any 304.
                    etag = f'"{blob["sha256"]}"'
                    cache = "private, max-age=31536000, immutable"
                    inm = (self.headers.get("If-None-Match") or "").strip()
                    if inm in (etag, blob["sha256"], f'W/{etag}'):
                        self.send_response(304)
                        self.send_header("Content-Length", "0")
                        self.send_header("ETag", etag)
                        self.send_header("Cache-Control", cache)
                        self.end_headers()
                        return
                    try:
                        fh, size = app.blobs.open(blob["relative_path"])
                    except FileNotFoundError:
                        # Row exists, file gone: a clean 404, not a
                        # dropped connection.
                        return self.send_json(
                            404, {"error": "blob file missing"})
                    with fh:
                        self.send_response(200)
                        self.send_header(
                            "Content-Type", "application/octet-stream")
                        self.send_header("Content-Length", str(size))
                        self.send_header("ETag", etag)
                        self.send_header("Cache-Control", cache)
                        self.end_headers()
                        while True:
                            chunk = fh.read(DOWNLOAD_CHUNK_BYTES)
                            if not chunk:
                                break
                            self.wfile.write(chunk)
                    return
                return self.send_json(404, {"error": "not found"})
            except RequestTooLarge as exc:
                return self.send_json(413, {"error": str(exc)})
            except Denied as exc:
                return self.send_json(403, {"error": str(exc)})

        def do_POST(self):
            path = urlparse(self.path).path.strip("/").split("/")
            try:
                body = self.read_json()
                if path == ["users"]:
                    # New-user intake. Password stays on the phone and
                    # is rejected if sent. The connection's Tailscale
                    # account is deliberately NOT linked: the family
                    # shares one manually defined auth key for network
                    # access, so binding it would collide every member
                    # into the first account. Identity is this gallery
                    # account; the vault proof is how the phone later
                    # proves it is this user.
                    fields = validate_new_user(body)
                    vault = validate_vault(body)
                    if app.identity == "local":
                        # Tests/dev only: link the id the test will
                        # present as X-Tailscale-Id. Production
                        # ("account") never links the connection.
                        fields["tailscale_id"] = (
                            fields["tailscale_id"]
                            or self.headers.get("X-Tailscale-Id"))
                    else:
                        fields["tailscale_id"] = None
                    user, created = app.db.create_user(**fields)
                    vault_stored = False
                    if vault is not None and created:
                        # Opaque wraps made on the phone; the server
                        # cannot open any of them. Only a brand-new
                        # user gets a first vault stored here, and
                        # only atomically-if-absent. This route is
                        # unauthenticated and name + public key are
                        # public directory data, so a repeat signup
                        # (created=False) stores NOTHING -- not even
                        # to complete a missing vault, since whoever
                        # sent it could then sign in with its proof
                        # and lock the owner out (takeover, fixed
                        # 2026-12-26). Production has no pre-vault
                        # accounts; a new account sends its vault
                        # in this same first request.
                        vault_stored = app.db.set_vault_if_absent(
                            user["id"], vault)
                    # Default albums (main, favorites, private) are
                    # created with the user in the same transaction; an
                    # identical retry returns the same ones, completing
                    # any missing.
                    out = {"user": public(user), "created": created,
                           "default_albums": app.db.list_default_albums(
                               user["id"])}
                    if created and vault_stored and \
                            self.client in ("gallery", "ai"):
                        # The phone just made this vault for a new
                        # account, so it has already proven itself;
                        # hand it a session so first setup does not
                        # need a second round trip. A repeat signup
                        # (created=False) proves nothing and gets no
                        # session; it signs in via POST /session
                        # with the vault proof like everyone else.
                        out.update(self.issue_session(user["id"]))
                    return self.send_json(201 if created else 200, out)
                if path == ["login"]:
                    # Existing account, new device: pick the user by
                    # name/id from the directory, return the vault
                    # wraps, and let the phone open them with the
                    # password or the paper recovery key. Neither is
                    # ever sent here.
                    account, failed = self.resolve_login_account(body)
                    if failed:
                        return
                    vault = app.db.get_vault(account["id"])
                    if vault is None:
                        return self.send_json(409, {
                            "error": "no_vault",
                            "message": "account has no vault yet; it "
                                       "cannot sign in until its owner "
                                       "sets one up"})
                    safe = {k: account[k] for k in (
                        "id", "first_name", "last_name",
                        "public_key", "fingerprint")}
                    return self.send_json(200, {
                        "user": public(safe),
                        "vault": public_vault(vault),
                        "default_albums": app.db.list_default_albums(
                            account["id"])})
                if path == ["session"]:
                    # Sign-in to the gallery account. The phone picked
                    # the user, opened the vault locally with that
                    # user's own password (or recovery key), and sends
                    # only the vault proof. The password, masterKey
                    # and the Tailscale account play no part here.
                    if self.client not in ("gallery", "ai"):
                        raise Denied("unknown client")
                    account, failed = self.resolve_login_account(body)
                    if failed:
                        return
                    ok = self.check_proof(account["id"],
                                          body.get("proof", ""))
                    if ok is None:
                        return
                    if not ok:
                        return self.send_json(
                            403, {"error": "vault proof does not match"})
                    out = self.issue_session(account["id"])
                    out["user"] = {k: account[k] for k in (
                        "id", "first_name", "last_name", "fingerprint")}
                    return self.send_json(200, out)
                if path == ["vault", "password"]:
                    # After recovery-key login the phone sets a new
                    # password wrap. Proof that it opened the vault is
                    # HMAC(masterKey, ...) -- masterKey itself and the
                    # new password never reach the server.
                    account, failed = self.resolve_login_account(body)
                    if failed:
                        return
                    ok = self.check_proof(account["id"],
                                          body.get("proof", ""))
                    if ok is None:
                        return
                    if not ok:
                        return self.send_json(
                            403, {"error": "vault proof does not match"})
                    fields: dict = {}
                    from .users import _wrap
                    wrap = _wrap(body, "password_wrap", fields)
                    if fields:
                        raise ValidationError(fields)
                    app.db.update_password_wrap(account["id"], wrap)
                    # A new password kills every old session; the
                    # phone asks for a fresh one with the same proof.
                    app.db.revoke_user_sessions(account["id"])
                    return self.send_json(200, {"ok": True})
                user = self.need_user()
                if not user:
                    return
                if path == ["vault", "complete"]:
                    # Vault re-wrap from the signed-in phone. Identity
                    # is the session's gallery account, and replacing
                    # the vault requires the vault proof. A FIRST
                    # vault is never stored here: with no existing
                    # vault there is no proof to check, and in
                    # IDENTITY=local mode the caller may only be
                    # whoever linked an X-Tailscale-Id -- storing
                    # their vault would hand them the account
                    # (2026-12-26). New accounts send the vault in
                    # the signup request itself; production has no
                    # pre-vault accounts to complete.
                    self.need_gallery()
                    vault = validate_vault(body)
                    if vault is None:
                        raise ValidationError(
                            {"vault": "required object with wraps"})
                    if app.db.get_vault(user["id"]) is None:
                        return self.send_json(403, {
                            "error": "no vault yet; a first vault is "
                                     "set at signup, not here"})
                    ok = self.check_proof(user["id"],
                                          body.get("proof", ""))
                    if ok is None:
                        return
                    if not ok:
                        return self.send_json(
                            403, {"error": "vault exists; proof "
                                           "required to replace it"})
                    app.db.set_vault(user["id"], vault)
                    return self.send_json(200, {"ok": True})
                if len(path) == 3 and path[0] == "files" and path[2] == "restore":
                    self.need_gallery()
                    record = app.db.get_file(path[1])
                    if record is None:
                        return self.send_json(404, {"error": "file not found"})
                    require(app.db, self.client, user["id"],
                            record["album_id"], "delete")
                    app.db.restore_file(path[1])
                    return self.send_json(200, {"ok": True})
                if path == ["files", "move"]:
                    # Speed stage: move between albums without
                    # re-uploading. The phone re-wraps each fileKey
                    # for the target albumKey; blobs (CAS) untouched.
                    self.need_gallery()
                    target, items = self.parse_file_items(body)
                    records = self.load_files(items)
                    if records is None:
                        return
                    for record in records:
                        if record["deleted_at"] is not None:
                            return self.send_json(409, {
                                "error": "file is in trash",
                                "file_id": record["id"]})
                        require(app.db, self.client, user["id"],
                                record["album_id"], "delete")
                    require(app.db, self.client, user["id"],
                            target, "upload")
                    moved = app.db.move_files(target, [
                        (i["file_id"], i["wrapped_file_key"])
                        for i in items])
                    return self.send_json(200, {"ok": True, "moved": moved})
                if path == ["files", "copy"]:
                    # Copy shares the physical CAS blobs: new file
                    # rows in the target, blob rows pointing at the
                    # same relative_paths, fileKey re-wrapped by the
                    # phone for the target albumKey.
                    self.need_gallery()
                    target, items = self.parse_file_items(
                        body, with_meta=True)
                    records = self.load_files(items)
                    if records is None:
                        return
                    for record in records:
                        require(app.db, self.client, user["id"],
                                record["album_id"], "download")
                    require(app.db, self.client, user["id"],
                            target, "upload")
                    files = app.db.copy_files(target, user["id"], items)
                    return self.send_json(
                        200, {"ok": True,
                              "files": [public(f) for f in files]})
                if path == ["files", "trash"]:
                    # Bulk soft-delete, one transaction.
                    self.need_gallery()
                    raw_ids = body.get("file_ids")
                    if not isinstance(raw_ids, list) or not all(
                            isinstance(f, str) and f for f in raw_ids):
                        raise ValueError("file_ids must be a list of ids")
                    file_ids = list(dict.fromkeys(raw_ids))
                    records = self.load_files(
                        [{"file_id": f} for f in file_ids])
                    if records is None:
                        return
                    for record in records:
                        require(app.db, self.client, user["id"],
                                record["album_id"], "delete")
                    trashed = app.db.trash_files(file_ids)
                    return self.send_json(
                        200, {"ok": True, "trashed": trashed})
                if path == ["trash", "empty"]:
                    if self.client != "gallery":
                        raise Denied("only the gallery client empties trash")
                    include_private = bool(body.get("include_private"))
                    removed = 0
                    for record in app.db.list_trash(user["id"], include_private):
                        for blob in app.db.delete_file_permanent(record["id"]):
                            app.blobs.delete(blob["relative_path"])
                        removed += 1
                    return self.send_json(200, {"ok": True, "removed": removed})
                if path == ["albums"]:
                    kind = body.get("kind", "regular")
                    if kind in DEFAULT_ALBUM_KINDS or kind == "trash":
                        return self.send_json(400, {"error":
                            f"album kind {kind!r} cannot be created "
                            "manually; main, favorites and private are "
                            "default albums created with the user, and "
                            "only regular (or ai) albums are manual"})
                    if kind not in ("regular", "ai"):
                        return self.send_json(
                            400, {"error": f"unknown album kind {kind!r}"})
                    if self.client == "ai" and kind not in ("regular", "ai"):
                        raise Denied(
                            "ai client may only create regular/ai albums")
                    album = app.db.create_album(
                        user["id"], body.get("kind", "regular"),
                        b64d(body.get("encrypted_meta")),
                        b64d(body.get("wrapped_album_key")))
                    return self.send_json(201, {"album": public(album)})
                if len(path) == 3 and path[0] == "albums" and path[2] == "members":
                    self.need_gallery()
                    require(app.db, self.client, user["id"], path[1], "share")
                    member_id = body.get("user_id")
                    if not isinstance(member_id, str) or not member_id:
                        raise ValueError("user_id required")
                    if member_id == user["id"]:
                        raise ValueError(
                            "the owner is already a member; owner "
                            "permissions cannot be changed")
                    if app.db.get_user(member_id) is None:
                        return self.send_json(
                            404, {"error": "user not found"})
                    wrapped = b64d(body.get("wrapped_album_key"))
                    if not wrapped:
                        raise ValueError(
                            "wrapped_album_key required: the album key "
                            "sealed to the member's public key")
                    member = app.db.add_member(
                        path[1], member_id, user["id"], wrapped,
                        bool(body.get("can_upload")),
                        bool(body.get("can_download", True)))
                    return self.send_json(201, {"member": public(member)})
                if len(path) == 3 and path[0] == "albums" and path[2] == "rotate":
                    # Removing a member for real: fresh albumKey,
                    # every fileKey re-wrapped on the phone, sealed
                    # wraps for the remaining members, all atomic.
                    self.need_gallery()
                    require(app.db, self.client, user["id"], path[1], "share")
                    def wrap_map(raw, key):
                        if not isinstance(raw, list):
                            raise ValueError(f"{key} must be a list")
                        out = {}
                        for item in raw:
                            if not isinstance(item, dict):
                                raise ValueError(f"{key} items must be objects")
                            ident = item.get("user_id") or item.get("file_id")
                            wrap = b64d(item.get("wrapped_album_key")
                                        or item.get("wrapped_file_key"))
                            if not isinstance(ident, str) or not ident or not wrap:
                                raise ValueError(
                                    f"{key} item needs an id and a wrap")
                            out[ident] = wrap
                        return out
                    app.db.rotate_album_key(
                        path[1], user["id"],
                        body.get("remove_user_id") or "",
                        b64d(body.get("wrapped_album_key")) or b"",
                        b64d(body.get("encrypted_meta")),
                        wrap_map(body.get("members"), "members"),
                        wrap_map(body.get("files"), "files"))
                    return self.send_json(200, {"ok": True})
                if len(path) == 3 and path[0] == "albums" and path[2] == "files":
                    require(app.db, self.client, user["id"], path[1], "upload")
                    # Idempotent upload: with a client_upload_id, a
                    # retry returns the already-created file (200)
                    # instead of making a duplicate row.
                    cuid = body.get("client_upload_id")
                    if cuid is not None and (
                            not isinstance(cuid, str) or not cuid):
                        raise ValueError(
                            "client_upload_id must be a non-empty string")
                    if cuid:
                        existing = app.db.find_file_by_client_upload(
                            path[1], cuid)
                        if existing is not None:
                            return self.send_json(200, {
                                "file": public(existing),
                                "blob_kinds": [b["kind"] for b in
                                               app.db.list_blobs(
                                                   existing["id"])],
                            })
                    record, created = app.db.create_file_idempotent(
                        path[1], user["id"], int(body["size_encrypted"]),
                        body["sha256"], b64d(body["wrapped_file_key"]),
                        b64d(body.get("encrypted_meta")), cuid)
                    return self.send_json(
                        201 if created else 200, {"file": public(record)})
                return self.send_json(404, {"error": "not found"})
            except RequestTooLarge as exc:
                return self.send_json(413, {"error": str(exc)})
            except ValidationError as exc:
                return self.send_json(
                    400, {"error": "validation", "fields": exc.fields})
            except ConflictError as exc:
                return self.send_json(409, {"error": str(exc)})
            except (Denied, DefaultAlbumError) as exc:
                return self.send_json(403, {"error": str(exc)})
            except (KeyError, ValueError) as exc:
                return self.send_json(400, {"error": str(exc)})

        def do_PUT(self):
            path = urlparse(self.path).path.strip("/").split("/")
            try:
                user = self.need_user()
                if not user:
                    return
                if len(path) == 3 and path[0] == "albums" and path[2] == "key":
                    # First open of an encrypted album: the phone
                    # generated albumKey and stores only its wrap
                    # (masterKey, or the private album's special
                    # passphrase). Owner only, gallery client only;
                    # the server cannot open the wrap.
                    if self.client != "gallery":
                        raise Denied("only the gallery client sets album keys")
                    body = self.read_json()
                    wrapped = b64d(body.get("wrapped_album_key"))
                    if not wrapped:
                        return self.send_json(
                            400, {"error": "wrapped_album_key required"})
                    album = app.db.set_album_key(
                        path[1], user["id"], wrapped,
                        b64d(body.get("encrypted_meta")))
                    return self.send_json(200, {"album": public(album)})
                if len(path) == 3 and path[0] == "albums" and path[2] == "meta":
                    if self.client != "gallery":
                        raise Denied("only the gallery client manages albums")
                    body = self.read_json()
                    meta = b64d(body.get("encrypted_meta"))
                    if not meta:
                        return self.send_json(
                            400, {"error": "encrypted_meta required"})
                    album = app.db.update_album_meta(path[1], user["id"], meta)
                    return self.send_json(200, {"album": public(album)})
                if len(path) == 4 and path[0] == "files" and path[2] == "blob":
                    record = app.db.get_file(path[1])
                    if record is None:
                        return self.send_json(404, {"error": "file not found"})
                    require(app.db, self.client, user["id"],
                            record["album_id"], "upload")
                    if path[3] not in ("original", "thumb200", "thumb800",
                                       "thumb1600", "meta"):
                        return self.send_json(400, {"error": "unknown blob kind"})
                    expected = self.headers.get("X-Sha256")
                    # Hold the store lock across storing the blob
                    # and landing its DB row: the orphan sweep
                    # takes the same lock before deleting, so a
                    # dedup hit on an old orphan cannot be swept
                    # between put_stream and add_blob.
                    with app.blobs.lock:
                        blob = self._store_blob_row(
                            path, expected)
                    return self.send_json(201, {"blob": public(blob)})
                return self.send_json(404, {"error": "not found"})

            except RequestTooLarge as exc:
                return self.send_json(413, {"error": str(exc)})
            except LengthRequired as exc:
                return self.send_json(411, {"error": str(exc)})
            except (Denied, DefaultAlbumError) as exc:
                return self.send_json(403, {"error": str(exc)})
            except ConflictError as exc:
                return self.send_json(409, {"error": str(exc)})
            except ValueError as exc:
                code = 404 if "not found" in str(exc) else 422
                return self.send_json(code, {"error": str(exc)})

        def do_DELETE(self):
            path = urlparse(self.path).path.strip("/").split("/")
            try:
                if path == ["session"]:
                    # Sign-out: revoke this token. Idempotent -- an
                    # already-dead token is still "signed out".
                    app.db.revoke_session(self.bearer_token())
                    return self.send_json(200, {"ok": True})
                user = self.need_user()
                if not user:
                    return
                if len(path) == 3 and path[0] == "files" and path[2] == "permanent":
                    self.need_gallery()
                    record = app.db.get_file(path[1])
                    if record is None:
                        return self.send_json(404, {"error": "file not found"})
                    require(app.db, self.client, user["id"],
                            record["album_id"], "delete")
                    for blob in app.db.delete_file_permanent(path[1]):
                        app.blobs.delete(blob["relative_path"])
                    return self.send_json(200, {"ok": True})
                if len(path) == 2 and path[0] == "files":
                    record = app.db.get_file(path[1])
                    if record is None:
                        return self.send_json(404, {"error": "file not found"})
                    require(app.db, self.client, user["id"],
                            record["album_id"], "delete")
                    app.db.soft_delete_file(path[1])
                    return self.send_json(200, {"ok": True})
                if len(path) == 4 and path[0] == "albums" and path[2] == "members":
                    self.need_gallery()
                    require(app.db, self.client, user["id"], path[1], "share")
                    app.db.remove_member(path[1], path[3])
                    return self.send_json(200, {"ok": True})
                if len(path) == 2 and path[0] == "albums":
                    # Undo of a ZIP upload: delete an album it created,
                    # once its photos are gone. Gallery client only,
                    # owner-only (require "delete"), empty albums only
                    # (409 while files remain, default albums refused).
                    if self.client != "gallery":
                        raise Denied(
                            "only the gallery client deletes albums")
                    require(app.db, self.client, user["id"],
                            path[1], "delete")
                    app.db.delete_album(path[1], user["id"])
                    return self.send_json(200, {"ok": True})
                return self.send_json(404, {"error": "not found"})
            except RequestTooLarge as exc:
                return self.send_json(413, {"error": str(exc)})
            except (Denied, DefaultAlbumError) as exc:
                return self.send_json(403, {"error": str(exc)})
            except ConflictError as exc:
                return self.send_json(409, {"error": str(exc)})
            except ValueError as exc:
                code = 404 if "not found" in str(exc) else 422
                return self.send_json(code, {"error": str(exc)})

    return Handler


def _orphan_sweep_loop(app: App, interval_seconds: float,
                       grace_seconds: float = 3600.0) -> None:
    """Periodic CAS orphan sweep (2026-12-27 review #4/#5): one
    mechanism for both leaks -- a blob whose DB row never landed,
    and files left behind by a crash between row deletion and
    physical delete. Runs in a daemon thread; never raises."""
    while True:
        time.sleep(interval_seconds)
        try:
            stats = sweep_orphans(app.db, app.blobs,
                                  grace_seconds=grace_seconds)
            if stats["deleted"] or stats["errors"]:
                print(f"orphan sweep: {stats}", file=sys.stderr)
        except Exception as exc:  # a sweep failure must not kill the loop
            print(f"orphan sweep failed: {exc}", file=sys.stderr)


def serve(data_dir, host="127.0.0.1", port=8878, https=False,
          certfile=None, keyfile=None, identity="local",
          orphan_sweep_hours=6.0):
    """HTTPS off by default, per RearmostP's decision.

    orphan_sweep_hours > 0 starts the periodic CAS orphan sweep
    (blobs.sweep_orphans); 0 disables it."""
    app = App(data_dir, identity=identity)
    httpd = ThreadingHTTPServer((host, port), make_handler(app))
    if orphan_sweep_hours > 0:
        threading.Thread(
            target=_orphan_sweep_loop,
            args=(app, orphan_sweep_hours * 3600.0),
            daemon=True).start()
    if https:
        if not certfile or not keyfile:
            raise ValueError("https requires certfile and keyfile")
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ctx.load_cert_chain(certfile, keyfile)
        httpd.socket = ctx.wrap_socket(httpd.socket, server_side=True)
    return httpd


if __name__ == "__main__":
    import os
    data = os.environ.get("GALLERY_DATA") or os.environ.get("GALLERY_REFACTOR_DATA", "../data")
    server = serve(data, host=os.environ.get("HOST", "127.0.0.1"),
                   port=int(os.environ.get("PORT", "8878")),
                   https=os.environ.get("HTTPS") == "1",
                   certfile=os.environ.get("CERTFILE"),
                   keyfile=os.environ.get("KEYFILE"),
                   identity=os.environ.get("IDENTITY", "local"),
                   orphan_sweep_hours=float(
                       os.environ.get("ORPHAN_SWEEP_HOURS", "6")))
    print(f"gallery on {server.server_address}, https="
          f"{os.environ.get('HTTPS') == '1'}, "
          f"identity={os.environ.get('IDENTITY', 'local')}")
    server.serve_forever()
