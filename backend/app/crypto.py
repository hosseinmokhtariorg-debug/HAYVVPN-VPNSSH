import base64
import hashlib
import secrets
from cryptography.fernet import Fernet, InvalidToken
from app.config import settings


def _get_fernet() -> Fernet:
    raw = settings.credential_encryption_key.strip()
    if len(raw) < 16 or "CHANGE_ME" in raw.upper():
        raise RuntimeError(
            "CREDENTIAL_ENCRYPTION_KEY must be set to a persistent key (>= 16 chars)"
        )
    try:
        return Fernet(raw.encode("utf-8"))
    except Exception:
        derived = base64.urlsafe_b64encode(hashlib.sha256(raw.encode("utf-8")).digest())
        return Fernet(derived)


def encrypt_secret(plaintext: str | None) -> str | None:
    if not plaintext:
        return None
    return _get_fernet().encrypt(plaintext.encode("utf-8")).decode("utf-8")


def decrypt_secret(ciphertext: str | None) -> str | None:
    if not ciphertext:
        return None
    try:
        return _get_fernet().decrypt(ciphertext.encode("utf-8")).decode("utf-8")
    except InvalidToken:
        return None


def verify_admin_bearer(token: str) -> bool:
    configured = settings.admin_api_token.strip()
    if len(configured) < 16:
        return False
    return secrets.compare_digest(token.encode("utf-8"), configured.encode("utf-8"))
