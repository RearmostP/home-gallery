"""New-user intake, login and vault validation.

RearmostP's flow: first + last name and a public key generated on the
phone. No email, no phone -- a private gallery where everyone knows
everyone. The password the user chooses stays on the phone and is
never sent to or stored by the server.

Final vault flow (decided 2026-12-22): the password opens the vault on
setup and on a new device, biometrics via Android Keystore unlock day
to day (phone-only, nothing server-side), and a paper recovery key is
the recovery path. The phone sends only opaque wraps: masterKey wrapped
by the password and by the recovery key, the private key wrapped by
masterKey, and a proof verifier hash. Login for an existing account is
by picking the user from the directory; the server returns the wraps
and the phone opens the vault locally.
"""
from __future__ import annotations

import base64
import binascii
import re

# Secrets that must never reach the server in this flow.
FORBIDDEN_FIELDS = ("password", "private_key", "master_key", "secret")
# Removed entirely (private gallery): rejected if a client sends them.
REMOVED_FIELDS = ("email", "phone")


class ValidationError(ValueError):
    def __init__(self, fields: dict[str, str]):
        super().__init__("validation failed")
        self.fields = fields


class ConflictError(ValueError):
    pass


def _text(body: dict, field: str, fields: dict, *, required=False,
          max_len=100) -> str:
    value = body.get(field)
    if value is None:
        value = ""
    if not isinstance(value, str):
        fields[field] = "must be text"
        return ""
    value = " ".join(value.split())
    if required and not value:
        fields[field] = "required"
    if len(value) > max_len:
        fields[field] = f"too long (max {max_len})"
    return value


def validate_new_user(body) -> dict:
    """Return cleaned intake fields or raise ValidationError with fields."""
    if not isinstance(body, dict):
        raise ValidationError({"body": "must be a JSON object"})
    fields: dict[str, str] = {}
    for secret in FORBIDDEN_FIELDS:
        if secret in body:
            fields[secret] = "must stay on the phone, never sent to the server"
    for removed in REMOVED_FIELDS:
        if removed in body:
            fields[removed] = "not collected: private gallery, name only"

    first = _text(body, "first_name", fields, required=True)
    last = _text(body, "last_name", fields, required=True)

    public_key = None
    raw_key = body.get("public_key")
    if not raw_key or not isinstance(raw_key, str):
        fields["public_key"] = "required, base64 X25519 public key from the phone"
    else:
        try:
            public_key = base64.b64decode(raw_key, validate=True)
        except (binascii.Error, ValueError):
            fields["public_key"] = "invalid base64"
        else:
            if len(public_key) != 32:
                fields["public_key"] = "must be a 32-byte X25519 public key"
                public_key = None

    tailscale_id = _text(body, "tailscale_id", fields, max_len=128) or None

    if fields:
        raise ValidationError(fields)
    return {
        "first_name": first,
        "last_name": last,
        "public_key": public_key,
        "tailscale_id": tailscale_id,
    }


def _b64_field(body: dict, field: str, fields: dict, *,
               min_len=16, max_len=4096) -> bytes | None:
    raw = body.get(field)
    if not raw or not isinstance(raw, str):
        fields[field] = "required, base64"
        return None
    try:
        data = base64.b64decode(raw, validate=True)
    except (binascii.Error, ValueError):
        fields[field] = "invalid base64"
        return None
    if not min_len <= len(data) <= max_len:
        fields[field] = f"must be {min_len}-{max_len} bytes"
        return None
    return data


def _wrap(body: dict, field: str, fields: dict) -> dict | None:
    raw = body.get(field)
    if not isinstance(raw, dict):
        fields[field] = "required object with wrapped/salt/kdf_params"
        return None
    sub: dict[str, str] = {}
    wrapped = _b64_field(raw, "wrapped", sub)
    salt = _b64_field(raw, "salt", sub, min_len=8, max_len=64) \
        if raw.get("salt") else None
    kdf = raw.get("kdf_params")
    if kdf is not None and not isinstance(kdf, str):
        sub["kdf_params"] = "must be text (JSON)"
    if sub:
        fields[field] = "; ".join(f"{k}: {v}" for k, v in sub.items())
        return None
    return {"wrapped": wrapped, "salt": salt, "kdf_params": kdf}


def validate_vault(body) -> dict | None:
    """Optional vault wraps sent at signup / vault completion.

    Returns None when no vault was sent (older clients). Raises
    ValidationError with per-field errors when a vault was sent but is
    malformed, and rejects any plaintext secret outright.
    """
    if not isinstance(body, dict) or "vault" not in body or body["vault"] is None:
        return None
    vault = body["vault"]
    if not isinstance(vault, dict):
        raise ValidationError({"vault": "must be a JSON object"})
    fields: dict[str, str] = {}
    for secret in FORBIDDEN_FIELDS + ("recovery_key",):
        if secret in vault:
            fields[secret] = "must stay on the phone, never sent to the server"
    password = _wrap(vault, "password_wrap", fields)
    recovery = _wrap(vault, "recovery_wrap", fields)
    identity = _b64_field(vault, "identity_wrapped", fields)
    verifier = vault.get("verifier_hash")
    if not isinstance(verifier, str) or not re.fullmatch(r"[0-9a-f]{64}", verifier or ""):
        fields["verifier_hash"] = "required, SHA-256 hex of the vault proof"
        verifier = None
    if fields:
        raise ValidationError(fields)
    return {"password_wrap": password, "recovery_wrap": recovery,
            "identity_wrapped": identity, "verifier_hash": verifier}


def validate_login(body) -> str:
    """Login selector: user_id from the directory picker, or an exact
    first+last name. The password is never sent; the phone opens the
    returned wraps locally. Returns the user_id, or "name:first\\x1flast"
    for the server to resolve (ambiguous names are rejected there)."""
    if not isinstance(body, dict):
        raise ValidationError({"body": "must be a JSON object"})
    fields: dict[str, str] = {}
    for secret in FORBIDDEN_FIELDS + ("recovery_key",):
        if secret in body:
            fields[secret] = "must stay on the phone, never sent to the server"
    for removed in REMOVED_FIELDS + ("identifier",):
        if removed in body:
            fields[removed] = "not collected: pick the user by name"
    user_id = _text(body, "user_id", fields, max_len=128)
    first = _text(body, "first_name", fields)
    last = _text(body, "last_name", fields)
    if not user_id and not (first and last):
        fields["user_id"] = "pick a user from the list (or send first+last name)"
    if fields:
        raise ValidationError(fields)
    return user_id or f"name:{first}\x1f{last}"
