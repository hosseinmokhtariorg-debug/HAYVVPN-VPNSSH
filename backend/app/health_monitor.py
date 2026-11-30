import asyncio
import time
from datetime import datetime, timezone
from sqlalchemy import and_, select

from app.config import settings
from app.database import AsyncSessionLocal
from app.models import SshServer, VpnSession


async def probe_ssh_tcp(host: str, port: int, timeout: float = 4.0) -> int | None:
    if not host:
        return None
    start = time.perf_counter()
    try:
        reader, writer = await asyncio.wait_for(asyncio.open_connection(host, port), timeout=timeout)
        # Verify SSH-2.0 banner without requiring root or auth
        banner = await asyncio.wait_for(reader.readline(), timeout=2.0)
        writer.close()
        await writer.wait_closed()
        if not banner.startswith(b"SSH-"):
            return None
        return max(1, int((time.perf_counter() - start) * 1000))
    except Exception:
        return None


async def run_health_and_expiry_pass() -> None:
    now = datetime.now(timezone.utc)
    async with AsyncSessionLocal() as db:
        # 1. Expire timed-out sessions globally
        stale = (
            await db.execute(
                select(VpnSession).where(
                    and_(VpnSession.status == "active", VpnSession.expires_at <= now)
                )
            )
        ).scalars().all()
        if stale:
            counts: dict[str, int] = {}
            for sess in stale:
                sess.status = "expired"
                sess.released_at = now
                counts[sess.server_id] = counts.get(sess.server_id, 0) + 1
            for sid, dec in counts.items():
                srv = await db.get(SshServer, sid)
                if srv is not None:
                    srv.active_sessions = max(0, srv.active_sessions - dec)

        # 2. Probe provisioned SSH nodes concurrently
        servers = (await db.execute(select(SshServer).where(SshServer.host != ""))).scalars().all()
        if servers:
            results = await asyncio.gather(
                *(probe_ssh_tcp(s.host, s.ssh_port) for s in servers),
                return_exceptions=True,
            )
            for srv, rtt in zip(servers, results):
                srv.last_health_check_at = now
                if isinstance(rtt, int):
                    srv.latency_ms = rtt
                    srv.reliability_score = min(1.0, srv.reliability_score * 0.9 + 0.1)
                    srv.status = "degraded" if rtt >= 180 else "online"
                else:
                    srv.reliability_score = max(0.0, srv.reliability_score * 0.8)
                    srv.status = "offline"
        await db.commit()


async def health_monitor_loop(stop_event: asyncio.Event) -> None:
    while not stop_event.is_set():
        try:
            await run_health_and_expiry_pass()
        except Exception:
            pass
        try:
            await asyncio.wait_for(stop_event.wait(), timeout=settings.health_probe_interval_seconds)
        except asyncio.TimeoutError:
            continue
