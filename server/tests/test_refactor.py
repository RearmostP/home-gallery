import base64
import hashlib
import hmac
import json
import sqlite3
import tempfile
import threading
import unittest
import urllib.request
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from gallery_refactor.blobs import (BlobStore, cas_relative_path,
                                    is_cas_path, migrate_to_cas,
                                    sweep_orphans)
from gallery_refactor.db import DefaultAlbumError, GalleryDB
from gallery_refactor.permissions import Denied, require
from gallery_refactor.server import serve
from gallery_refactor.users import ConflictError, ValidationError, validate_new_user


def b64(data: bytes) -> str:
    return base64.b64encode(data).decode()


class RefactorTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = GalleryDB(Path(self.tmp.name) / "gallery.db")
        self.owner, _ = self.db.create_user(
            first_name="RearmostP", last_name="לוי",
            public_key=b"o" * 32, tailscale_id="ts-owner")
        self.friend, _ = self.db.create_user(
            first_name="אמא", last_name="לוי",
            public_key=b"f" * 32, tailscale_id="ts-friend")

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()

    def test_internal_ids_and_names(self):
        self.assertTrue(self.owner["id"])
        self.assertNotEqual(self.owner["id"], "ts-owner")
        self.assertEqual(self.owner["first_name"], "RearmostP")
        self.assertEqual(self.owner["last_name"], "לוי")
        self.assertTrue(self.owner["fingerprint"])
        names = [u["first_name"] for u in self.db.list_users()]
        self.assertIn("אמא", names)

    def test_view_is_minimum_permission(self):
        album = self.db.create_album(self.owner["id"])
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.conn.execute(
                "INSERT INTO album_members(album_id,user_id,can_view,can_upload)"
                " VALUES (?,?,0,1)", (album["id"], self.friend["id"]))

    def test_sharing_and_delete_owner_only(self):
        album = self.db.create_album(self.owner["id"], wrapped_album_key=b"owner-wrap")
        self.db.add_member(album["id"], self.friend["id"], self.owner["id"],
                           b"sealed-for-friend", can_upload=True)
        member = self.db.membership(album["id"], self.friend["id"])
        self.assertEqual(member["wrapped_album_key"], b"sealed-for-friend")
        require(self.db, "gallery", self.friend["id"], album["id"], "upload")
        with self.assertRaises(Denied):
            require(self.db, "gallery", self.friend["id"], album["id"], "delete")
        require(self.db, "gallery", self.owner["id"], album["id"], "delete")
        with self.assertRaises(Denied):
            require(self.db, "gallery", self.friend["id"], album["id"], "share")

    def test_ai_client_restricted_from_default_albums(self):
        # AI albums are regular albums named "AI · ..." (the gallery
        # app shows them too), so ai may use regular/ai -- but never
        # main/favorites/private, even for the owner.
        home = self.db.create_album(self.owner["id"], kind="regular")
        ai = self.db.create_album(self.owner["id"], kind="ai")
        require(self.db, "ai", self.owner["id"], ai["id"], "upload")
        require(self.db, "ai", self.owner["id"], home["id"], "view")
        for album in self.db.list_default_albums(self.owner["id"]):
            with self.assertRaises(Denied):
                require(self.db, "ai", self.owner["id"], album["id"], "view")

    def test_file_blob_roundtrip_and_hash(self):
        album = self.db.create_album(self.owner["id"])
        data = b"opaque-encrypted-bytes" * 100
        digest = hashlib.sha256(data).hexdigest()
        record = self.db.create_file(album["id"], self.owner["id"], len(data),
                                     digest, b"wrapped-file-key", b"enc-meta")
        store = BlobStore(self.tmp.name)
        rel, got = store.put(album["id"], record["id"], "original", data, digest)
        self.assertEqual(got, digest)
        self.assertNotIn("RearmostP", rel)
        self.assertEqual(store.get(rel), data)
        with self.assertRaises(ValueError):
            store.put(album["id"], record["id"], "thumb200", data, "0" * 64)

    def test_http_end_to_end(self):
        httpd = serve(Path(self.tmp.name) / "srv", port=0)
        port = httpd.server_address[1]
        thread = threading.Thread(target=httpd.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{port}"

        def call(method, path, body=None, headers=None, raw=None):
            data = raw if raw is not None else (
                json.dumps(body).encode() if body is not None else None)
            req = urllib.request.Request(base + path, data=data, method=method)
            for key, value in (headers or {}).items():
                req.add_header(key, value)
            try:
                with urllib.request.urlopen(req) as resp:
                    return resp.status, json.loads(resp.read() or b"{}")
            except urllib.error.HTTPError as exc:
                return exc.code, json.loads(exc.read() or b"{}")

        try:
            code, out = call("POST", "/users", {
                "tailscale_id": "ts-http", "first_name": "RearmostP",
                "last_name": "לוי",
                "public_key": b64(b"p" * 32)})
            self.assertEqual(code, 201)
            self.assertTrue(out["created"])
            self.assertNotIn("email", out["user"])
            self.assertNotIn("phone", out["user"])
            auth = {"X-Tailscale-Id": "ts-http", "X-Client": "gallery"}
            code, out = call("POST", "/albums",
                             {"kind": "ai", "wrapped_album_key": b64(b"wrap")}, auth)
            self.assertEqual(code, 201)
            album_id = out["album"]["id"]
            data = b"ciphertext"
            digest = hashlib.sha256(data).hexdigest()
            code, out = call("POST", f"/albums/{album_id}/files", {
                "size_encrypted": len(data), "sha256": digest,
                "wrapped_file_key": b64(b"file-key-wrap")}, auth)
            self.assertEqual(code, 201)
            file_id = out["file"]["id"]
            code, out = call("PUT", f"/files/{file_id}/blob/original",
                             headers={**auth, "X-Sha256": digest}, raw=data)
            self.assertEqual(code, 201)
            req = urllib.request.Request(
                base + f"/files/{file_id}/blob/original")
            for key, value in auth.items():
                req.add_header(key, value)
            with urllib.request.urlopen(req) as resp:
                self.assertEqual(resp.read(), data)
            # AI app bridge sends text only: same blob base64 in JSON.
            thumb = b"cipher-thumb"
            code, out = call("PUT", f"/files/{file_id}/blob/thumb200",
                             {"data": b64(thumb),
                              "sha256": hashlib.sha256(thumb).hexdigest()},
                             {**auth, "Content-Type": "application/json"})
            self.assertEqual(code, 201)
            req = urllib.request.Request(
                base + f"/files/{file_id}/blob/thumb200")
            for key, value in auth.items():
                req.add_header(key, value)
            with urllib.request.urlopen(req) as resp:
                self.assertEqual(resp.read(), thumb)
            # AI client creates its regular "AI · ..." albums, but
            # never a default album.
            code, _ = call("POST", "/albums", {"kind": "regular"},
                           {"X-Tailscale-Id": "ts-http", "X-Client": "ai"})
            self.assertEqual(code, 201)
            code, _ = call("POST", "/albums", {"kind": "private"},
                           {"X-Tailscale-Id": "ts-http", "X-Client": "ai"})
            self.assertEqual(code, 400)
        finally:
            httpd.shutdown()


class NewUserIntakeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = GalleryDB(Path(self.tmp.name) / "gallery.db")

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()

    def payload(self, **over):
        body = {"first_name": "  RearmostP ", "last_name": "לוי",
                "public_key": b64(b"k" * 32)}
        body.update(over)
        return body

    def test_intake_without_tailscale_stores_name_and_key_only(self):
        fields = validate_new_user(self.payload())
        user, created = self.db.create_user(**fields)
        self.assertTrue(created)
        self.assertTrue(user["id"])
        self.assertEqual(user["first_name"], "RearmostP")
        self.assertNotIn("email", user)
        self.assertNotIn("phone", user)
        self.assertIsNone(user["tailscale_id"])
        self.assertEqual(user["public_key"], b"k" * 32)
        self.assertTrue(user["fingerprint"])
        # Directory listing has no contact details to expose.
        listed = self.db.list_users()[0]
        self.assertNotIn("email", listed)
        self.assertNotIn("phone", listed)

    def test_email_and_phone_rejected_entirely(self):
        # Private gallery: contact details are not collected at all.
        for field, value in (("email", "rearmostp@example.com"),
                             ("phone", "0501234567")):
            with self.assertRaises(ValidationError) as ctx:
                validate_new_user(self.payload(**{field: value}))
            self.assertIn(field, ctx.exception.fields)

    def test_password_and_private_key_rejected(self):
        for secret in ("password", "private_key"):
            with self.assertRaises(ValidationError) as ctx:
                validate_new_user(self.payload(**{secret: "hunter2"}))
            self.assertIn(secret, ctx.exception.fields)

    def test_validation_errors_per_field(self):
        with self.assertRaises(ValidationError) as ctx:
            validate_new_user({"first_name": "", "last_name": "",
                               "public_key": b64(b"short")})
        for field in ("first_name", "last_name", "public_key"):
            self.assertIn(field, ctx.exception.fields)

    def test_retry_same_user_is_idempotent_conflict_is_409(self):
        fields = validate_new_user(self.payload())
        user, created = self.db.create_user(**fields)
        again, created_again = self.db.create_user(**fields)
        self.assertTrue(created)
        self.assertFalse(created_again)
        self.assertEqual(again["id"], user["id"])
        # Same name, different key: a different person, allowed.
        other = validate_new_user(self.payload(public_key=b64(b"x" * 32)))
        twin, twin_created = self.db.create_user(**other)
        self.assertTrue(twin_created)
        self.assertNotEqual(twin["id"], user["id"])
        # Same Tailscale account, different key: conflict.
        clash = validate_new_user(self.payload(
            public_key=b64(b"w" * 32), tailscale_id="ts-clash"))
        self.db.create_user(**validate_new_user(self.payload(
            public_key=b64(b"v" * 32), tailscale_id="ts-clash")))
        with self.assertRaises(ConflictError):
            self.db.create_user(**clash)

    def test_http_intake_status_codes(self):
        httpd = serve(Path(self.tmp.name) / "srv", port=0)
        port = httpd.server_address[1]
        thread = threading.Thread(target=httpd.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{port}"

        def post(body):
            req = urllib.request.Request(
                base + "/users", data=json.dumps(body).encode(), method="POST")
            try:
                with urllib.request.urlopen(req) as resp:
                    return resp.status, json.loads(resp.read())
            except urllib.error.HTTPError as exc:
                return exc.code, json.loads(exc.read())

        try:
            code, out = post(self.payload())
            self.assertEqual(code, 201)
            self.assertIsNone(out["user"]["tailscale_id"])
            code, out = post(self.payload())
            self.assertEqual(code, 200)
            self.assertFalse(out["created"])
            code, out = post(self.payload(password="hunter2"))
            self.assertEqual(code, 400)
            self.assertIn("password", out["fields"])
            code, out = post(self.payload(email="rearmostp@example.com"))
            self.assertEqual(code, 400)
            self.assertIn("email", out["fields"])
        finally:
            httpd.shutdown()

    def test_migration_from_stage1_schema(self):
        path = Path(self.tmp.name) / "old.db"
        conn = sqlite3.connect(path)
        conn.execute(
            "CREATE TABLE users (id TEXT PRIMARY KEY,"
            " first_name TEXT NOT NULL DEFAULT '',"
            " last_name TEXT NOT NULL DEFAULT '',"
            " tailscale_id TEXT NOT NULL UNIQUE, public_key BLOB,"
            " fingerprint TEXT, created_at TEXT NOT NULL DEFAULT 'x')")
        conn.execute(
            "INSERT INTO users(id, first_name, last_name, tailscale_id)"
            " VALUES ('abc123', 'RearmostP', 'לוי', 'ts-old')")
        conn.commit()
        conn.close()
        db = GalleryDB(path)
        try:
            user = db.get_user("abc123")
            self.assertEqual(user["tailscale_id"], "ts-old")
            self.assertNotIn("email", user)
            self.assertNotIn("phone", user)
            created, _ = db.create_user(
                first_name="חדש", last_name="משתמש",
                public_key=b"n" * 32)
            self.assertIsNone(created["tailscale_id"])
        finally:
            db.close()


    def test_migration_drops_email_phone_columns(self):
        path = Path(self.tmp.name) / "contact.db"
        conn = sqlite3.connect(path)
        conn.execute(
            "CREATE TABLE users (id TEXT PRIMARY KEY,"
            " first_name TEXT NOT NULL, last_name TEXT NOT NULL,"
            " email TEXT, phone TEXT, tailscale_id TEXT UNIQUE,"
            " public_key BLOB NOT NULL, fingerprint TEXT NOT NULL,"
            " created_at TEXT NOT NULL DEFAULT 'x',"
            " CHECK (email IS NOT NULL OR phone IS NOT NULL))")
        conn.execute(
            "CREATE UNIQUE INDEX idx_users_email ON users(email)")
        conn.execute(
            "INSERT INTO users(id, first_name, last_name, email,"
            " tailscale_id, public_key, fingerprint)"
            " VALUES ('keepme', 'RearmostP', 'לוי', 'd@example.com',"
            " 'ts-keep', ?, 'fp')", (b"k" * 32,))
        conn.commit(); conn.close()
        db = GalleryDB(path)
        try:
            cols = {r[1] for r in db.conn.execute("PRAGMA table_info(users)")}
            self.assertNotIn("email", cols)
            self.assertNotIn("phone", cols)
            user = db.get_user("keepme")
            self.assertEqual(user["first_name"], "RearmostP")
            self.assertEqual(len(db.list_default_albums("keepme")), 3)
        finally:
            db.close()


class DefaultAlbumsTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.path = Path(self.tmp.name) / "gallery.db"
        self.db = GalleryDB(self.path)
        self.owner, _ = self.db.create_user(
            first_name="RearmostP", last_name="לוי",
            public_key=b"o" * 32, tailscale_id="ts-owner")
        self.friend, _ = self.db.create_user(
            first_name="אמא", last_name="לוי",
            public_key=b"f" * 32, tailscale_id="ts-friend")

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()

    def members(self, album_id):
        return self.db.conn.execute(
            "SELECT * FROM album_members WHERE album_id=?",
            (album_id,)).fetchall()

    def test_new_user_gets_main_favorites_private_owner_only(self):
        defaults = self.db.list_default_albums(self.owner["id"])
        self.assertEqual([a["kind"] for a in defaults],
                         ["main", "favorites", "private"])
        self.assertEqual(len({a["id"] for a in defaults}), 3)
        self.assertEqual(len({a["physical_dir_id"] for a in defaults}), 3)
        for album in defaults:
            self.assertEqual(album["owner_id"], self.owner["id"])
            self.assertTrue(album["created_at"])
            rows = self.members(album["id"])
            self.assertEqual(len(rows), 1)
            member = dict(rows[0])
            self.assertEqual(member["user_id"], self.owner["id"])
            self.assertEqual(
                (member["can_view"], member["can_upload"],
                 member["can_download"]), (1, 1, 1))
            # Phone generates the key on first open: none invented here.
            self.assertIsNone(member["wrapped_album_key"])
        # No trash or other default album sneaks in.
        kinds = [a["kind"] for a in
                 self.db.list_albums_for_user(self.owner["id"])]
        self.assertEqual(sorted(kinds), ["favorites", "main", "private"])

    def test_retry_no_duplicate_and_completes_missing(self):
        before = self.db.list_default_albums(self.owner["id"])
        again, created = self.db.create_user(
            first_name="RearmostP", last_name="לוי",
            public_key=b"o" * 32, tailscale_id="ts-owner")
        self.assertFalse(created)
        self.assertEqual(self.db.list_default_albums(again["id"]), before)
        # Simulate a pre-default-albums account missing one album.
        self.db.conn.execute(
            "DELETE FROM albums WHERE owner_id=? AND kind='favorites'",
            (self.owner["id"],))
        self.db.conn.commit()
        self.db.create_user(
            first_name="RearmostP", last_name="לוי",
            public_key=b"o" * 32, tailscale_id="ts-owner")
        after = self.db.list_default_albums(self.owner["id"])
        self.assertEqual([a["kind"] for a in after], ["main", "favorites", "private"])
        self.assertEqual(after[0]["id"], before[0]["id"])

    def test_backfill_on_reopen_is_idempotent(self):
        # A veteran user with no default albums at all.
        self.db.conn.execute(
            "DELETE FROM albums WHERE owner_id=?", (self.owner["id"],))
        self.db.conn.commit()
        self.db.close()
        self.db = GalleryDB(self.path)
        first = self.db.list_default_albums(self.owner["id"])
        self.assertEqual([a["kind"] for a in first], ["main", "favorites", "private"])
        self.db.close()
        self.db = GalleryDB(self.path)
        self.assertEqual(self.db.list_default_albums(self.owner["id"]), first)

    def test_default_albums_cannot_gain_or_lose_members_in_db(self):
        for album in self.db.list_default_albums(self.owner["id"]):
            with self.assertRaises(DefaultAlbumError):
                self.db.add_member(album["id"], self.friend["id"],
                                   self.owner["id"], b"sealed")
            with self.assertRaises(DefaultAlbumError):
                self.db.remove_member(album["id"], self.owner["id"])
            with self.assertRaises(Denied):
                require(self.db, "gallery", self.owner["id"],
                        album["id"], "share")
            self.assertEqual(len(self.members(album["id"])), 1)

    def test_manual_default_or_trash_album_rejected_regular_shares(self):
        for kind in ("main", "favorites", "private", "trash"):
            with self.assertRaises(ValueError):
                self.db.create_album(self.owner["id"], kind=kind)
        album = self.db.create_album(self.owner["id"], kind="regular")
        self.db.add_member(album["id"], self.friend["id"],
                           self.owner["id"], b"sealed-for-friend")
        self.assertIsNotNone(
            self.db.membership(album["id"], self.friend["id"]))
        self.db.remove_member(album["id"], self.friend["id"])
        self.assertIsNone(self.db.membership(album["id"], self.friend["id"]))

    def test_http_default_albums(self):
        httpd = serve(Path(self.tmp.name) / "srv", port=0)
        port = httpd.server_address[1]
        thread = threading.Thread(target=httpd.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{port}"

        def call(method, path, body=None, headers=None):
            data = json.dumps(body).encode() if body is not None else None
            req = urllib.request.Request(base + path, data=data, method=method)
            for key, value in (headers or {}).items():
                req.add_header(key, value)
            try:
                with urllib.request.urlopen(req) as resp:
                    return resp.status, json.loads(resp.read() or b"{}")
            except urllib.error.HTTPError as exc:
                return exc.code, json.loads(exc.read() or b"{}")

        payload = {"tailscale_id": "ts-http", "first_name": "RearmostP",
                   "last_name": "לוי",
                   "public_key": b64(b"p" * 32)}
        try:
            code, out = call("POST", "/users", payload)
            self.assertEqual(code, 201)
            defaults = out["default_albums"]
            self.assertEqual([a["kind"] for a in defaults],
                             ["main", "favorites", "private"])
            for album in defaults:
                self.assertEqual(
                    set(album), {"id", "kind", "owner_id",
                                 "physical_dir_id", "created_at"})
                self.assertEqual(album["owner_id"], out["user"]["id"])
            code, out = call("POST", "/users", payload)
            self.assertEqual(code, 200)
            self.assertFalse(out["created"])
            self.assertEqual(out["default_albums"], defaults)

            auth = {"X-Tailscale-Id": "ts-http", "X-Client": "gallery"}
            ai_auth = {"X-Tailscale-Id": "ts-http", "X-Client": "ai"}
            # Manual creation of default/trash kinds is rejected.
            for kind in ("main", "favorites", "private", "trash"):
                code, out = call("POST", "/albums", {"kind": kind}, auth)
                self.assertEqual(code, 400, kind)
                self.assertIn("cannot be created manually", out["error"])
            # Gallery client sees the defaults; ai client never does.
            code, out = call("GET", "/albums", headers=auth)
            self.assertEqual(code, 200)
            self.assertEqual(sorted(a["kind"] for a in out["albums"]),
                             ["favorites", "main", "private"])
            code, out = call("POST", "/albums", {"kind": "ai"}, ai_auth)
            self.assertEqual(code, 201)
            code, out = call("GET", "/albums", headers=ai_auth)
            self.assertEqual([a["kind"] for a in out["albums"]], ["ai"])
            # No members on default albums, even for the owner.
            main_id, fav_id = defaults[0]["id"], defaults[1]["id"]
            owner_id = defaults[0]["owner_id"]
            code, out = call("POST", f"/albums/{main_id}/members",
                             {"user_id": "someone-else",
                              "wrapped_album_key": b64(b"sealed")}, auth)
            self.assertEqual(code, 403)
            self.assertIn("private to the owner", out["error"])
            code, out = call(
                "DELETE", f"/albums/{fav_id}/members/{owner_id}",
                headers=auth)
            self.assertEqual(code, 403)
            self.assertIn("private to the owner", out["error"])
            # A regular album is still shareable over HTTP.
            code, out = call("POST", "/users", {
                "tailscale_id": "ts-friend-http", "first_name": "אמא",
                "last_name": "לוי",
                "public_key": b64(b"q" * 32)})
            self.assertEqual(code, 201)
            friend_id = out["user"]["id"]
            code, out = call("POST", "/albums", {"kind": "regular"}, auth)
            self.assertEqual(code, 201)
            regular_id = out["album"]["id"]
            code, _ = call("POST", f"/albums/{regular_id}/members",
                           {"user_id": friend_id,
                            "wrapped_album_key": b64(b"sealed")}, auth)
            self.assertEqual(code, 201)
            code, _ = call(
                "DELETE", f"/albums/{regular_id}/members/{friend_id}",
                headers=auth)
            self.assertEqual(code, 200)
        finally:
            httpd.shutdown()

    def test_login_vault_and_recovery_password_update(self):
        httpd = serve(Path(self.tmp.name) / "srv-login", port=0)
        port = httpd.server_address[1]
        thread = threading.Thread(target=httpd.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{port}"

        def call(method, path, body=None, headers=None):
            data = json.dumps(body).encode() if body is not None else None
            req = urllib.request.Request(base + path, data=data, method=method)
            for k, v in (headers or {}).items():
                req.add_header(k, v)
            try:
                with urllib.request.urlopen(req) as resp:
                    return resp.status, json.loads(resp.read() or b"{}")
            except urllib.error.HTTPError as exc:
                return exc.code, json.loads(exc.read() or b"{}")

        master = b"m" * 32
        proof = hmac.new(master, b"gallery-vault-proof-v1",
                         hashlib.sha256).hexdigest()
        vault = {
            "password_wrap": {"wrapped": b64(b"pw-wrap" * 8),
                         "salt": b64(b"s" * 16),
                         "kdf_params": "{\"kdf\":\"pbkdf2-sha256\"}"},
            "recovery_wrap": {"wrapped": b64(b"rc-wrap" * 8),
                         "salt": b64(b"r" * 16), "kdf_params": None},
            "identity_wrapped": b64(b"id-wrap" * 8),
            "verifier_hash": hashlib.sha256(
                bytes.fromhex(proof)).hexdigest(),
        }
        try:
            code, out = call("POST", "/users", {
                "tailscale_id": "ts-login", "first_name": "RearmostP",
                "last_name": "לוי", "public_key": b64(b"z" * 32),
                "vault": vault})
            self.assertEqual(code, 201)
            login_id = out["user"]["id"]
            # Directory picker lists names, no contact details.
            code, out = call("GET", "/users")
            self.assertEqual(code, 200)
            self.assertEqual([u["first_name"] for u in out["users"]], ["RearmostP"])
            self.assertNotIn("email", out["users"][0])
            # Login by picked user_id and by exact name returns wraps.
            for selector in ({"user_id": login_id},
                             {"first_name": "RearmostP", "last_name": "לוי"}):
                code, out = call("POST", "/login", selector)
                self.assertEqual(code, 200)
                self.assertEqual(out["vault"]["password_wrap"]["wrapped"],
                                 vault["password_wrap"]["wrapped"])
                self.assertEqual(len(out["default_albums"]), 3)
                self.assertNotIn("email", out["user"])
            code, _ = call("POST", "/login",
                           {"first_name": "אין", "last_name": "כזה"})
            self.assertEqual(code, 404)
            code, out = call("POST", "/login",
                             {"identifier": "rearmostp@example.com"})
            self.assertEqual(code, 400)
            # Password / recovery key sent to the server are rejected.
            code, out = call("POST", "/login", {
                "identifier": "login@example.com", "password": "1234"})
            self.assertEqual(code, 400)
            # Recovery: wrong proof rejected, right proof replaces wrap.
            new_wrap = {"wrapped": b64(b"new-wrap" * 8),
                        "salt": b64(b"n" * 16), "kdf_params": None}
            code, _ = call("POST", "/vault/password", {
                "user_id": login_id, "proof": "00" * 32,
                "password_wrap": new_wrap})
            self.assertEqual(code, 403)
            code, _ = call("POST", "/vault/password", {
                "user_id": login_id, "proof": proof,
                "password_wrap": new_wrap})
            self.assertEqual(code, 200)
            code, out = call("POST", "/login", {"user_id": login_id})
            self.assertEqual(out["vault"]["password_wrap"]["wrapped"],
                             new_wrap["wrapped"])
            # Account without a vault: login says so, and a first
            # vault is NOT stored via /vault/complete -- with no
            # existing vault there is no proof to check, and in
            # local mode the caller may only hold a linked
            # X-Tailscale-Id (2026-12-26). First vaults arrive in
            # the signup request itself.
            code, out = call("POST", "/users", {
                "tailscale_id": "ts-novault", "first_name": "אמא",
                "last_name": "לוי",
                "public_key": b64(b"y" * 32)})
            self.assertEqual(code, 201)
            novault_id = out["user"]["id"]
            code, out = call("POST", "/login", {"user_id": novault_id})
            self.assertEqual(code, 409)
            self.assertEqual(out["error"], "no_vault")
            auth = {"X-Tailscale-Id": "ts-novault", "X-Client": "gallery"}
            code, _ = call("POST", "/vault/complete", {"vault": vault}, auth)
            self.assertEqual(code, 403)
            code, _ = call("POST", "/vault/complete",
                           {"vault": vault, "proof": proof}, auth)
            self.assertEqual(code, 403)
            code, out = call("POST", "/login", {"user_id": novault_id})
            self.assertEqual(code, 409)
        finally:
            httpd.shutdown()


class EncryptedAlbumTest(unittest.TestCase):
    """First encrypted album + private album (special passphrase).

    The server only ever sees opaque wraps/blobs; the phone-side
    crypto round-trip is exercised end-to-end separately. Here we
    prove: private exists per user, has no members, its wrap can be
    stored once by the owner, re-keying with files is refused, and
    encrypted blobs round-trip byte-for-byte without plaintext.
    """

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = GalleryDB(Path(self.tmp.name) / "gallery.db")
        self.owner, _ = self.db.create_user(
            first_name="RearmostP", last_name="לוי",
            public_key=b"o" * 32, tailscale_id="ts-owner")
        self.friend, _ = self.db.create_user(
            first_name="אמא", last_name="לוי",
            public_key=b"f" * 32, tailscale_id="ts-friend")
        defaults = {a["kind"]: a for a in
                    self.db.list_default_albums(self.owner["id"])}
        self.main, self.private = defaults["main"], defaults["private"]

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()

    def test_private_album_no_members_not_shareable(self):
        with self.assertRaises(DefaultAlbumError):
            self.db.add_member(self.private["id"], self.friend["id"],
                               self.owner["id"], b"sealed")
        with self.assertRaises(Denied):
            require(self.db, "gallery", self.owner["id"],
                    self.private["id"], "share")
        with self.assertRaises(Denied):
            require(self.db, "ai", self.owner["id"],
                    self.private["id"], "view")
        with self.assertRaises(Denied):
            require(self.db, "gallery", self.friend["id"],
                    self.private["id"], "view")

    def test_set_album_key_owner_only_and_rekey_guard(self):
        wrap = b"special-passphrase-wrap-opaque"
        self.db.set_album_key(self.private["id"], self.owner["id"], wrap,
                              encrypted_meta=b"enc-meta")
        member = self.db.membership(self.private["id"], self.owner["id"])
        self.assertEqual(member["wrapped_album_key"], wrap)
        self.assertEqual(self.db.get_album(self.private["id"])
                         ["encrypted_meta"], b"enc-meta")
        with self.assertRaises(DefaultAlbumError):
            self.db.set_album_key(self.private["id"], self.friend["id"],
                                  b"other")
        # Empty album may be re-keyed; with a file it may not.
        self.db.set_album_key(self.private["id"], self.owner["id"],
                              b"wrap-v2")
        record = self.db.create_file(
            self.private["id"], self.owner["id"], 10, "ab" * 32,
            b"wrapped-file-key", b"enc-file-meta")
        self.assertTrue(record["id"])
        with self.assertRaises(ConflictError):
            self.db.set_album_key(self.private["id"], self.owner["id"],
                                  b"wrap-v3")
        # Same wrap again is fine (idempotent retry).
        self.db.set_album_key(self.private["id"], self.owner["id"],
                              b"wrap-v2")

    def test_http_encrypted_album_roundtrip_opaque(self):
        httpd = serve(Path(self.tmp.name) / "srv", port=0)
        port = httpd.server_address[1]
        thread = threading.Thread(target=httpd.serve_forever, daemon=True)
        thread.start()
        base = f"http://127.0.0.1:{port}"

        def call(method, path, body=None, headers=None, raw=None):
            data = raw if raw is not None else (
                json.dumps(body).encode() if body is not None else None)
            req = urllib.request.Request(base + path, data=data,
                                         method=method)
            for key, value in (headers or {}).items():
                req.add_header(key, value)
            try:
                with urllib.request.urlopen(req) as resp:
                    payload = resp.read()
                    try:
                        return resp.status, json.loads(payload or b"{}")
                    except ValueError:
                        return resp.status, payload
            except urllib.error.HTTPError as exc:
                payload = exc.read()
                try:
                    return exc.code, json.loads(payload or b"{}")
                except ValueError:
                    return exc.code, payload

        try:
            code, out = call("POST", "/users", {
                "tailscale_id": "ts-enc", "first_name": "RearmostP",
                "last_name": "לוי", "public_key": b64(b"e" * 32)})
            self.assertEqual(code, 201)
            defaults = {a["kind"]: a for a in out["default_albums"]}
            self.assertIn("private", defaults)
            auth = {"X-Tailscale-Id": "ts-enc", "X-Client": "gallery"}
            ai = {"X-Tailscale-Id": "ts-enc", "X-Client": "ai"}
            private_id = defaults["private"]["id"]
            # ai client cannot set keys or see the private album.
            code, _ = call("PUT", f"/albums/{private_id}/key",
                           {"wrapped_album_key": b64(b"w")}, ai)
            self.assertEqual(code, 403)
            code, out = call("GET", "/albums", headers=ai)
            self.assertNotIn("private",
                             [a["kind"] for a in out["albums"]])
            # Owner stores the special-passphrase wrap.
            code, _ = call("PUT", f"/albums/{private_id}/key",
                           {"wrapped_album_key": b64(b"pv-wrap"),
                            "encrypted_meta": b64(b"enc-name")}, auth)
            self.assertEqual(code, 200)
            code, out = call("GET", "/albums", headers=auth)
            priv = [a for a in out["albums"]
                    if a["kind"] == "private"][0]
            self.assertEqual(base64.b64decode(priv["wrapped_album_key"]),
                             b"pv-wrap")
            # Encrypted file: row + blobs round-trip, no plaintext.
            cipher = bytes(range(256)) * 8
            digest = hashlib.sha256(cipher).hexdigest()
            code, out = call("POST", f"/albums/{private_id}/files", {
                "size_encrypted": len(cipher), "sha256": digest,
                "wrapped_file_key": b64(b"wrapped-fk"),
                "encrypted_meta": b64(b"enc-meta")}, auth)
            self.assertEqual(code, 201)
            file_id = out["file"]["id"]
            thumb = b"enc-thumb"
            code, _ = call("PUT", f"/files/{file_id}/blob/thumb200",
                           headers={**auth, "X-Sha256":
                                    hashlib.sha256(thumb).hexdigest()},
                           raw=thumb)
            self.assertEqual(code, 201)
            code, _ = call("PUT", f"/files/{file_id}/blob/original",
                           headers={**auth, "X-Sha256": digest},
                           raw=cipher)
            self.assertEqual(code, 201)
            code, payload = call("GET",
                                 f"/files/{file_id}/blob/original",
                                 headers=auth)
            self.assertEqual(code, 200)
            self.assertEqual(payload, cipher)
            code, out = call("GET", f"/albums/{private_id}/files",
                             headers=auth)
            self.assertEqual(len(out["files"]), 1)
            self.assertEqual(
                base64.b64decode(out["files"][0]["wrapped_file_key"]),
                b"wrapped-fk")
        finally:
            httpd.shutdown()


class TrashAndAlbumManageTest(unittest.TestCase):
    def test_trash_excludes_private_and_restore_permanent_meta_members(self):
        import threading
        from gallery_refactor.server import serve
        with tempfile.TemporaryDirectory() as tmp:
            httpd = serve(tmp, port=0)
            port = httpd.server_address[1]
            threading.Thread(target=httpd.serve_forever, daemon=True).start()
            base = f"http://127.0.0.1:{port}"
            def call(method, path, body=None, headers=None, raw=None):
                data = raw if raw is not None else (
                    json.dumps(body).encode() if body is not None else None)
                req = urllib.request.Request(base + path, data=data, method=method)
                for k, v in (headers or {}).items():
                    req.add_header(k, v)
                try:
                    with urllib.request.urlopen(req) as resp:
                        payload = resp.read()
                        try: return resp.status, json.loads(payload or b"{}")
                        except ValueError: return resp.status, payload
                except urllib.error.HTTPError as exc:
                    payload = exc.read()
                    try: return exc.code, json.loads(payload or b"{}")
                    except ValueError: return exc.code, payload
            try:
                code, out = call("POST", "/users", {
                    "tailscale_id": "ts-trash", "first_name": "RearmostP",
                    "last_name": "לוי", "public_key": b64(b"t" * 32)})
                self.assertEqual(code, 201)
                defaults = {a["kind"]: a for a in out["default_albums"]}
                auth = {"X-Tailscale-Id": "ts-trash", "X-Client": "gallery"}
                ids = {}
                for kind in ("main", "private"):
                    aid = defaults[kind]["id"]
                    cipher = (kind.encode() * 32)
                    digest = hashlib.sha256(cipher).hexdigest()
                    code, out = call("POST", f"/albums/{aid}/files", {
                        "size_encrypted": len(cipher), "sha256": digest,
                        "wrapped_file_key": b64(b"wfk"),
                        "encrypted_meta": b64(b"meta")}, auth)
                    self.assertEqual(code, 201)
                    fid = out["file"]["id"]; ids[kind] = fid
                    code, _ = call("PUT", f"/files/{fid}/blob/original",
                                   headers={**auth, "X-Sha256": digest}, raw=cipher)
                    self.assertEqual(code, 201)
                    code, _ = call("DELETE", f"/files/{fid}", headers=auth)
                    self.assertEqual(code, 200)
                code, out = call("GET", "/trash", headers=auth)
                self.assertEqual([f["id"] for f in out["files"]], [ids["main"]])
                code, out = call("GET", "/trash?include_private=1", headers=auth)
                self.assertEqual({f["id"] for f in out["files"]},
                                 {ids["main"], ids["private"]})
                code, _ = call("POST", f"/files/{ids['main']}/restore", {}, auth)
                self.assertEqual(code, 200)
                code, out = call("GET", "/trash", headers=auth)
                self.assertEqual(out["files"], [])
                code, _ = call("DELETE", f"/files/{ids['private']}/permanent",
                               headers=auth)
                self.assertEqual(code, 200)
                code, out = call("GET", "/trash?include_private=1", headers=auth)
                self.assertEqual(out["files"], [])
                main_id = defaults["main"]["id"]
                code, _ = call("PUT", f"/albums/{main_id}/meta",
                               {"encrypted_meta": b64(b"new-meta")}, auth)
                self.assertEqual(code, 200)
                # GET must never mutate: the meta route is PUT-only.
                code, _ = call("GET", f"/albums/{main_id}/meta",
                               headers=auth)
                self.assertEqual(code, 404)
                code, out = call("GET", f"/albums/{main_id}/members", headers=auth)
                self.assertEqual(code, 200)
                self.assertEqual(len(out["members"]), 1)
                code, out = call("GET", "/albums", headers=auth)
                main = [a for a in out["albums"] if a["kind"] == "main"][0]
                self.assertEqual(main["file_count"], 1)
                self.assertEqual(main["is_shared"], 0)
            finally:
                httpd.shutdown()


class SpeedStageTest(unittest.TestCase):
    """CAS blobs, move/copy/trash bulk, idempotent upload (2026-12-24)."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.httpd = serve(self.tmp.name, port=0)
        port = self.httpd.server_address[1]
        threading.Thread(target=self.httpd.serve_forever,
                         daemon=True).start()
        self.base = f"http://127.0.0.1:{port}"
        code, out = self.call("POST", "/users", {
            "tailscale_id": "ts-speed", "first_name": "RearmostP",
            "last_name": "לוי", "public_key": b64(b"s" * 32)})
        self.assertEqual(code, 201)
        self.auth = {"X-Tailscale-Id": "ts-speed", "X-Client": "gallery"}
        self.album_a = self.make_album()
        self.album_b = self.make_album()

    def tearDown(self):
        self.httpd.shutdown()
        self.tmp.cleanup()

    def call(self, method, path, body=None, headers=None, raw=None):
        data = raw if raw is not None else (
            json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(self.base + path, data=data,
                                     method=method)
        for k, v in (headers or {}).items():
            req.add_header(k, v)
        try:
            with urllib.request.urlopen(req) as resp:
                payload = resp.read()
                try:
                    return resp.status, json.loads(payload or b"{}")
                except ValueError:
                    return resp.status, payload
        except urllib.error.HTTPError as exc:
            payload = exc.read()
            try:
                return exc.code, json.loads(payload or b"{}")
            except ValueError:
                return exc.code, payload

    def make_album(self, auth=None):
        code, out = self.call(
            "POST", "/albums",
            {"kind": "regular", "wrapped_album_key": b64(b"album-wrap")},
            auth or self.auth)
        self.assertEqual(code, 201)
        return out["album"]["id"]

    def upload(self, album_id, cipher, meta=b"enc-meta", cuid=None):
        digest = hashlib.sha256(cipher).hexdigest()
        body = {"size_encrypted": len(cipher), "sha256": digest,
                "wrapped_file_key": b64(b"wfk-" + cipher[:4]),
                "encrypted_meta": b64(meta)}
        if cuid:
            body["client_upload_id"] = cuid
        code, out = self.call("POST", f"/albums/{album_id}/files",
                              body, self.auth)
        self.assertIn(code, (200, 201))
        fid = out["file"]["id"]
        if code == 201:
            # App uploads thumb200 first; a file is listed only once
            # its small thumbnail exists.
            thumb = b"thumb-" + cipher[:8]
            code, out = self.call(
                "PUT", f"/files/{fid}/blob/thumb200",
                headers={**self.auth,
                         "X-Sha256": hashlib.sha256(thumb).hexdigest()},
                raw=thumb)
            self.assertEqual(code, 201)
            code, out = self.call(
                "PUT", f"/files/{fid}/blob/original",
                headers={**self.auth, "X-Sha256": digest}, raw=cipher)
            self.assertEqual(code, 201)
        return fid, digest

    def blob_rows(self):
        conn = sqlite3.connect(Path(self.tmp.name) / "gallery.db")
        conn.row_factory = sqlite3.Row
        rows = [dict(r) for r in conn.execute("SELECT * FROM blobs")]
        conn.close()
        return rows

    def physical_blobs(self):
        root = Path(self.tmp.name) / "blobs"
        return sorted(p for p in root.rglob("*.enc") if p.is_file()) \
            if root.exists() else []

    def test_cas_dedup_path_and_cache_headers(self):
        cipher = b"same-ciphertext" * 64
        fid1, digest = self.upload(self.album_a, cipher)
        before = self.physical_blobs()
        # original + thumb200
        self.assertEqual(len(before), 2)
        stat_before = before[0].stat()
        fid2, _ = self.upload(self.album_b, cipher)
        # Same content: one physical blob, not rewritten, CAS path.
        # mtime IS refreshed on dedup: it restarts the orphan
        # sweep's grace window for a re-referenced old file.
        after = self.physical_blobs()
        self.assertEqual(after, before)
        self.assertEqual(after[0].stat().st_ino, stat_before.st_ino)
        self.assertGreaterEqual(after[0].stat().st_mtime_ns,
                                stat_before.st_mtime_ns)
        rel = cas_relative_path(digest)
        self.assertEqual(
            rel, f"blobs/{digest[:2]}/{digest[2:4]}/{digest}.enc")
        self.assertTrue(is_cas_path(rel, digest))
        self.assertIn(rel,
                      {r["relative_path"] for r in self.blob_rows()})
        # ETag + immutable cache, and If-None-Match -> 304.
        req = urllib.request.Request(
            self.base + f"/files/{fid1}/blob/original")
        for k, v in self.auth.items():
            req.add_header(k, v)
        with urllib.request.urlopen(req) as resp:
            self.assertEqual(resp.read(), cipher)
            self.assertEqual(resp.headers["ETag"], f'"{digest}"')
            self.assertEqual(resp.headers["Cache-Control"],
                             "private, max-age=31536000, immutable")
        req.add_header("If-None-Match", f'"{digest}"')
        try:
            urllib.request.urlopen(req)
            self.fail("expected 304")
        except urllib.error.HTTPError as exc:
            self.assertEqual(exc.code, 304)

    def test_cas_migration_old_layout_and_old_schema(self):
        with tempfile.TemporaryDirectory() as tmp:
            # Old-schema database: files without client_upload_id,
            # blobs.relative_path UNIQUE.
            conn = sqlite3.connect(Path(tmp) / "gallery.db")
            conn.executescript("""
            CREATE TABLE users (id TEXT PRIMARY KEY, first_name TEXT,
                last_name TEXT, tailscale_id TEXT UNIQUE,
                public_key BLOB, fingerprint TEXT,
                created_at TEXT DEFAULT 'now');
            CREATE TABLE albums (id TEXT PRIMARY KEY, owner_id TEXT,
                kind TEXT DEFAULT 'regular'
                CHECK (kind IN ('regular','ai','main','favorites',
                                'private','trash')),
                physical_dir_id TEXT UNIQUE, encrypted_meta BLOB,
                created_at TEXT DEFAULT 'now');
            CREATE TABLE files (id TEXT PRIMARY KEY, album_id TEXT,
                physical_blob_id TEXT UNIQUE, size_encrypted INTEGER,
                sha256 TEXT, encrypted_meta BLOB,
                wrapped_file_key BLOB, uploaded_by TEXT,
                created_at TEXT DEFAULT 'now', deleted_at TEXT);
            CREATE TABLE blobs (id TEXT PRIMARY KEY, file_id TEXT,
                kind TEXT, relative_path TEXT NOT NULL UNIQUE,
                size INTEGER, sha256 TEXT, UNIQUE (file_id, kind));
            INSERT INTO users VALUES ('u1','a','b','ts-old',x'01','fp','now');
            INSERT INTO albums VALUES ('alb1','u1','regular','pd1',NULL,'now');
            """)
            cipher = b"old-cipher" * 32
            digest = hashlib.sha256(cipher).hexdigest()
            for fid in ("file1", "file2"):
                conn.execute(
                    "INSERT INTO files VALUES (?,?,?,?,?,?,?,?,?,NULL)",
                    (fid, "alb1", "pb-" + fid, len(cipher), digest,
                     b"meta", b"wfk", "u1", "now"))
                old_rel = f"blobs/alb1/{fid}.enc"
                conn.execute(
                    "INSERT INTO blobs VALUES (?,?,?,?,?,?)",
                    ("blob-" + fid, fid, "original", old_rel,
                     len(cipher), digest))
                path = Path(tmp) / old_rel
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(cipher)
            # A row whose file is missing on disk: skipped, not lost.
            conn.execute(
                "INSERT INTO files VALUES (?,?,?,?,?,?,?,?,?,NULL)",
                ("file3", "alb1", "pb-file3", 3, "a" * 64, b"meta",
                 b"wfk", "u1", "now"))
            conn.execute(
                "INSERT INTO blobs VALUES (?,?,?,?,?,?)",
                ("blob-file3", "file3", "original",
                 "blobs/alb1/file3.enc", 3, "a" * 64))
            conn.commit(); conn.close()

            db = GalleryDB(Path(tmp) / "gallery.db")
            try:
                # Schema migration: column added, rows preserved,
                # shared relative_path now allowed.
                cols = {r[1] for r in
                        db.conn.execute("PRAGMA table_info(files)")}
                self.assertIn("client_upload_id", cols)
                self.assertEqual(len(db.list_all_blobs()), 3)
                store = BlobStore(tmp)
                stats = migrate_to_cas(db, store)
                self.assertEqual(stats["migrated"], 2)
                self.assertEqual(stats["missing"], 1)
                self.assertEqual(stats["old_deleted"], 2)
                rows = {r["file_id"]: r for r in db.list_all_blobs()}
                self.assertEqual(rows["file1"]["relative_path"],
                                 cas_relative_path(digest))
                self.assertEqual(rows["file2"]["relative_path"],
                                 cas_relative_path(digest))
                # Missing file's row untouched.
                self.assertEqual(rows["file3"]["relative_path"],
                                 "blobs/alb1/file3.enc")
                physical = [p for p in (Path(tmp) / "blobs").rglob("*.enc")]
                self.assertEqual(len(physical), 1)
                self.assertEqual(store.get(cas_relative_path(digest)),
                                 cipher)
                # Idempotent second run.
                stats = migrate_to_cas(db, store)
                self.assertEqual(stats["migrated"], 0)
                self.assertEqual(stats["already_cas"], 2)
                self.assertEqual(stats["missing"], 1)
            finally:
                db.close()

    def test_move_without_blob_change_and_permissions(self):
        fid1, _ = self.upload(self.album_a, b"move-one" * 32)
        fid2, _ = self.upload(self.album_a, b"move-two" * 32)
        paths_before = {r["relative_path"] for r in self.blob_rows()}
        physical_before = self.physical_blobs()
        # AI client is rejected even for the owner.
        code, _ = self.call("POST", "/files/move", {
            "target_album_id": self.album_b,
            "items": [{"file_id": fid1,
                       "wrapped_file_key": b64(b"new-wrap")}]},
            {**self.auth, "X-Client": "ai"})
        self.assertEqual(code, 403)
        # No upload permission on someone else's album.
        code, _ = self.call("POST", "/users", {
            "tailscale_id": "ts-other", "first_name": "אחר",
            "last_name": "לוי", "public_key": b64(b"o" * 32)})
        self.assertEqual(code, 201)
        other_album = self.make_album(
            {"X-Tailscale-Id": "ts-other", "X-Client": "gallery"})
        code, _ = self.call("POST", "/files/move", {
            "target_album_id": other_album,
            "items": [{"file_id": fid1,
                       "wrapped_file_key": b64(b"new-wrap")}]}, self.auth)
        self.assertEqual(code, 403)
        # Happy path: both move, wrapped keys replaced, blobs untouched.
        code, out = self.call("POST", "/files/move", {
            "target_album_id": self.album_b,
            "items": [{"file_id": fid1,
                       "wrapped_file_key": b64(b"wrap-b1")},
                      {"file_id": fid2,
                       "wrapped_file_key": b64(b"wrap-b2")}]}, self.auth)
        self.assertEqual((code, out), (200, {"ok": True, "moved": 2}))
        code, out = self.call("GET", f"/albums/{self.album_a}/files",
                              headers=self.auth)
        self.assertEqual(out["files"], [])
        code, out = self.call("GET", f"/albums/{self.album_b}/files",
                              headers=self.auth)
        wraps = {f["id"]: f["wrapped_file_key"] for f in out["files"]}
        self.assertEqual(wraps, {fid1: b64(b"wrap-b1"),
                                 fid2: b64(b"wrap-b2")})
        self.assertEqual({r["relative_path"] for r in self.blob_rows()},
                         paths_before)
        self.assertEqual(self.physical_blobs(), physical_before)
        # A trashed file rejects the whole move (atomic).
        fid3, _ = self.upload(self.album_b, b"move-three" * 32)
        code, _ = self.call("DELETE", f"/files/{fid3}", headers=self.auth)
        self.assertEqual(code, 200)
        code, _ = self.call("POST", "/files/move", {
            "target_album_id": self.album_a,
            "items": [{"file_id": fid1,
                       "wrapped_file_key": b64(b"wrap-a1")},
                      {"file_id": fid3,
                       "wrapped_file_key": b64(b"wrap-a3")}]}, self.auth)
        self.assertEqual(code, 409)
        code, out = self.call("GET", f"/albums/{self.album_a}/files",
                              headers=self.auth)
        self.assertEqual(out["files"], [])

    def test_copy_shares_blob_and_delete_keeps_physical(self):
        cipher = b"copy-me" * 32
        fid, digest = self.upload(self.album_a, cipher, meta=b"src-meta")
        physical_before = self.physical_blobs()
        code, out = self.call("POST", "/files/copy", {
            "target_album_id": self.album_b,
            "items": [{"file_id": fid,
                       "wrapped_file_key": b64(b"wrap-copy"),
                       "encrypted_meta": b64(b"copy-meta")}]}, self.auth)
        self.assertEqual(code, 200)
        self.assertTrue(out["ok"])
        copy = out["files"][0]
        self.assertNotEqual(copy["id"], fid)
        self.assertEqual(copy["album_id"], self.album_b)
        self.assertEqual(copy["sha256"], digest)
        self.assertEqual(copy["size_encrypted"], len(cipher))
        self.assertEqual(copy["encrypted_meta"], b64(b"copy-meta"))
        self.assertEqual(copy["wrapped_file_key"], b64(b"wrap-copy"))
        # Shared physical blob: same path, no new file on disk.
        self.assertEqual(self.physical_blobs(), physical_before)
        rows = self.blob_rows()
        # original + thumb200, each shared by source and copy
        self.assertEqual(len(rows), 4)
        self.assertEqual(len({r["relative_path"] for r in rows}), 2)
        # Copy without meta keeps the source meta.
        code, out = self.call("POST", "/files/copy", {
            "target_album_id": self.album_b,
            "items": [{"file_id": fid,
                       "wrapped_file_key": b64(b"wrap-copy2")}]},
            self.auth)
        self.assertEqual(code, 200)
        copy2 = out["files"][0]
        self.assertEqual(copy2["encrypted_meta"], b64(b"src-meta"))
        # Permanently deleting the source must not delete the blob
        # the copies still use.
        code, _ = self.call("DELETE", f"/files/{fid}/permanent",
                            headers=self.auth)
        self.assertEqual(code, 200)
        self.assertEqual(self.physical_blobs(), physical_before)
        code, data = self.call(
            "GET", f"/files/{copy['id']}/blob/original",
            headers=self.auth)
        self.assertEqual((code, data), (200, cipher))
        # Deleting the last copies removes the physical blob.
        for cid in (copy["id"], copy2["id"]):
            code, _ = self.call("DELETE", f"/files/{cid}/permanent",
                                headers=self.auth)
            self.assertEqual(code, 200)
        self.assertEqual(self.physical_blobs(), [])
        # AI client cannot copy.
        fid2, _ = self.upload(self.album_a, b"copy-ai" * 32)
        code, _ = self.call("POST", "/files/copy", {
            "target_album_id": self.album_b,
            "items": [{"file_id": fid2,
                       "wrapped_file_key": b64(b"w")}]},
            {**self.auth, "X-Client": "ai"})
        self.assertEqual(code, 403)

    def test_trash_bulk(self):
        fids = [self.upload(self.album_a, f"trash-{i}".encode() * 32)[0]
                for i in range(3)]
        code, _ = self.call("POST", "/files/trash",
                            {"file_ids": fids[:2]},
                            {**self.auth, "X-Client": "ai"})
        self.assertEqual(code, 403)
        code, out = self.call("POST", "/files/trash",
                              {"file_ids": fids[:2]}, self.auth)
        self.assertEqual((code, out), (200, {"ok": True, "trashed": 2}))
        code, out = self.call("GET", f"/albums/{self.album_a}/files",
                              headers=self.auth)
        self.assertEqual([f["id"] for f in out["files"]], [fids[2]])
        # Already trashed: not counted again.
        code, out = self.call("POST", "/files/trash",
                              {"file_ids": fids[:2]}, self.auth)
        self.assertEqual(out, {"ok": True, "trashed": 0})
        code, _ = self.call("POST", "/files/trash",
                            {"file_ids": ["no-such-file"]}, self.auth)
        self.assertEqual(code, 404)

    def test_delete_album_empty_owner_only(self):
        # Undo of a ZIP upload: album it created is deleted once its
        # photos are gone; an album with photos is kept (409).
        fid, _ = self.upload(self.album_a, b"undo-me" * 32,
                             cuid="zip-undo-1")
        code, _ = self.call("DELETE", f"/albums/{self.album_a}",
                            headers=self.auth)
        self.assertEqual(code, 409)
        # A trashed file still blocks: its blob must not be orphaned.
        code, _ = self.call("DELETE", f"/files/{fid}", headers=self.auth)
        self.assertEqual(code, 200)
        code, _ = self.call("DELETE", f"/albums/{self.album_a}",
                            headers=self.auth)
        self.assertEqual(code, 409)
        code, _ = self.call("DELETE", f"/files/{fid}/permanent",
                            headers=self.auth)
        self.assertEqual(code, 200)
        # AI client and another user cannot delete it.
        code, _ = self.call(
            "DELETE", f"/albums/{self.album_a}",
            headers={**self.auth, "X-Client": "ai"})
        self.assertEqual(code, 403)
        code, out = self.call("POST", "/users", {
            "tailscale_id": "ts-other", "first_name": "אחר",
            "last_name": "לוי", "public_key": b64(b"o" * 32)})
        self.assertEqual(code, 201)
        code, _ = self.call(
            "DELETE", f"/albums/{self.album_a}",
            headers={"X-Tailscale-Id": "ts-other",
                     "X-Client": "gallery"})
        self.assertEqual(code, 403)
        code, out = self.call("DELETE", f"/albums/{self.album_a}",
                              headers=self.auth)
        self.assertEqual((code, out), (200, {"ok": True}))
        code, out = self.call("GET", "/albums", headers=self.auth)
        self.assertNotIn(self.album_a, [a["id"] for a in out["albums"]])
        # Default albums are never deleted.
        main = [a for a in out["albums"] if a["kind"] == "main"][0]
        code, _ = self.call("DELETE", f"/albums/{main['id']}",
                            headers=self.auth)
        self.assertEqual(code, 403)

    def test_client_upload_id_idempotent(self):
        cipher = b"idempotent" * 32
        fid1, digest = self.upload(self.album_a, cipher, cuid="upload-1")
        code, out = self.call("POST", f"/albums/{self.album_a}/files", {
            "size_encrypted": len(cipher), "sha256": digest,
            "wrapped_file_key": b64(b"wfk"),
            "client_upload_id": "upload-1"}, self.auth)
        self.assertEqual(code, 200)
        self.assertEqual(out["file"]["id"], fid1)
        # Retry learns which blobs already landed, to skip re-sending.
        self.assertEqual(sorted(out["blob_kinds"]),
                         ["original", "thumb200"])
        code, out = self.call("GET", f"/albums/{self.album_a}/files",
                              headers=self.auth)
        self.assertEqual(len(out["files"]), 1)
        self.assertEqual(out["files"][0]["client_upload_id"], "upload-1")
        # Same client_upload_id in another album is a different file.
        fid3, _ = self.upload(self.album_b, cipher, cuid="upload-1")
        self.assertNotEqual(fid3, fid1)
        # Without client_upload_id, retries still duplicate (old way).
        fid4, _ = self.upload(self.album_a, cipher)
        fid5, _ = self.upload(self.album_a, cipher)
        self.assertNotEqual(fid4, fid5)


class AccountSessionTest(unittest.TestCase):
    """Identity = gallery account (2026-12-24). Production mode
    ("account"): the shared family auth key only opens the network;
    two people arriving through it are two gallery users, each
    signing in with their own name+password (vault proof -> session
    token). No Tailscale account decides anything."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.httpd = serve(Path(self.tmp.name) / "srv-account", port=0,
                           identity="account")
        self.port = self.httpd.server_address[1]
        self.thread = threading.Thread(
            target=self.httpd.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.port}"

    def tearDown(self):
        self.httpd.shutdown()
        self.tmp.cleanup()

    def call(self, method, path, body=None, headers=None, raw=None):
        data = raw if raw is not None else (
            json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(self.base + path, data=data,
                                     method=method)
        for key, value in (headers or {}).items():
            req.add_header(key, value)
        try:
            with urllib.request.urlopen(req) as resp:
                payload = resp.read()
                try:
                    return resp.status, json.loads(payload or b"{}")
                except ValueError:
                    return resp.status, payload
        except urllib.error.HTTPError as exc:
            payload = exc.read()
            try:
                return exc.code, json.loads(payload or b"{}")
            except ValueError:
                return exc.code, payload

    @staticmethod
    def vault_for(master: bytes) -> tuple[dict, str]:
        proof = hmac.new(master, b"gallery-vault-proof-v1",
                         hashlib.sha256).hexdigest()
        vault = {
            "password_wrap": {"wrapped": b64(b"pw-wrap" * 8),
                              "salt": b64(b"s" * 16),
                              "kdf_params": None},
            "recovery_wrap": {"wrapped": b64(b"rc-wrap" * 8),
                              "salt": b64(b"r" * 16),
                              "kdf_params": None},
            "identity_wrapped": b64(b"id-wrap" * 8),
            "verifier_hash": hashlib.sha256(
                bytes.fromhex(proof)).hexdigest(),
        }
        return vault, proof

    def signup(self, first, key_byte, master):
        vault, proof = self.vault_for(master)
        code, out = self.call("POST", "/users", {
            "first_name": first, "last_name": "לוי",
            "public_key": b64(key_byte * 32), "vault": vault},
            {"X-Client": "gallery"})
        self.assertEqual(code, 201, out)
        return out, proof

    def test_two_users_same_network_are_isolated(self):
        # Both sign up from the same connection identity (the shared
        # auth key): the second signup must not collide with the
        # first, and each session sees only its own albums.
        rearmostp, rearmostp_proof = self.signup("RearmostP", b"d", b"1" * 32)
        mom, mom_proof = self.signup("אמא", b"m", b"2" * 32)
        self.assertNotEqual(rearmostp["user"]["id"], mom["user"]["id"])
        self.assertIsNone(rearmostp["user"]["tailscale_id"])
        self.assertIsNone(mom["user"]["tailscale_id"])
        rearmostp_auth = {"X-Client": "gallery",
                      "Authorization": "Bearer " + rearmostp["session_token"]}
        mom_auth = {"X-Client": "gallery",
                    "Authorization": "Bearer " + mom["session_token"]}
        code, out = self.call("GET", "/me", headers=rearmostp_auth)
        self.assertEqual(out["user"]["first_name"], "RearmostP")
        code, out = self.call("GET", "/albums", headers=mom_auth)
        self.assertEqual(
            sorted(a["kind"] for a in out["albums"]),
            ["favorites", "main", "private"])
        self.assertTrue(all(a["owner_id"] == mom["user"]["id"]
                            for a in out["albums"]))
        # Mom cannot read RearmostP's private album files, nor upload
        # into his main album, with her own valid session.
        rearmostp_private = [a for a in rearmostp["default_albums"]
                         if a["kind"] == "private"][0]["id"]
        rearmostp_main = [a for a in rearmostp["default_albums"]
                      if a["kind"] == "main"][0]["id"]
        code, _ = self.call("GET", f"/albums/{rearmostp_private}/files",
                            headers=mom_auth)
        self.assertEqual(code, 403)
        code, _ = self.call("POST", f"/albums/{rearmostp_main}/files", {
            "size_encrypted": 3, "sha256": "0" * 64,
            "wrapped_file_key": b64(b"w")}, mom_auth)
        self.assertEqual(code, 403)
        # Sign-in again by proof issues a fresh working token.
        code, out = self.call("POST", "/session", {
            "user_id": mom["user"]["id"], "proof": mom_proof},
            {"X-Client": "gallery"})
        self.assertEqual(code, 200)
        code, out = self.call("GET", "/me", headers={
            "X-Client": "gallery",
            "Authorization": "Bearer " + out["session_token"]})
        self.assertEqual(out["user"]["first_name"], "אמא")

    def test_no_token_wrong_proof_and_scope(self):
        rearmostp, proof = self.signup("RearmostP", b"d", b"1" * 32)
        uid = rearmostp["user"]["id"]
        # No token: the network alone is not an identity.
        code, _ = self.call("GET", "/albums",
                            headers={"X-Client": "gallery"})
        self.assertEqual(code, 403)
        # A Tailscale header is not an identity in account mode.
        code, _ = self.call("GET", "/albums", headers={
            "X-Client": "gallery", "X-Tailscale-Id": "whoever"})
        self.assertEqual(code, 403)
        # Wrong proof / someone else's proof: no session.
        code, _ = self.call("POST", "/session", {
            "user_id": uid, "proof": "00" * 32}, {"X-Client": "gallery"})
        self.assertEqual(code, 403)
        # Token is bound to its client kind.
        token = rearmostp["session_token"]
        code, _ = self.call("GET", "/albums", headers={
            "X-Client": "ai", "Authorization": "Bearer " + token})
        self.assertEqual(code, 403)
        # An ai session never sees main/favorites/private.
        code, out = self.call("POST", "/session", {
            "user_id": uid, "proof": proof}, {"X-Client": "ai"})
        self.assertEqual(code, 200)
        ai_auth = {"X-Client": "ai",
                   "Authorization": "Bearer " + out["session_token"]}
        code, out = self.call("GET", "/albums", headers=ai_auth)
        self.assertEqual(out["albums"], [])
        code, out = self.call("POST", "/albums", {"kind": "regular"},
                              ai_auth)
        self.assertEqual(code, 201)
        code, out = self.call("GET", "/albums", headers=ai_auth)
        self.assertEqual([a["kind"] for a in out["albums"]], ["regular"])
        code, _ = self.call("GET", "/trash", headers=ai_auth)
        self.assertEqual(code, 403)

    def test_signout_and_password_change_revoke(self):
        rearmostp, proof = self.signup("RearmostP", b"d", b"1" * 32)
        uid = rearmostp["user"]["id"]
        auth = {"X-Client": "gallery",
                "Authorization": "Bearer " + rearmostp["session_token"]}
        code, _ = self.call("DELETE", "/session", headers=auth)
        self.assertEqual(code, 200)
        code, _ = self.call("GET", "/albums", headers=auth)
        self.assertEqual(code, 403)
        # Fresh session, then a password change kills it too.
        code, out = self.call("POST", "/session", {
            "user_id": uid, "proof": proof}, {"X-Client": "gallery"})
        auth = {"X-Client": "gallery",
                "Authorization": "Bearer " + out["session_token"]}
        code, _ = self.call("GET", "/albums", headers=auth)
        self.assertEqual(code, 200)
        code, _ = self.call("POST", "/vault/password", {
            "user_id": uid, "proof": proof,
            "password_wrap": {"wrapped": b64(b"new-wrap" * 8),
                              "salt": b64(b"n" * 16),
                              "kdf_params": None}},
            {"X-Client": "gallery"})
        self.assertEqual(code, 200)
        code, _ = self.call("GET", "/albums", headers=auth)
        self.assertEqual(code, 403)

    def test_expired_session_is_rejected(self):
        rearmostp, _ = self.signup("RearmostP", b"d", b"1" * 32)
        db = GalleryDB(Path(self.tmp.name) / "srv-account" / "gallery.db")
        try:
            with db.conn:
                db.conn.execute(
                    "UPDATE sessions SET expires_at="
                    "strftime('%Y-%m-%dT%H:%M:%fZ','now','-1 day')")
        finally:
            db.close()
        code, _ = self.call("GET", "/albums", headers={
            "X-Client": "gallery",
            "Authorization": "Bearer " + rearmostp["session_token"]})
        self.assertEqual(code, 403)


class SharingTest(unittest.TestCase):
    """Regular-album sharing (2026-12-24): members, view/upload/
    download permissions, owner-only delete, sealed album key,
    rotation on removal. Default and ai albums never share."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.httpd = serve(Path(self.tmp.name) / "srv", port=0)
        threading.Thread(target=self.httpd.serve_forever,
                         daemon=True).start()
        self.base = f"http://127.0.0.1:{self.httpd.server_address[1]}"
        self.owner = self.signup("ts-share-owner", "RearmostP", b"o")
        self.friend = self.signup("ts-share-friend", "אמא", b"f")
        self.other = self.signup("ts-share-other", "אבא", b"g")
        self.auth = {"X-Tailscale-Id": "ts-share-owner",
                     "X-Client": "gallery"}
        self.fauth = {"X-Tailscale-Id": "ts-share-friend",
                      "X-Client": "gallery"}

    def tearDown(self):
        self.httpd.shutdown()
        self.tmp.cleanup()

    def signup(self, ts, first, byte):
        code, out = self.call("POST", "/users", {
            "tailscale_id": ts, "first_name": first,
            "last_name": "לוי", "public_key": b64(byte * 32)})
        self.assertEqual(code, 201)
        return out["user"]

    def call(self, method, path, body=None, headers=None, raw=None):
        data = raw if raw is not None else (
            json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(self.base + path, data=data,
                                     method=method)
        for k, v in (headers or {}).items():
            req.add_header(k, v)
        try:
            with urllib.request.urlopen(req) as resp:
                payload = resp.read()
                try:
                    return resp.status, json.loads(payload or b"{}")
                except ValueError:
                    return resp.status, payload
        except urllib.error.HTTPError as exc:
            payload = exc.read()
            try:
                return exc.code, json.loads(payload or b"{}")
            except ValueError:
                return exc.code, payload

    def make_album_with_file(self):
        code, out = self.call("POST", "/albums", {
            "kind": "regular", "encrypted_meta": b64(b"meta"),
            "wrapped_album_key": b64(b"owner-wrap")}, self.auth)
        self.assertEqual(code, 201)
        album_id = out["album"]["id"]
        data = b"ciphertext-original"
        code, out = self.call("POST", f"/albums/{album_id}/files", {
            "size_encrypted": len(data),
            "sha256": hashlib.sha256(data).hexdigest(),
            "wrapped_file_key": b64(b"file-wrap-v1"),
            "encrypted_meta": b64(b"file-meta")}, self.auth)
        self.assertEqual(code, 201)
        file_id = out["file"]["id"]
        for kind in ("original", "thumb200"):
            code, _ = self.call(
                "PUT", f"/files/{file_id}/blob/{kind}",
                headers={**self.auth, "X-Sha256":
                         hashlib.sha256(data).hexdigest()}, raw=data)
            self.assertEqual(code, 201)
        return album_id, file_id

    def share(self, album_id, user, upload=False, download=False):
        return self.call("POST", f"/albums/{album_id}/members", {
            "user_id": user["id"],
            "wrapped_album_key": b64(b"sealed-for-" + user["id"].encode()),
            "can_upload": upload, "can_download": download}, self.auth)

    def test_view_only_member_sees_thumbs_not_original(self):
        album_id, file_id = self.make_album_with_file()
        code, _ = self.share(album_id, self.friend)
        self.assertEqual(code, 201)
        code, out = self.call("GET", "/albums", headers=self.fauth)
        shared = [a for a in out["albums"] if a["id"] == album_id]
        self.assertEqual(len(shared), 1)
        self.assertEqual(shared[0]["is_shared"], 1)
        self.assertEqual(
            base64.b64decode(shared[0]["wrapped_album_key"]),
            b"sealed-for-" + self.friend["id"].encode())
        code, _ = self.call("GET", f"/albums/{album_id}/files",
                            headers=self.fauth)
        self.assertEqual(code, 200)
        code, _ = self.call("GET", f"/files/{file_id}/blob/thumb200",
                            headers=self.fauth)
        self.assertEqual(code, 200)
        code, _ = self.call("GET", f"/files/{file_id}/blob/original",
                            headers=self.fauth)
        self.assertEqual(code, 403)
        # No upload, no delete, no sharing onward.
        code, _ = self.call("POST", f"/albums/{album_id}/files", {
            "size_encrypted": 1, "sha256": "ab" * 32,
            "wrapped_file_key": b64(b"w")}, self.fauth)
        self.assertEqual(code, 403)
        code, _ = self.call("DELETE", f"/files/{file_id}",
                            headers=self.fauth)
        self.assertEqual(code, 403)
        code, _ = self.call("POST", f"/albums/{album_id}/members", {
            "user_id": self.other["id"],
            "wrapped_album_key": b64(b"sealed")}, self.fauth)
        self.assertEqual(code, 403)
        # Grant download: original opens. Owner perms cannot change.
        code, _ = self.share(album_id, self.friend, download=True)
        self.assertEqual(code, 201)
        code, _ = self.call("GET", f"/files/{file_id}/blob/original",
                            headers=self.fauth)
        self.assertEqual(code, 200)
        code, _ = self.call("POST", f"/albums/{album_id}/members", {
            "user_id": self.owner["id"],
            "wrapped_album_key": b64(b"x"),
            "can_upload": False, "can_download": False}, self.auth)
        self.assertEqual(code, 400)
        code, _ = self.call(
            "DELETE", f"/albums/{album_id}/members/{self.owner['id']}",
            headers=self.auth)
        self.assertEqual(code, 403)

    def test_rotate_on_removal_rewraps_everything(self):
        album_id, file_id = self.make_album_with_file()
        self.share(album_id, self.friend, upload=True, download=True)
        self.share(album_id, self.other)
        # Incomplete wrap sets are refused whole.
        code, _ = self.call("POST", f"/albums/{album_id}/rotate", {
            "remove_user_id": self.friend["id"],
            "wrapped_album_key": b64(b"owner-wrap-v2"),
            "members": [], "files": []}, self.auth)
        self.assertEqual(code, 400)
        code, _ = self.call("POST", f"/albums/{album_id}/rotate", {
            "remove_user_id": self.friend["id"],
            "wrapped_album_key": b64(b"owner-wrap-v2"),
            "encrypted_meta": b64(b"meta-v2"),
            "members": [{"user_id": self.other["id"],
                         "wrapped_album_key": b64(b"sealed-v2")}],
            "files": [{"file_id": file_id,
                       "wrapped_file_key": b64(b"file-wrap-v2")}]},
            self.auth)
        self.assertEqual(code, 200)
        code, out = self.call("GET", "/albums", headers=self.fauth)
        self.assertNotIn(album_id, [a["id"] for a in out["albums"]])
        code, _ = self.call("GET", f"/files/{file_id}/blob/thumb200",
                            headers=self.fauth)
        self.assertEqual(code, 403)
        code, out = self.call("GET", f"/albums/{album_id}/files",
                              headers=self.auth)
        self.assertEqual(
            base64.b64decode(out["files"][0]["wrapped_file_key"]),
            b"file-wrap-v2")

    def test_ai_and_default_albums_never_share(self):
        code, out = self.call("POST", "/albums", {"kind": "ai"},
                              self.auth)
        self.assertEqual(code, 201)
        code, _ = self.share(out["album"]["id"], self.friend)
        self.assertEqual(code, 403)
        code, out = self.call("GET", "/albums", headers=self.auth)
        for album in out["albums"]:
            if album["kind"] in ("main", "favorites", "private"):
                code, _ = self.share(album["id"], self.friend)
                self.assertEqual(code, 403, album["kind"])


class Hardening20261226Test(unittest.TestCase):
    """Regression tests for the 2026-12-26 review fixes."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()

    def tearDown(self):
        self.tmp.cleanup()

    def start(self, name="srv", identity="account"):
        httpd = serve(Path(self.tmp.name) / name, port=0,
                      identity=identity)
        thread = threading.Thread(target=httpd.serve_forever,
                                  daemon=True)
        thread.start()
        self.addCleanup(httpd.shutdown)
        return f"http://127.0.0.1:{httpd.server_address[1]}"

    @staticmethod
    def call(base, method, path, body=None, headers=None, raw=None):
        data = raw if raw is not None else (
            json.dumps(body).encode() if body is not None else None)
        req = urllib.request.Request(base + path, data=data,
                                     method=method)
        for k, v in (headers or {}).items():
            req.add_header(k, v)
        try:
            with urllib.request.urlopen(req) as resp:
                payload = resp.read()
                return resp.status, (json.loads(payload)
                                     if payload else {})
        except urllib.error.HTTPError as exc:
            payload = exc.read()
            return exc.code, (json.loads(payload) if payload else {})

    @staticmethod
    def vault(master: bytes, tag: bytes):
        proof = hmac.new(master, b"gallery-vault-proof-v1",
                         hashlib.sha256).hexdigest()
        return proof, {
            "password_wrap": {"wrapped": b64(tag * 8),
                              "salt": b64(b"s" * 16),
                              "kdf_params": None},
            "recovery_wrap": {"wrapped": b64(tag * 8),
                              "salt": b64(b"r" * 16),
                              "kdf_params": None},
            "identity_wrapped": b64(tag * 8),
            "verifier_hash": hashlib.sha256(
                bytes.fromhex(proof)).hexdigest(),
        }

    def test_repeat_signup_cannot_take_over_account(self):
        base = self.start()
        proof, vault = self.vault(b"m" * 32, b"owner-wrap")
        signup = {"first_name": "RearmostP", "last_name": "לוי",
                  "public_key": b64(b"p" * 32), "vault": vault}
        code, out = self.call(base, "POST", "/users", signup)
        self.assertEqual(code, 201)
        self.assertTrue(out["created"])
        self.assertIn("session_token", out)
        user_id = out["user"]["id"]

        # Attacker: name + public key are public (GET /users), the
        # vault is theirs. No session, and the owner's vault and
        # proof must survive untouched.
        evil_proof, evil_vault = self.vault(b"e" * 32, b"evil-wrap!")
        code, out = self.call(base, "POST", "/users",
                              {**signup, "vault": evil_vault})
        self.assertEqual(code, 200)
        self.assertFalse(out["created"])
        self.assertNotIn("session_token", out)

        code, out = self.call(base, "POST", "/login",
                              {"user_id": user_id})
        self.assertEqual(code, 200)
        self.assertEqual(out["vault"]["password_wrap"]["wrapped"],
                         vault["password_wrap"]["wrapped"])
        code, _ = self.call(base, "POST", "/session",
                            {"user_id": user_id, "proof": evil_proof})
        self.assertEqual(code, 403)
        code, out = self.call(base, "POST", "/session",
                              {"user_id": user_id, "proof": proof})
        self.assertEqual(code, 200)
        self.assertIn("session_token", out)

    def test_repeat_signup_never_stores_missing_vault(self):
        # Existing account, no vault yet: a repeat signup carrying
        # the caller's vault must store nothing and issue no
        # session -- otherwise the caller signs in with that
        # vault's proof and the owner is locked out (2026-12-26).
        base = self.start()
        signup = {"first_name": "אמא", "last_name": "לוי",
                  "public_key": b64(b"q" * 32)}
        code, out = self.call(base, "POST", "/users", signup)
        self.assertEqual(code, 201)
        user_id = out["user"]["id"]
        proof, vault = self.vault(b"e" * 32, b"evil-wrap!")
        code, out = self.call(base, "POST", "/users",
                              {**signup, "vault": vault})
        self.assertEqual(code, 200)
        self.assertFalse(out["created"])
        self.assertNotIn("session_token", out)
        code, _ = self.call(base, "POST", "/session",
                            {"user_id": user_id, "proof": proof})
        self.assertEqual(code, 403)
        code, out = self.call(base, "POST", "/login",
                              {"user_id": user_id})
        self.assertEqual(code, 409)
        self.assertEqual(out["error"], "no_vault")

    def test_first_vault_write_is_atomic_under_race(self):
        # Two concurrent first-vault writes (separate connections,
        # as two request threads would have): exactly one wins,
        # the stored vault is the winner's, never a mix and never
        # overwritten by the loser.
        path = Path(self.tmp.name) / "race.db"
        db = GalleryDB(path)
        user, _ = db.create_user(first_name="RearmostP", last_name="לוי",
                                 public_key=b"p" * 32)
        db.close()
        _, vault_a = self.vault(b"a" * 32, b"wrap-aaaa")
        _, vault_b = self.vault(b"b" * 32, b"wrap-bbbb")
        # validate_vault normally decodes base64; db layer takes
        # raw bytes, so decode the wraps the same way.
        def raw(v):
            return {
                "password_wrap": {
                    "wrapped": base64.b64decode(
                        v["password_wrap"]["wrapped"]),
                    "salt": base64.b64decode(v["password_wrap"]["salt"]),
                    "kdf_params": None},
                "recovery_wrap": {
                    "wrapped": base64.b64decode(
                        v["recovery_wrap"]["wrapped"]),
                    "salt": base64.b64decode(v["recovery_wrap"]["salt"]),
                    "kdf_params": None},
                "identity_wrapped": base64.b64decode(
                    v["identity_wrapped"]),
                "verifier_hash": v["verifier_hash"],
            }
        vaults = [raw(vault_a), raw(vault_b)]
        results = [None, None]
        barrier = threading.Barrier(2)

        def write(i):
            own = GalleryDB(path)
            try:
                barrier.wait(timeout=10)
                results[i] = own.set_vault_if_absent(
                    user["id"], vaults[i])
            finally:
                own.close()

        threads = [threading.Thread(target=write, args=(i,))
                   for i in range(2)]
        for t in threads:
            t.start()
        for t in threads:
            t.join(timeout=30)
        self.assertEqual(sorted(results), [False, True])
        winner = vaults[results.index(True)]
        db = GalleryDB(path)
        self.addCleanup(db.close)
        stored = db.get_vault(user["id"])
        self.assertEqual(stored["password_wrap"]["wrapped"],
                         winner["password_wrap"]["wrapped"])
        self.assertEqual(stored["identity_wrapped"],
                         winner["identity_wrapped"])
        # And a later first-vault attempt still cannot overwrite.
        loser = vaults[results.index(False)]
        self.assertFalse(db.set_vault_if_absent(user["id"], loser))
        self.assertEqual(
            db.get_vault(user["id"])["password_wrap"]["wrapped"],
            winner["password_wrap"]["wrapped"])

    def test_repeat_signup_does_not_link_tailscale_id(self):
        # IDENTITY=local (dev): an existing user with no
        # tailscale_id must not get the repeat caller's
        # X-Tailscale-Id linked -- that header is the identity
        # there, so linking it is acting as the victim.
        base = self.start(identity="local")
        signup = {"first_name": "אמא", "last_name": "לוי",
                  "public_key": b64(b"q" * 32)}
        code, out = self.call(base, "POST", "/users", signup)
        self.assertEqual(code, 201)
        self.assertIsNone(out["user"]["tailscale_id"])
        code, out = self.call(
            base, "POST", "/users", signup,
            headers={"X-Tailscale-Id": "ts-attacker"})
        self.assertEqual(code, 200)
        self.assertFalse(out["created"])
        self.assertIsNone(out["user"]["tailscale_id"])
        code, _ = self.call(
            base, "GET", "/albums",
            headers={"X-Tailscale-Id": "ts-attacker",
                     "X-Client": "gallery"})
        self.assertEqual(code, 403)

    def test_vault_complete_replacement_still_needs_proof(self):
        base = self.start()
        proof, vault = self.vault(b"m" * 32, b"owner-wrap")
        code, out = self.call(base, "POST", "/users", {
            "first_name": "RearmostP", "last_name": "לוי",
            "public_key": b64(b"p" * 32), "vault": vault})
        self.assertEqual(code, 201)
        auth = {"Authorization": "Bearer " + out["session_token"],
                "X-Client": "gallery"}
        _, new_vault = self.vault(b"n" * 32, b"new-wrap!!")
        code, _ = self.call(base, "POST", "/vault/complete",
                            {"vault": new_vault}, auth)
        self.assertEqual(code, 403)
        code, _ = self.call(base, "POST", "/vault/complete",
                            {"vault": new_vault, "proof": proof}, auth)
        self.assertEqual(code, 200)

    def test_oversized_blob_413_and_missing_blob_404(self):
        import gallery_refactor.server as server_mod
        base = self.start(identity="local")
        code, out = self.call(base, "POST", "/users", {
            "tailscale_id": "ts-hard", "first_name": "RearmostP",
            "last_name": "לוי", "public_key": b64(b"p" * 32)})
        self.assertEqual(code, 201)
        auth = {"X-Tailscale-Id": "ts-hard", "X-Client": "gallery"}
        code, out = self.call(base, "POST", "/albums",
                              {"kind": "regular"}, auth)
        album_id = out["album"]["id"]
        data = b"ciphertext"
        digest = hashlib.sha256(data).hexdigest()
        code, out = self.call(base, "POST",
                              f"/albums/{album_id}/files", {
                                  "size_encrypted": len(data),
                                  "sha256": digest,
                                  "wrapped_file_key": b64(b"wrap")},
                              auth)
        file_id = out["file"]["id"]

        old_limit = server_mod.MAX_BLOB_BYTES
        server_mod.MAX_BLOB_BYTES = 16
        try:
            code, _ = self.call(
                base, "PUT", f"/files/{file_id}/blob/original",
                headers=auth, raw=b"x" * 17)
            self.assertEqual(code, 413)
        finally:
            server_mod.MAX_BLOB_BYTES = old_limit

        code, _ = self.call(base, "PUT",
                            f"/files/{file_id}/blob/original",
                            headers={**auth, "X-Sha256": digest},
                            raw=data)
        self.assertEqual(code, 201)
        # Physical file disappears behind its row: clean 404.
        for enc in Path(self.tmp.name, "srv").rglob("*.enc"):
            enc.unlink()
        code, out = self.call(
            base, "GET", f"/files/{file_id}/blob/original",
            headers=auth)
        self.assertEqual(code, 404)
        self.assertIn("error", out)

    def test_upload_without_content_length_and_json_blob(self):
        import http.client
        base = self.start(identity="local")
        code, out = self.call(base, "POST", "/users", {
            "tailscale_id": "ts-up", "first_name": "RearmostP",
            "last_name": "לוי", "public_key": b64(b"p" * 32)})
        self.assertEqual(code, 201)
        auth = {"X-Tailscale-Id": "ts-up", "X-Client": "gallery"}
        code, out = self.call(base, "POST", "/albums",
                              {"kind": "regular"}, auth)
        album_id = out["album"]["id"]
        data = b"ciphertext-json-blob" * 5000  # spans decode slices
        digest = hashlib.sha256(data).hexdigest()
        code, out = self.call(base, "POST",
                              f"/albums/{album_id}/files", {
                                  "size_encrypted": len(data),
                                  "sha256": digest,
                                  "wrapped_file_key": b64(b"wrap")},
                              auth)
        file_id = out["file"]["id"]

        # Raw upload with no Content-Length: 411, no empty blob.
        host = base.split("://", 1)[1]
        conn = http.client.HTTPConnection(host, timeout=10)
        conn.putrequest("PUT", f"/files/{file_id}/blob/original",
                        skip_accept_encoding=True)
        for k, v in auth.items():
            conn.putheader(k, v)
        conn.endheaders()
        resp = conn.getresponse()
        resp.read()
        conn.close()
        self.assertEqual(resp.status, 411)
        code, _ = self.call(base, "GET",
                            f"/files/{file_id}/blob/original",
                            headers=auth)
        self.assertEqual(code, 404)

        # Base64 JSON bridge still round-trips byte-for-byte.
        code, out = self.call(
            base, "PUT", f"/files/{file_id}/blob/original",
            {"data": b64(data), "sha256": digest},
            {**auth, "Content-Type": "application/json"})
        self.assertEqual(code, 201)
        self.assertEqual(out["blob"]["size"], len(data))
        req = urllib.request.Request(
            base + f"/files/{file_id}/blob/original")
        for k, v in auth.items():
            req.add_header(k, v)
        with urllib.request.urlopen(req) as resp:
            self.assertEqual(resp.read(), data)

    def test_json_blob_escapes_and_urlsafe(self):
        # Regression (2026-12-26): the streaming JSON-blob reader
        # rejected legal JSON escapes inside data (\/, \n) and
        # URL-safe base64, where json.loads + b64decode accepted
        # them. Every spelling must store the identical bytes.
        base = self.start(identity="local")
        code, out = self.call(base, "POST", "/users", {
            "tailscale_id": "ts-esc", "first_name": "RearmostP",
            "last_name": "לוי", "public_key": b64(b"p" * 32)})
        self.assertEqual(code, 201)
        auth = {"X-Tailscale-Id": "ts-esc", "X-Client": "gallery"}
        code, out = self.call(base, "POST", "/albums",
                              {"kind": "regular"}, auth)
        album_id = out["album"]["id"]
        # Produces both '+' and '/' in standard base64.
        data = bytes(range(256)) * 40
        digest = hashlib.sha256(data).hexdigest()
        code, out = self.call(base, "POST",
                              f"/albums/{album_id}/files", {
                                  "size_encrypted": len(data),
                                  "sha256": digest,
                                  "wrapped_file_key": b64(b"wrap")},
                              auth)
        file_id = out["file"]["id"]
        encoded = base64.b64encode(data)
        self.assertIn(b"+", encoded)
        self.assertIn(b"/", encoded)
        variants = {
            "original": encoded,  # plain, no escapes
            "thumb200": encoded.replace(b"/", rb"\/"),
            # Escaped newlines/tabs between groups, plus one
            # slash written as a unicode escape.
            "thumb800": rb"\n".join(
                encoded[i:i + 76]
                for i in range(0, len(encoded), 76)
            ).replace(b"/", rb"\/", 1).replace(
                b"+", rb"\u002b", 1) + rb"\t",
            "thumb1600": base64.urlsafe_b64encode(data),
        }
        for kind, payload in variants.items():
            with self.subTest(kind=kind):
                body = (b'{"data": "' + payload +
                        b'", "sha256": "' + digest.encode() + b'"}')
                code, out = self.call(
                    base, "PUT", f"/files/{file_id}/blob/{kind}",
                    headers={**auth,
                             "Content-Type": "application/json"},
                    raw=body)
                self.assertEqual(code, 201, out)
                self.assertEqual(out["blob"]["size"], len(data))
                self.assertEqual(out["blob"]["sha256"], digest)
                req = urllib.request.Request(
                    base + f"/files/{file_id}/blob/{kind}")
                for k, v in auth.items():
                    req.add_header(k, v)
                with urllib.request.urlopen(req) as resp:
                    self.assertEqual(resp.read(), data)

    def test_json_blob_structure(self):
        # The streaming reader must match json.loads on structure:
        # one JSON object only, no raw control chars in strings,
        # keys matched after escape decoding, duplicate "data"
        # rejected instead of taking the first.
        base = self.start(identity="local")
        code, out = self.call(base, "POST", "/users", {
            "tailscale_id": "ts-struct", "first_name": "RearmostP",
            "last_name": "לוי", "public_key": b64(b"p" * 32)})
        self.assertEqual(code, 201)
        auth = {"X-Tailscale-Id": "ts-struct", "X-Client": "gallery"}
        code, out = self.call(base, "POST", "/albums",
                              {"kind": "regular"}, auth)
        album_id = out["album"]["id"]
        data = bytes(range(256)) * 4
        digest = hashlib.sha256(data).hexdigest()
        code, out = self.call(base, "POST",
                              f"/albums/{album_id}/files", {
                                  "size_encrypted": len(data),
                                  "sha256": digest,
                                  "wrapped_file_key": b64(b"wrap")},
                              auth)
        file_id = out["file"]["id"]
        encoded = base64.b64encode(data)
        good = (b'{"data": "' + encoded + b'", "sha256": "' +
                digest.encode() + b'"}')
        rejected = {
            # Not a JSON object at all, though it contains the
            # fields the old regex searched for.
            "not json": b"xx " + good,
            "trailing": good + b" garbage",
            "array": b"[" + good + b"]",
            # Raw newline / tab inside the data string: invalid
            # JSON, even though base64 whitespace would skip them.
            "raw newline": (b'{"data": "' + encoded[:76] + b"\n" +
                            encoded[76:] + b'", "sha256": "' +
                            digest.encode() + b'"}'),
            "raw tab": (b'{"data": "' + encoded[:76] + b"\t" +
                        encoded[76:] + b'", "sha256": "' +
                        digest.encode() + b'"}'),
            # Duplicate data: reject, do not take the first.
            "duplicate": (b'{"data": "' + encoded + b'", "data": "' +
                          encoded + b'", "sha256": "' +
                          digest.encode() + b'"}'),
        }
        for name, body in rejected.items():
            with self.subTest(case=name):
                code, out = self.call(
                    base, "PUT", f"/files/{file_id}/blob/original",
                    headers={**auth,
                             "Content-Type": "application/json"},
                    raw=body)
                self.assertEqual(code, 422, out)
        # Nothing was stored by any rejected body.
        code, _ = self.call(base, "GET",
                            f"/files/{file_id}/blob/original",
                            headers=auth)
        self.assertEqual(code, 404)

        # Escaped key name is still "data"; escaped newline inside
        # the value still decodes as base64 whitespace.
        body = (rb'{"da\u0074a": "' +
                rb"\n".join(encoded[i:i + 76]
                            for i in range(0, len(encoded), 76)) +
                b'", "sha256": "' + digest.encode() + b'"}')
        code, out = self.call(
            base, "PUT", f"/files/{file_id}/blob/original",
            headers={**auth, "Content-Type": "application/json"},
            raw=body)
        self.assertEqual(code, 201, out)
        self.assertEqual(out["blob"]["sha256"], digest)
        req = urllib.request.Request(
            base + f"/files/{file_id}/blob/original")
        for k, v in auth.items():
            req.add_header(k, v)
        with urllib.request.urlopen(req) as resp:
            self.assertEqual(resp.read(), data)

    def test_request_threads_close_sqlite_connections(self):
        if not Path("/proc/self/fd").exists():
            self.skipTest("needs /proc")
        base = self.start()
        for _ in range(60):
            code, _ = self.call(base, "GET", "/users")
            self.assertEqual(code, 200)
        import time
        time.sleep(0.5)
        open_db = 0
        for fd in Path("/proc/self/fd").iterdir():
            try:
                if str(Path(self.tmp.name, "srv")) in str(fd.resolve()):
                    open_db += 1
            except OSError:
                pass
        # Main/app connection plus WAL sidecars, not one per request.
        self.assertLess(open_db, 20)

    def test_session_touch_is_throttled(self):
        db = GalleryDB(Path(self.tmp.name) / "touch.db")
        self.addCleanup(db.close)
        user, _ = db.create_user(first_name="RearmostP", last_name="לוי",
                                 public_key=b"p" * 32)
        token, _ = db.create_session(user["id"], "gallery")
        recent = db.conn.execute(
            "SELECT last_seen_at FROM sessions").fetchone()[0]
        self.assertIsNotNone(db.user_for_session(token, "gallery"))
        after = db.conn.execute(
            "SELECT last_seen_at FROM sessions").fetchone()[0]
        self.assertEqual(after, recent)  # no write within 5 minutes
        db.conn.execute(
            "UPDATE sessions SET last_seen_at="
            "strftime('%Y-%m-%dT%H:%M:%fZ','now','-10 minutes')")
        db.conn.commit()
        stale = db.conn.execute(
            "SELECT last_seen_at FROM sessions").fetchone()[0]
        self.assertLess(stale, recent)
        self.assertIsNotNone(db.user_for_session(token, "gallery"))
        touched = db.conn.execute(
            "SELECT last_seen_at FROM sessions").fetchone()[0]
        self.assertGreater(touched, stale)
        self.assertGreaterEqual(touched, recent)


class OrphanSweepTest(unittest.TestCase):
    """CAS orphan sweep (2026-12-27 review #4/#5): one mechanism
    for both leaks -- a blob whose DB row never landed, and files
    left behind by a crash between row deletion and physical
    delete. Only CAS-layout files are touched; a grace window
    protects blobs whose row has not landed yet."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = GalleryDB(Path(self.tmp.name) / "gallery.db")
        self.store = BlobStore(Path(self.tmp.name) / "data")
        self.owner, _ = self.db.create_user(
            first_name="RearmostP", last_name="לוי", public_key=b"o" * 32)
        self.album = self.db.list_default_albums(self.owner["id"])[0]["id"]

    def tearDown(self):
        self.db.close()
        self.tmp.cleanup()

    def _cas_file(self, content: bytes, age_seconds: float = 0.0) -> str:
        import os
        import time
        digest = hashlib.sha256(content).hexdigest()
        rel = cas_relative_path(digest)
        path = self.store.path_for(rel)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(content)
        if age_seconds:
            old = time.time() - age_seconds
            os.utime(path, (old, old))
        return rel

    def test_referenced_blob_is_kept(self):
        content = b"kept"
        rel = self._cas_file(content)
        digest = hashlib.sha256(content).hexdigest()
        record, _ = self.db.create_file_idempotent(
            self.album, self.owner["id"], len(content), digest, b"wrap")
        self.db.add_blob(record["id"], "original", rel, len(content), digest)
        stats = sweep_orphans(self.db, self.store, grace_seconds=0)
        self.assertEqual(stats["deleted"], 0)
        self.assertEqual(stats["kept_referenced"], 1)
        self.assertTrue(self.store.path_for(rel).is_file())

    def test_orphan_older_than_grace_is_deleted(self):
        rel = self._cas_file(b"orphan", age_seconds=7200)
        stats = sweep_orphans(self.db, self.store, grace_seconds=3600)
        self.assertEqual(stats["deleted"], 1)
        self.assertFalse(self.store.path_for(rel).exists())

    def test_young_file_is_kept(self):
        rel = self._cas_file(b"young")
        stats = sweep_orphans(self.db, self.store, grace_seconds=3600)
        self.assertEqual(stats["deleted"], 0)
        self.assertEqual(stats["kept_grace"], 1)
        self.assertTrue(self.store.path_for(rel).is_file())

    def test_legacy_path_is_untouched(self):
        legacy = "blobs/album123/file456.enc"
        path = self.store.path_for(legacy)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(b"legacy")
        stats = sweep_orphans(self.db, self.store, grace_seconds=0)
        self.assertEqual(stats["kept_legacy"], 1)
        self.assertTrue(path.is_file())

    def test_dry_run_deletes_nothing(self):
        rel = self._cas_file(b"dry", age_seconds=7200)
        stats = sweep_orphans(self.db, self.store, grace_seconds=0,
                              dry_run=True)
        self.assertEqual(stats["would_delete"], 1)
        self.assertEqual(stats["deleted"], 0)
        self.assertTrue(self.store.path_for(rel).is_file())

    def test_dedup_reupload_of_old_orphan_survives_sweep(self):
        # Race from the 2026-12-27 report: content already on disk
        # as an old orphan is re-uploaded; dedup must refresh its
        # mtime (grace restarts) so a sweep that snapshotted the
        # referenced set before add_blob cannot delete it.
        import io
        content = b"reuploaded"
        rel = self._cas_file(content, age_seconds=7200)
        rel2, digest = self.store.put_stream(
            io.BytesIO(content), len(content))
        self.assertEqual(rel2, rel)
        stats = sweep_orphans(self.db, self.store, grace_seconds=3600)
        self.assertEqual(stats["deleted"], 0)
        self.assertTrue(self.store.path_for(rel).is_file())
        # And once the row lands it is referenced, grace or not.
        record, _ = self.db.create_file_idempotent(
            self.album, self.owner["id"], len(content), digest, b"wrap")
        self.db.add_blob(record["id"], "original", rel,
                         len(content), digest)
        stats = sweep_orphans(self.db, self.store, grace_seconds=0)
        self.assertEqual(stats["deleted"], 0)
        self.assertTrue(self.store.path_for(rel).is_file())


if __name__ == "__main__":
    unittest.main()
