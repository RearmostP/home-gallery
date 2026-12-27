"""Encrypted blob storage, content-addressed (CAS). Ids/hashes only on
disk; content is opaque.

Layout (speed stage, 2026-12-24): every blob lives at
``blobs/aa/bb/<sha256>.enc`` where sha256 is the hash of the
ciphertext and aa/bb are its first 2+2 hex chars (sharding). The same
ciphertext is stored once no matter how many file/blob rows point at
it (dedup), so copy between albums shares the physical blob and move
does not touch blobs at all. A physical file may only be deleted when
no blobs row references its relative_path any more (the DB layer
decides that; see GalleryDB.delete_file_permanent).

Old layout was ``blobs/<album_id>/<file_id>[-suffix].enc``;
migrate_to_cas() moves existing rows/files to CAS on server startup,
idempotently and without losing a file that is missing on disk.
"""
from __future__ import annotations

import hashlib
import os
import re
import shutil
import sys
import threading
import time
import uuid
from pathlib import Path

_SHA256_RE = re.compile(r"^[0-9a-f]{64}$")


def cas_relative_path(sha256: str) -> str:
    if not _SHA256_RE.match(sha256 or ""):
        raise ValueError("sha256 must be 64 lowercase hex chars")
    return f"blobs/{sha256[0:2]}/{sha256[2:4]}/{sha256}.enc"


def is_cas_path(relative_path: str, sha256: str | None = None) -> bool:
    if sha256 is not None:
        return relative_path == cas_relative_path(sha256) \
            if _SHA256_RE.match(sha256 or "") else False
    parts = (relative_path or "").split("/")
    return (len(parts) == 4 and parts[0] == "blobs"
            and parts[3].endswith(".enc")
            and bool(_SHA256_RE.match(parts[3][:-4]))
            and parts[1] == parts[3][0:2] and parts[2] == parts[3][2:4])


class BlobStore:
    def __init__(self, root: str | Path):
        self.root = Path(root)
        self.root.mkdir(parents=True, exist_ok=True)
        # One lock for the whole store-and-reference dance: an
        # upload holds it across put/put_stream + add_blob, and
        # the orphan sweep holds it across its final re-check +
        # delete. Without it, re-uploading content that already
        # sits on disk as an old orphan could lose the file to
        # the sweep between dedup and the DB row landing.
        self.lock = threading.RLock()

    def path_for(self, relative_path: str) -> Path:
        path = (self.root / relative_path).resolve()
        if self.root.resolve() not in path.parents:
            raise ValueError("path escapes blob root")
        return path

    def exists(self, relative_path: str) -> bool:
        return self.path_for(relative_path).is_file()

    def put(self, album_id: str, file_id: str, kind: str, data: bytes,
            expected_sha256: str | None = None) -> tuple[str, str]:
        """Store ciphertext at its CAS path. album/file/kind no longer
        decide the path (kept in the signature for callers); identical
        content already on disk is not written again (dedup)."""
        digest = hashlib.sha256(data).hexdigest()
        if expected_sha256 and digest != expected_sha256:
            raise ValueError("sha256 mismatch")
        rel = cas_relative_path(digest)
        path = self.path_for(rel)
        with self.lock:
            if path.is_file() and path.stat().st_size == len(data):
                # Dedup hit on a possibly-old orphan: refresh
                # mtime so the sweep's grace window restarts.
                os.utime(path, None)
                return rel, digest
            path.parent.mkdir(parents=True, exist_ok=True)
            tmp = path.with_name(path.name + f".{uuid.uuid4().hex}.tmp")
            try:
                tmp.write_bytes(data)
                tmp.replace(path)
            finally:
                tmp.unlink(missing_ok=True)
        return rel, digest

    def get(self, relative_path: str) -> bytes:
        return self.path_for(relative_path).read_bytes()

    def open(self, relative_path: str):
        """Open a blob for chunked download. Returns (file, size).
        Raises FileNotFoundError when the row exists but the file
        is gone, so the handler can answer 404 instead of dropping
        the connection."""
        path = self.path_for(relative_path)
        fh = path.open("rb")  # FileNotFoundError propagates
        return fh, path.stat().st_size

    def put_stream(self, stream, length: int,
                   expected_sha256: str | None = None
                   ) -> tuple[str, str]:
        """Store exactly ``length`` bytes read from ``stream`` in
        chunks, hashing as they arrive, so an upload is never held
        whole in memory. Same CAS/dedup result as put()."""
        root = self.root.resolve()
        root.mkdir(parents=True, exist_ok=True)
        tmp = root / f".upload-{uuid.uuid4().hex}.tmp"
        digest = hashlib.sha256()
        remaining = length
        try:
            with tmp.open("wb") as out:
                while remaining > 0:
                    chunk = stream.read(min(1024 * 1024, remaining))
                    if not chunk:
                        raise ValueError("request body shorter than"
                                         " Content-Length")
                    digest.update(chunk)
                    out.write(chunk)
                    remaining -= len(chunk)
            hex_digest = digest.hexdigest()
            if expected_sha256 and hex_digest != expected_sha256:
                raise ValueError("sha256 mismatch")
            rel = cas_relative_path(hex_digest)
            path = self.path_for(rel)
            with self.lock:
                if path.is_file() and path.stat().st_size == length:
                    # Dedup hit on a possibly-old orphan: refresh
                    # mtime so the sweep's grace window restarts.
                    os.utime(path, None)
                    return rel, hex_digest  # tmp removed below
                path.parent.mkdir(parents=True, exist_ok=True)
                tmp.replace(path)
            return rel, hex_digest
        finally:
            tmp.unlink(missing_ok=True)

    def delete(self, relative_path: str) -> None:
        """Delete the physical file. Callers must first make sure no
        blobs row references relative_path any more."""
        path = self.path_for(relative_path)
        path.unlink(missing_ok=True)
        # Prune now-empty shard/album dirs, best effort, never root.
        parent = path.parent
        while parent != self.root.resolve() and \
                self.root.resolve() in parent.parents:
            try:
                parent.rmdir()
            except OSError:
                break
            parent = parent.parent


def sweep_orphans(db, store: "BlobStore", *,
                  grace_seconds: float = 3600.0,
                  dry_run: bool = False) -> dict:
    """Delete CAS files no blobs row references any more.

    One mechanism, two leak paths (2026-12-27 review #4/#5):
    - a blob stored to disk whose add_blob row never landed
      (failed insert after put_stream succeeded);
    - physical files left behind when trash/empty or permanent
      delete crashed between row deletion and file deletion.

    Only files matching the CAS layout are touched; legacy
    blobs/<album>/<file> paths are left to migrate_to_cas. A file
    younger than grace_seconds is skipped: an upload stores the
    blob before its DB row exists, so a just-landed file may still
    be referenced seconds from now.
    """
    referenced = db.list_referenced_blob_paths()
    root = store.root.resolve()
    cas_root = root / "blobs"
    stats = {"scanned": 0, "deleted": 0, "would_delete": 0,
             "kept_referenced": 0, "kept_grace": 0,
             "kept_legacy": 0, "errors": 0}
    if not cas_root.is_dir():
        return stats
    now = time.time()
    for dirpath, _dirnames, filenames in os.walk(cas_root):
        for name in filenames:
            path = Path(dirpath) / name
            rel = path.relative_to(root).as_posix()
            if not is_cas_path(rel):
                stats["kept_legacy"] += 1
                continue
            stats["scanned"] += 1
            if rel in referenced:
                stats["kept_referenced"] += 1
                continue
            try:
                age = now - path.stat().st_mtime
            except OSError:
                stats["errors"] += 1
                continue
            if age < grace_seconds:
                stats["kept_grace"] += 1
                continue
            if dry_run:
                stats["would_delete"] += 1
                continue
            # Final re-check + delete under the store lock: an
            # upload holds the same lock across dedup + add_blob,
            # so either its row is visible here, or its dedup
            # touch lands after we release and the file is gone
            # only if nobody re-referenced it. Age is re-checked
            # too: the touch may have landed while we waited.
            with store.lock:
                if db.count_blob_path(rel):
                    stats["kept_referenced"] += 1
                    continue
                try:
                    if time.time() - path.stat().st_mtime < grace_seconds:
                        stats["kept_grace"] += 1
                        continue
                except OSError:
                    stats["errors"] += 1
                    continue
                try:
                    store.delete(rel)
                    stats["deleted"] += 1
                except OSError:
                    stats["errors"] += 1
    return stats


def migrate_to_cas(db, store: BlobStore) -> dict:
    """Move every blobs row to its CAS path. Idempotent; runs on
    startup. A row whose file is missing on disk is skipped and
    logged (never dropped). The old physical file is deleted only
    after all rows moved and only if no row references it any more,
    so a crash mid-migration leaves both copies and the next startup
    finishes the job."""
    stats = {"rows": 0, "already_cas": 0, "migrated": 0,
             "missing": 0, "old_deleted": 0}
    old_paths: set[str] = set()
    for row in db.list_all_blobs():
        stats["rows"] += 1
        rel, sha = row["relative_path"], row["sha256"]
        if is_cas_path(rel, sha):
            stats["already_cas"] += 1
            if not store.exists(rel):
                stats["missing"] += 1
                print(f"blob migration: CAS file missing on disk, "
                      f"kept row: {rel}", file=sys.stderr)
            continue
        if not _SHA256_RE.match(sha or ""):
            stats["missing"] += 1
            print(f"blob migration: bad sha256 in row, skipped: {rel}",
                  file=sys.stderr)
            continue
        src = store.path_for(rel)
        if not src.is_file():
            stats["missing"] += 1
            print(f"blob migration: file missing on disk, "
                  f"skipped row: {rel}", file=sys.stderr)
            continue
        dst_rel = cas_relative_path(sha)
        dst = store.path_for(dst_rel)
        if dst.is_file():
            if dst.stat().st_size != row["size"]:
                stats["missing"] += 1
                print(f"blob migration: CAS target exists with wrong "
                      f"size, skipped row: {rel} -> {dst_rel}",
                      file=sys.stderr)
                continue
            # Same content already stored (dedup): just repoint.
        else:
            dst.parent.mkdir(parents=True, exist_ok=True)
            tmp = dst.with_name(dst.name + f".{uuid.uuid4().hex}.tmp")
            try:
                shutil.copyfile(src, tmp)
                tmp.replace(dst)
            finally:
                tmp.unlink(missing_ok=True)
        db.update_blob_path(row["id"], dst_rel)
        stats["migrated"] += 1
        old_paths.add(rel)
    for rel in old_paths:
        if db.count_blob_path(rel) == 0:
            store.delete(rel)
            stats["old_deleted"] += 1
    if stats["migrated"] or stats["missing"]:
        print(f"blob CAS migration: {stats}", file=sys.stderr)
    return stats
