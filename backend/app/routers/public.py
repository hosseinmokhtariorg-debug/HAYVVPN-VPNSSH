from datetime import datetime, timedelta, timezone
from fastapi import APIRouter, Depends, Header, HTTPException, WebSocket, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.auth import (
    AuthenticatedClient,
    issue_client_token,
    require_client_auth,
    require_session_or_client_auth,
    verify_enrollment_key,
)
from app.capacity import (
    reconcile_server_sessions,
    reserve_server_atomically,
    reserve_smart_connect,
    server_to_public,
)
from app.config import settings
from app.database import get_db
from app.models import SshServer, VpnSession
from app.schemas import (
    DeviceAuthRequest,
    DeviceAuthResponse,
    ReserveSessionRequest,
    ServerListResponse,
    SessionActionResponse,
    SessionReservationResponse,
    SmartConnectRequest,
)
from app.ssh_gateway import bridge_websocket_to_ssh, force_close_session_tunnel

router = APIRouter(prefix="/api/v1", tags=["public"])


@router.get("/health")
async def health() -> dict[str, str]:
    return {"status": "ok", "service": "hayv-vpn-control-plane"}


@router.post("/auth/device", response_model=DeviceAuthResponse)
async def register_device_token(
    body: DeviceAuthRequest,
    x_app_enrollment_key: str | None = Header(default=None),
) -> DeviceAuthResponse:
    verify_enrollment_key(x_app_enrollment_key)
    token, expires_ms = issue_client_token(body.device_hash)
    return DeviceAuthResponse(client_token=token, expires_at_epoch_ms=expires_ms)


@router.get("/servers", response_model=ServerListResponse)
async def list_servers(db: AsyncSession = Depends(get_db)) -> ServerListResponse:
    rows = (
        await db.execute(
            select(SshServer).where(SshServer.is_enabled.is_(True)).order_by(SshServer.id)
        )
    ).scalars().all()
    public_list = [server_to_public(s) for s in rows]
    online_count = sum(1 for s in public_list if s.status == "online")
    return ServerListResponse(
        servers=public_list,
        total=len(public_list),
        online_count=online_count,
    )


@router.post("/sessions/reserve", response_model=SessionReservationResponse)
async def reserve_session(
    body: ReserveSessionRequest,
    auth: AuthenticatedClient = Depends(require_client_auth),
    db: AsyncSession = Depends(get_db),
) -> SessionReservationResponse:
    if auth.device_hash != body.device_hash:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Device identity mismatch")
    return await reserve_server_atomically(db, body.server_id, body.device_hash)


@router.post("/smart-connect/reserve", response_model=SessionReservationResponse)
async def smart_connect_reserve(
    body: SmartConnectRequest,
    auth: AuthenticatedClient = Depends(require_client_auth),
    db: AsyncSession = Depends(get_db),
) -> SessionReservationResponse:
    if auth.device_hash != body.device_hash:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Device identity mismatch")
    return await reserve_smart_connect(db, body.device_hash, body.exclude_server_ids)


@router.post("/sessions/{session_id}/heartbeat", response_model=SessionActionResponse)
async def heartbeat_session(
    session_id: str,
    auth: AuthenticatedClient = Depends(require_session_or_client_auth),
    db: AsyncSession = Depends(get_db),
) -> SessionActionResponse:
    sess = await db.get(VpnSession, session_id)
    if sess is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")
    if sess.device_hash != auth.device_hash:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Not authorized for this session")
    if sess.status != "active":
        raise HTTPException(status_code=status.HTTP_410_GONE, detail="Session is no longer active")

    now = datetime.now(timezone.utc)
    if sess.expires_at.replace(tzinfo=timezone.utc) <= now:
        srv = await db.get(SshServer, sess.server_id)
        if srv is not None:
            await reconcile_server_sessions(db, srv, now)
        else:
            sess.status = "expired"
            sess.released_at = now
        await db.commit()
        await force_close_session_tunnel(session_id, reason="Session expired", code=4408)
        raise HTTPException(status_code=status.HTTP_410_GONE, detail="Session expired")

    sess.last_heartbeat_at = now
    sess.expires_at = now + timedelta(seconds=settings.session_ttl_seconds)
    await db.commit()
    return SessionActionResponse(
        session_id=sess.id,
        status="active",
        expires_at_epoch_ms=int(sess.expires_at.timestamp() * 1000),
    )


@router.post("/sessions/{session_id}/release", response_model=SessionActionResponse)
async def release_session(
    session_id: str,
    auth: AuthenticatedClient = Depends(require_session_or_client_auth),
    db: AsyncSession = Depends(get_db),
) -> SessionActionResponse:
    sess = await db.get(VpnSession, session_id)
    if sess is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")
    if sess.device_hash != auth.device_hash:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Not authorized for this session")
    if sess.status == "active":
        now = datetime.now(timezone.utc)
        sess.status = "released"
        sess.released_at = now
        srv = await db.get(SshServer, sess.server_id)
        if srv is not None:
            await reconcile_server_sessions(db, srv, now)
        await db.commit()
    await force_close_session_tunnel(session_id, reason="Session released", code=4400)
    return SessionActionResponse(session_id=sess.id, status=sess.status)


@router.websocket("/sessions/{session_id}/tunnel")
async def session_tunnel_ws(
    websocket: WebSocket,
    session_id: str,
) -> None:
    from app.database import AsyncSessionLocal

    auth_header = websocket.headers.get("authorization")
    try:
        auth = require_session_or_client_auth(session_id=session_id, authorization=auth_header)
    except HTTPException:
        await websocket.close(code=4401, reason="Unauthorized")
        return

    async with AsyncSessionLocal() as db:
        sess = await db.get(VpnSession, session_id)
        now = datetime.now(timezone.utc)
        if (
            sess is None
            or sess.device_hash != auth.device_hash
            or sess.status != "active"
            or sess.expires_at.replace(tzinfo=timezone.utc) <= now
        ):
            await websocket.close(code=4403, reason="Invalid or expired session")
            return

        srv = await db.get(SshServer, sess.server_id)
        if srv is None or not srv.is_enabled:
            await websocket.close(code=4404, reason="Server unavailable")
            return
        db.expunge(srv)

    await websocket.accept()
    await bridge_websocket_to_ssh(websocket, srv, session_id=session_id)
