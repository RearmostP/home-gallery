"""Permission policy. Server enforces blob access; crypto enforces reading.

Rules approved by RearmostP:
- view is the minimum permission; no view means no upload and no download.
- delete is owner-only, always.
- the AI client may access regular/ai albums (its own albums are
  regular albums named "AI · ..."), but never the default albums
  (main/favorites/private), even for its owner: the private album
  exists only in the gallery client's menu.
- default albums ('main' general gallery, 'favorites', and the
  'private' album opened only with a special passphrase typed at
  every open) are private to the owner: no members and no sharing,
  not even by the owner. Sharing exists only for albums the user
  creates themself (regular).
"""
from __future__ import annotations

DEFAULT_ALBUM_KINDS = ("main", "favorites", "private")


class Denied(PermissionError):
    pass


def check_client_album(client: str, album: dict) -> None:
    if client == "ai" and album["kind"] in DEFAULT_ALBUM_KINDS + ("trash",):
        raise Denied(
            "ai client may not access default albums "
            "(main/favorites/private)")
    if client not in ("ai", "gallery"):
        raise Denied("unknown client")


def require(db, client: str, user_id: str, album_id: str, action: str) -> dict:
    """action: view | upload | download | delete | share"""
    album = db.get_album(album_id)
    if album is None:
        raise Denied("album not found")
    check_client_album(client, album)
    if action == "share" and album["kind"] in DEFAULT_ALBUM_KINDS:
        raise Denied(
            "default albums (main/favorites/private) are private to the owner; "
            "members cannot be added or removed and they cannot be shared")
    if action == "delete":
        if album["owner_id"] != user_id:
            raise Denied("delete is owner-only")
        return album
    member = db.membership(album_id, user_id)
    if member is None or not member["can_view"]:
        raise Denied("no view permission")
    if action == "view":
        return album
    if action == "upload" and not member["can_upload"]:
        raise Denied("no upload permission")
    if action == "download" and not member["can_download"]:
        raise Denied("no download permission")
    if action == "share" and album["owner_id"] != user_id:
        raise Denied("only the owner shares an album")
    return album
