import asyncio
import uuid
from datetime import datetime, timedelta, timezone
from fastapi import HTTPException, status
from sqlalchemy import and_, func, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.auth import issue_session_token
from app.config import settings
from app.models import SshServer, VpnSession
from app.schemas import ServerAdminOut, ServerPublicOut, SessionReservationResponse

_server_locks: dict[str, asyncio.Lock] = {}


def _lock_for_server(server_id: str) -> asyncio.Lock:
    lock = _server_locks.get(server_id)
    if lock is None:
        lock = asyncio.Lock()
        _server_locks[server_id] = lock
    return lock


def server_to_public(srv: SshServer) -> ServerPublicOut:
    remaining = max(0, srv.max_sessions - srv.active_sessions)
    effective_status = srv.status
    if not srv.is_enabled or not srv.host or not srv.ssh_host_fingerprint:
        effective_status = "offline"
    elif remaining <= 0:
        effective_status = "full"
    return ServerPublicOut(
        id=srv.id,
        name=srv.name,
        country_code=srv.country_code,
        country_name_en=srv.country_name_en,
        country_name_fa=srv.country_name_fa,
        region=srv.region,
        max_sessions=srv.max_sessions,
        active_sessions=srv.active_sessions,
        remaining_capacity=remaining,
        latency_ms=srv.latency_ms,
        reliability_score=srv.reliability_score,
        status=effective_status,
        is_enabled=srv.is_enabled,
    )


def server_to_admin(srv: SshServer) -> ServerAdminOut:
    pub = server_to_public(srv)
    return ServerAdminOut(
        **pub.model_dump(),
        host=srv.host,
        ssh_port=srv.ssh_port,
        ssh_username=srv.ssh_username,
        has_fingerprint=bool(srv.ssh_host_fingerprint and srv.ssh_host_fingerprint.strip()),
    )


def score_server(srv: SshServer) -> float:
    if not srv.is_enabled or not srv.host or not srv.ssh_host_fingerprint or srv.status == "offline":
        return 0.0
    remaining = max(0, srv.max_sessions - srv.active_sessions)
    if remaining <= 0:
        return 0.0
    status_weight = 1.0 if srv.status == "online" else 0.55
    latency = max(5, min(1000, srv.latency_ms or 120))
    latency_score = 1.0 / (1.0 + (latency / 75.0))
    load_ratio = min(1.0, srv.active_sessions / max(1, srv.max_sessions))
    capacity_score = 1.0 - load_ratio
    reliability = max(0.0, min(1.0, srv.reliability_score))
    return status_weight * (
        0.40 * latency_score
        + 0.30 * reliability
        + 0.25 * capacity_score
        + 0.05 * (min(5, remaining) / 5.0)
    )


async def reconcile_server_sessions(db: AsyncSession, server: SshServer, now: datetime) -> int:
    stale_q = await db.execute(
        select(VpnSession).where(
            and_(
                VpnSession.server_id == server.id,
                VpnSession.status == "active",
                VpnSession.expires_at <= now,
            )
        )
    )
    for row in stale_q.scalars().all():
        row.status = "expired"
        row.released_at = now

    active_count_q = await db.execute(
        select(func.count(VpnSession.id)).where(
            and_(
                VpnSession.server_id == server.id,
                VpnSession.status == "active",
                VpnSession.expires_at > now,
            )
        )
    )
    active_count = int(active_count_q.scalar_one() or 0)
    server.active_sessions = active_count
    return active_count


async def reserve_server_atomically(
    db: AsyncSession,
    server_id: str,
    device_hash: str,
) -> SessionReservationResponse:
    async with _lock_for_server(server_id):
        now = datetime.now(timezone.utc)
        stmt = select(SshServer).where(SshServer.id == server_id).with_for_update()
        result = await db.execute(stmt)
        server = result.scalar_one_or_none()
        if server is None:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Server not found")
        if not server.is_enabled or not server.host or not server.ssh_username:
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="Server is not provisioned")
        if not server.ssh_host_fingerprint or not server.ssh_host_fingerprint.strip():
            raise HTTPException(
                status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
                detail="Server SSH host key fingerprint is not pinned",
            )
        if server.status == "offline":
            raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="Server is offline")

        active_count = await reconcile_server_sessions(db, server, now)
        if active_count >= server.max_sessions:
            await db.commit()
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Server capacity reached")

        # Release any stale/prior active session held by the exact same device
        existing_same_device = (
            await db.execute(
                select(VpnSession).where(
                    and_(
                        VpnSession.device_hash == device_hash,
                        VpnSession.status == "active",
                    )
                )
            )
        ).scalars().all()
        superseded_session_ids: list[str] = []
        for prev in existing_same_device:
            prev.status = "released"
            prev.released_at = now
            superseded_session_ids.append(prev.id)
            if prev.server_id == server.id:
                active_count = max(0, active_count - 1)
            else:
                other = await db.get(SshServer, prev.server_id)
                if other is not None:
                    other.active_sessions = max(0, other.active_sessions - 1)

        expires_at = now + timedelta(seconds=settings.session_ttl_seconds)
        expires_epoch_sec = int(expires_at.timestamp())
        session_id = str(uuid.uuid4())
        session_token = issue_session_token(session_id, device_hash, expires_epoch_sec)

        vpn_session = VpnSession(
            id=session_id,
            server_id=server.id,
            device_hash=device_hash,
            status="active",
            reserved_at=now,
            last_heartbeat_at=now,
            expires_at=expires_at,
        )
        db.add(vpn_session)
        server.active_sessions = active_count + 1
        await db.commit()
        await db.refresh(server)

        if superseded_session_ids:
            from app.ssh_gateway import force_close_session_tunnel
            for old_sid in superseded_session_ids:
                await force_close_session_tunnel(old_sid, reason="Session replaced", code=4409)

        return SessionReservationResponse(
            session_id=session_id,
            session_token=session_token,
            tunnel_ws_path=f"api/v1/sessions/{session_id}/tunnel",
            server=server_to_public(server),
            expires_at_epoch_ms=expires_epoch_sec * 1000,
        )


async def reserve_smart_connect(
    db: AsyncSession,
    device_hash: str,
    exclude_server_ids: list[str],
) -> SessionReservationResponse:
    rows = (await db.execute(select(SshServer).where(SshServer.is_enabled.is_(True)))).scalars().all()
    candidates = [
        s for s in rows
        if s.id not in exclude_server_ids and score_server(s) > 0.0
    ]
    candidates.sort(key=score_server, reverse=True)
    if not candidates:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="No eligible servers available")

    for candidate in candidates:
        try:
            return await reserve_server_atomically(db, candidate.id, device_hash)
        except HTTPException as exc:
            await db.rollback()
            if exc.status_code in (status.HTTP_409_CONFLICT, status.HTTP_503_SERVICE_UNAVAILABLE):
                continue
            raise
    raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="All eligible servers at capacity")
