import asyncio
import base64
import hashlib
import ipaddress
import secrets
import struct
from dataclasses import dataclass, field
from datetime import datetime, timezone

import asyncssh
from fastapi import WebSocket, WebSocketDisconnect

from app.config import settings
from app.crypto import decrypt_secret
from app.database import AsyncSessionLocal
from app.models import SshServer, VpnSession

FRAME_OPEN = 0x01
FRAME_OPEN_ACK = 0x02
FRAME_DATA = 0x03
FRAME_CLOSE = 0x04
FRAME_PING = 0x05
FRAME_PONG = 0x06


@dataclass
class ActiveTunnelHandle:
    session_id: str
    websocket: WebSocket
    ssh_conn: asyncssh.SSHClientConnection | None = None
    terminate_event: asyncio.Event = field(default_factory=asyncio.Event)
    close_code: int = 4403
    close_reason: str = "Session terminated"


_active_tunnels: dict[str, set[ActiveTunnelHandle]] = {}


def active_tunnel_count(session_id: str | None = None) -> int:
    if session_id is not None:
        return len(_active_tunnels.get(session_id, ()))
    return sum(len(handles) for handles in _active_tunnels.values())


async def force_close_session_tunnel(
    session_id: str,
    reason: str = "Session revoked or expired",
    code: int = 4403,
) -> int:
    handles = list(_active_tunnels.get(session_id, ()))
    for handle in handles:
        handle.close_code = code
        handle.close_reason = reason
        handle.terminate_event.set()
        if handle.ssh_conn is not None:
            try:
                handle.ssh_conn.close()
            except Exception:
                pass
        try:
            await handle.websocket.close(code=code, reason=reason)
        except Exception:
            pass
    return len(handles)


def _is_disallowed_target(host: str) -> bool:
    try:
        ip = ipaddress.ip_address(host)
        return (
            ip.is_loopback
            or ip.is_private
            or ip.is_link_local
            or ip.is_multicast
            or ip.is_reserved
            or ip.is_unspecified
        )
    except ValueError:
        lower = host.strip().lower()
        return lower in ("localhost", "ip6-localhost") or lower.endswith(".local")


def verify_ssh_host_key_fingerprint(key: asyncssh.SSHKey, expected_fingerprint: str) -> bool:
    expected = expected_fingerprint.strip()
    if not expected:
        return False
    digest = hashlib.sha256(key.get_ssh_public_key()).digest()
    actual_b64 = "SHA256:" + base64.b64encode(digest).decode("ascii").rstrip("=")
    actual_hex = digest.hex()
    return (
        secrets.compare_digest(actual_b64.lower(), expected.lower())
        or secrets.compare_digest(actual_hex.lower(), expected.removeprefix("SHA256:").lower())
    )


class _PinnedHostKeyClient(asyncssh.SSHClient):
    def __init__(self, expected_fingerprint: str) -> None:
        self._expected_fingerprint = expected_fingerprint

    def validate_host_public_key(self, host: str, addr: str, port: int, key: asyncssh.SSHKey) -> bool:
        return verify_ssh_host_key_fingerprint(key, self._expected_fingerprint)


@dataclass
class _MuxStream:
    writer: asyncssh.SSHWriter
    reader_task: asyncio.Task


async def bridge_websocket_to_ssh(
    websocket: WebSocket,
    server: SshServer,
    session_id: str,
) -> None:
    expected_fp = (server.ssh_host_fingerprint or "").strip()
    if not expected_fp:
        await websocket.close(code=4403, reason="SSH host fingerprint not pinned")
        return

    password = decrypt_secret(server.encrypted_password)
    private_key_pem = decrypt_secret(server.encrypted_private_key)
    client_keys = [asyncssh.import_private_key(private_key_pem)] if private_key_pem else None

    ssh_conn: asyncssh.SSHClientConnection | None = None
    streams: dict[int, _MuxStream] = {}
    ws_send_lock = asyncio.Lock()
    handle = ActiveTunnelHandle(session_id=session_id, websocket=websocket)
    _active_tunnels.setdefault(session_id, set()).add(handle)

    async def send_frame(frame: bytes) -> None:
        async with ws_send_lock:
            await websocket.send_bytes(frame)

    watchdog_task: asyncio.Task | None = None
    try:
        # Strict host key verification enforced via _PinnedHostKeyClient.validate_host_public_key
        ssh_conn, _ = await asyncssh.create_connection(
            lambda: _PinnedHostKeyClient(expected_fp),
            host=server.host,
            port=server.ssh_port,
            username=server.ssh_username,
            password=password,
            client_keys=client_keys,
            known_hosts=(),
            keepalive_interval=20,
            keepalive_count_max=3,
            connect_timeout=12,
        )
        handle.ssh_conn = ssh_conn
    except Exception:
        _active_tunnels.get(session_id, set()).discard(handle)
        if not _active_tunnels.get(session_id):
            _active_tunnels.pop(session_id, None)
        await websocket.close(code=4502, reason="Upstream SSH handshake failed")
        return
    finally:
        password = None
        private_key_pem = None
        client_keys = None

    async def session_watchdog() -> None:
        interval = max(0.05, float(settings.session_watchdog_interval_seconds))
        while not handle.terminate_event.is_set():
            await asyncio.sleep(interval)
            if handle.terminate_event.is_set():
                break
            now = datetime.now(timezone.utc)
            async with AsyncSessionLocal() as db:
                sess = await db.get(VpnSession, session_id)
                if sess is None or sess.status != "active":
                    await force_close_session_tunnel(
                        session_id,
                        reason="Session revoked or released",
                        code=4403,
                    )
                    break
                expires_at = sess.expires_at
                if expires_at.tzinfo is None:
                    expires_at = expires_at.replace(tzinfo=timezone.utc)
                if expires_at <= now:
                    sess.status = "expired"
                    sess.released_at = now
                    srv_row = await db.get(SshServer, sess.server_id)
                    if srv_row is not None:
                        srv_row.active_sessions = max(0, srv_row.active_sessions - 1)
                    await db.commit()
                    await force_close_session_tunnel(
                        session_id,
                        reason="Session lease expired",
                        code=4408,
                    )
                    break

    async def pipe_ssh_to_ws(stream_id: int, reader: asyncssh.SSHReader) -> None:
        try:
            while not handle.terminate_event.is_set():
                data = await reader.read(16384)
                if not data:
                    break
                header = struct.pack(">BI", FRAME_DATA, stream_id)
                await send_frame(header + data)
        except Exception:
            pass
        finally:
            streams.pop(stream_id, None)
            try:
                await send_frame(struct.pack(">BI", FRAME_CLOSE, stream_id))
            except Exception:
                pass

    watchdog_task = asyncio.create_task(session_watchdog())
    try:
        while not handle.terminate_event.is_set():
            raw = await websocket.receive_bytes()
            if handle.terminate_event.is_set():
                break
            if not raw:
                continue
            frame_type = raw[0]

            if frame_type == FRAME_PING and len(raw) >= 9:
                await send_frame(bytes([FRAME_PONG]) + raw[1:9])
                continue

            if len(raw) < 5:
                continue
            stream_id = struct.unpack(">I", raw[1:5])[0]

            if frame_type == FRAME_OPEN:
                if len(raw) < 8:
                    await send_frame(struct.pack(">BIB", FRAME_OPEN_ACK, stream_id, 0))
                    continue
                atyp = raw[5]
                pos = 6
                if atyp == 0x01 and len(raw) >= pos + 6:
                    dest_host = str(ipaddress.IPv4Address(raw[pos:pos + 4]))
                    pos += 4
                elif atyp == 0x04 and len(raw) >= pos + 18:
                    dest_host = str(ipaddress.IPv6Address(raw[pos:pos + 16]))
                    pos += 16
                elif atyp == 0x03 and len(raw) >= pos + 1:
                    dlen = raw[pos]
                    pos += 1
                    if len(raw) < pos + dlen + 2:
                        await send_frame(struct.pack(">BIB", FRAME_OPEN_ACK, stream_id, 0))
                        continue
                    dest_host = raw[pos:pos + dlen].decode("utf-8", errors="ignore")
                    pos += dlen
                else:
                    await send_frame(struct.pack(">BIB", FRAME_OPEN_ACK, stream_id, 0))
                    continue

                dest_port = struct.unpack(">H", raw[pos:pos + 2])[0]
                if _is_disallowed_target(dest_host):
                    await send_frame(struct.pack(">BIB", FRAME_OPEN_ACK, stream_id, 0))
                    continue

                try:
                    reader, writer = await asyncio.wait_for(
                        ssh_conn.open_connection(dest_host, dest_port),
                        timeout=10,
                    )
                    task = asyncio.create_task(pipe_ssh_to_ws(stream_id, reader))
                    streams[stream_id] = _MuxStream(writer=writer, reader_task=task)
                    await send_frame(struct.pack(">BIB", FRAME_OPEN_ACK, stream_id, 1))
                except Exception:
                    await send_frame(struct.pack(">BIB", FRAME_OPEN_ACK, stream_id, 0))

            elif frame_type == FRAME_DATA:
                stream = streams.get(stream_id)
                if stream is not None and len(raw) > 5:
                    try:
                        stream.writer.write(raw[5:])
                        await stream.writer.drain()
                    except Exception:
                        streams.pop(stream_id, None)
                        stream.reader_task.cancel()
                        await send_frame(struct.pack(">BI", FRAME_CLOSE, stream_id))

            elif frame_type == FRAME_CLOSE:
                stream = streams.pop(stream_id, None)
                if stream is not None:
                    try:
                        stream.writer.close()
                    except Exception:
                        pass
                    stream.reader_task.cancel()
    except (WebSocketDisconnect, asyncio.CancelledError, RuntimeError):
        pass
    finally:
        handle.terminate_event.set()
        if watchdog_task is not None:
            watchdog_task.cancel()
        for stream in list(streams.values()):
            try:
                stream.writer.close()
            except Exception:
                pass
            stream.reader_task.cancel()
        streams.clear()
        if ssh_conn is not None:
            try:
                ssh_conn.close()
                await ssh_conn.wait_closed()
            except Exception:
                pass
        _active_tunnels.get(session_id, set()).discard(handle)
        if not _active_tunnels.get(session_id):
            _active_tunnels.pop(session_id, None)
