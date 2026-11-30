import base64
import hashlib
import hmac
import json
import secrets
import time
from dataclasses import dataclass
from fastapi import Header, HTTPException, status

from app.config import settings


def _hmac_key() -> bytes:
    configured = settings.client_token_secret.strip()
    if len(configured) < 16 or "CHANGE_ME" in configured.upper():
        raise RuntimeError(
            "CLIENT_TOKEN_SECRET must be set to a persistent secret (>= 16 chars)"
        )
    return hashlib.sha256(configured.encode("utf-8")).digest()


def _b64u_encode(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def _b64u_decode(val: str) -> bytes:
    pad = "=" * ((4 - len(val) % 4) % 4)
    return base64.urlsafe_b64decode((val + pad).encode("ascii"))


def _sign_payload(payload: dict) -> str:
    body = json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8")
    body_b64 = _b64u_encode(body)
    sig = hmac.new(_hmac_key(), body_b64.encode("ascii"), hashlib.sha256).digest()
    return f"{body_b64}.{_b64u_encode(sig)}"


def _verify_payload(token: str) -> dict:
    parts = token.split(".")
    if len(parts) != 2:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid token format")
    body_b64, sig_b64 = parts
    expected_sig = _b64u_encode(
        hmac.new(_hmac_key(), body_b64.encode("ascii"), hashlib.sha256).digest()
    )
    if not secrets.compare_digest(sig_b64.encode("ascii"), expected_sig.encode("ascii")):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid token signature")
    try:
        payload = json.loads(_b64u_decode(body_b64))
    except Exception:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Malformed token payload")
    exp = int(payload.get("exp", 0))
    if exp <= int(time.time()):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Token expired")
    return payload


@dataclass(frozen=True)
class AuthenticatedClient:
    device_hash: str
    token_type: str
    session_id: str | None = None


def issue_client_token(device_hash: str) -> tuple[str, int]:
    exp = int(time.time()) + settings.client_token_ttl_seconds
    token = _sign_payload({"typ": "client", "sub": device_hash, "exp": exp})
    return token, exp * 1000


def issue_session_token(session_id: str, device_hash: str, expires_at_sec: int) -> str:
    # Session token stays valid slightly past DB lease so DB status/expiry rules remain authoritative
    return _sign_payload({
        "typ": "session",
        "sid": session_id,
        "sub": device_hash,
        "exp": max(expires_at_sec + 60, int(time.time()) + 120),
    })


def verify_enrollment_key(provided_key: str | None) -> None:
    required = settings.client_enrollment_key.strip()
    if len(required) < 16 or "CHANGE_ME" in required.upper():
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Server enrollment key is not configured",
        )
    if not provided_key or not provided_key.strip():
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Missing X-App-Enrollment-Key header",
        )
    if not secrets.compare_digest(provided_key.strip().encode("utf-8"), required.encode("utf-8")):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Invalid enrollment key",
        )


def extract_bearer_token(authorization: str | None) -> str:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Missing Bearer token")
    token = authorization[7:].strip()
    if not token:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Empty Bearer token")
    return token


def require_client_auth(authorization: str | None = Header(default=None)) -> AuthenticatedClient:
    token = extract_bearer_token(authorization)
    payload = _verify_payload(token)
    if payload.get("typ") != "client" or not payload.get("sub"):
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Client token required")
    return AuthenticatedClient(device_hash=str(payload["sub"]), token_type="client")


def require_session_or_client_auth(
    session_id: str,
    authorization: str | None = Header(default=None),
) -> AuthenticatedClient:
    token = extract_bearer_token(authorization)
    payload = _verify_payload(token)
    typ = payload.get("typ")
    sub = payload.get("sub")
    if not sub:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid token subject")
    if typ == "session":
        if payload.get("sid") != session_id:
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Token does not match session")
        return AuthenticatedClient(device_hash=str(sub), token_type="session", session_id=session_id)
    if typ == "client":
        return AuthenticatedClient(device_hash=str(sub), token_type="client")
    raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Unsupported token type")
