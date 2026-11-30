import asyncio
import base64
import hashlib
import os
import struct
import threading
from datetime import datetime, timedelta, timezone
from unittest.mock import patch

import asyncssh
import pytest
from fastapi.testclient import TestClient
from httpx import ASGITransport, AsyncClient
from starlette.websockets import WebSocketDisconnect

os.environ["HAYV_ENV"] = "test"
os.environ["DATABASE_URL"] = "sqlite+aiosqlite:///./test_hayv.db"
os.environ["ADMIN_API_TOKEN"] = "test-admin-token-123456"
os.environ["CLIENT_TOKEN_SECRET"] = "test-client-hmac-secret-456789"
os.environ["CREDENTIAL_ENCRYPTION_KEY"] = "test-credential-encryption-key-987654"
os.environ["CLIENT_ENROLLMENT_KEY"] = "test-client-enrollment-key-654321"
os.environ["SESSION_WATCHDOG_INTERVAL_SECONDS"] = "0.1"

from app import auth, crypto  # noqa: E402
from app.config import Settings, settings  # noqa: E402
from app.database import AsyncSessionLocal, engine, init_db  # noqa: E402
from app.main import app  # noqa: E402
from app.models import Base, SshServer, VpnSession  # noqa: E402
from app.ssh_gateway import FRAME_PING, FRAME_PONG, _PinnedHostKeyClient  # noqa: E402


@pytest.fixture(autouse=True)
async def setup_db():
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.drop_all)
    await init_db()
    yield
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.drop_all)
    if os.path.exists("test_hayv.db"):
        os.remove("test_hayv.db")


async def _register_device(client: AsyncClient, device_hash: str) -> dict[str, str]:
    r = await client.post(
        "/api/v1/auth/device",
        headers={"X-App-Enrollment-Key": os.environ["CLIENT_ENROLLMENT_KEY"]},
        json={"device_hash": device_hash},
    )
    assert r.status_code == 200
    return {"Authorization": f"Bearer {r.json()['client_token']}"}


def test_missing_persistent_secrets_rejected():
    for missing_field in (
        "credential_encryption_key",
        "client_token_secret",
        "admin_api_token",
        "client_enrollment_key",
    ):
        kwargs = {
            "credential_encryption_key": "a" * 32,
            "client_token_secret": "b" * 32,
            "admin_api_token": "c" * 32,
            "client_enrollment_key": "d" * 32,
        }
        kwargs[missing_field] = ""
        cfg = Settings(_env_file=None, **kwargs)
        with pytest.raises(RuntimeError):
            cfg.validate_required_secrets()

    orig_enc = settings.credential_encryption_key
    orig_hmac = settings.client_token_secret
    try:
        settings.credential_encryption_key = ""
        with pytest.raises(RuntimeError):
            crypto.encrypt_secret("payload")
        settings.client_token_secret = ""
        with pytest.raises(RuntimeError):
            auth.issue_client_token("device-hash-00000001")
    finally:
        settings.credential_encryption_key = orig_enc
        settings.client_token_secret = orig_hmac


@pytest.mark.asyncio
async def test_enrollment_key_required_for_device_registration():
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="https://test") as client:
        r_missing = await client.post("/api/v1/auth/device", json={"device_hash": "device-hash-00000001"})
        assert r_missing.status_code == 401

        r_wrong = await client.post(
            "/api/v1/auth/device",
            headers={"X-App-Enrollment-Key": "wrong-enrollment-key-value"},
            json={"device_hash": "device-hash-00000001"},
        )
        assert r_wrong.status_code == 403

        r_ok = await client.post(
            "/api/v1/auth/device",
            headers={"X-App-Enrollment-Key": os.environ["CLIENT_ENROLLMENT_KEY"]},
            json={"device_hash": "device-hash-00000001"},
        )
        assert r_ok.status_code == 200
        assert "client_token" in r_ok.json()


@pytest.mark.asyncio
async def test_auth_credential_isolation_and_concurrent_capacity():
    transport = ASGITransport(app=app)
    async with AsyncClient(transport=transport, base_url="https://test") as client:
        assert (await client.get("/api/v1/admin/overview")).status_code == 401
        assert (
            await client.post(
                "/api/v1/sessions/reserve",
                json={"server_id": "de-test-1", "device_hash": "device-hash-00000001"},
            )
        ).status_code == 401

        admin_headers = {"Authorization": f"Bearer {os.environ['ADMIN_API_TOKEN']}"}
        r_create = await client.post(
            "/api/v1/admin/servers",
            headers=admin_headers,
            json={
                "id": "de-test-1",
                "name": "Frankfurt Test",
                "country_code": "DE",
                "country_name_en": "Germany",
                "country_name_fa": "آلمان",
                "region": "EU",
                "host": "198.51.100.10",
                "ssh_port": 22,
                "ssh_username": "hayv_tunnel",
                "ssh_password": "secret-ssh-password",
                "ssh_host_fingerprint": "SHA256:47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU",
                "max_sessions": 5,
            },
        )
        assert r_create.status_code == 201
        assert "secret-ssh-password" not in r_create.text

        async with AsyncSessionLocal() as db:
            srv = await db.get(SshServer, "de-test-1")
            srv.status = "online"
            srv.latency_ms = 25
            await db.commit()

        r_list = await client.get("/api/v1/servers")
        assert r_list.status_code == 200
        assert "secret-ssh-password" not in r_list.text
        assert "198.51.100.10" not in r_list.text
        assert "hayv_tunnel" not in r_list.text

        device_headers = [
            (f"device-hash-{i:012d}", await _register_device(client, f"device-hash-{i:012d}"))
            for i in range(12)
        ]

        async def try_reserve(dev_hash: str, hdr: dict[str, str]):
            return await client.post(
                "/api/v1/sessions/reserve",
                headers=hdr,
                json={"server_id": "de-test-1", "device_hash": dev_hash},
            )

        responses = await asyncio.gather(*(try_reserve(dh, hdr) for dh, hdr in device_headers))
        succeeded = [r for r in responses if r.status_code == 200]
        conflicts = [r for r in responses if r.status_code == 409]
        assert len(succeeded) == 5
        assert len(conflicts) == 7

        first_res = succeeded[0].json()
        assert "ssh_password" not in first_res
        assert "ssh_private_key" not in first_res
        assert "ssh_username" not in first_res
        assert "198.51.100.10" not in succeeded[0].text
        assert first_res["tunnel_ws_path"] == f"api/v1/sessions/{first_res['session_id']}/tunnel"

        attacker_hdr = device_headers[11][1]
        sid = first_res["session_id"]
        assert (await client.post(f"/api/v1/sessions/{sid}/heartbeat", headers=attacker_hdr)).status_code == 403
        assert (await client.post(f"/api/v1/sessions/{sid}/release", headers=attacker_hdr)).status_code == 403

        sess_hdr = {"Authorization": f"Bearer {first_res['session_token']}"}
        assert (await client.post(f"/api/v1/sessions/{sid}/heartbeat", headers=sess_hdr)).status_code == 200
        assert (await client.post(f"/api/v1/sessions/{sid}/release", headers=sess_hdr)).status_code == 200

        smart_dev, smart_hdr = device_headers[10]
        r_smart = await client.post(
            "/api/v1/smart-connect/reserve",
            headers=smart_hdr,
            json={"device_hash": smart_dev, "exclude_server_ids": []},
        )
        assert r_smart.status_code == 200

        async with AsyncSessionLocal() as db:
            expired_sess = await db.get(VpnSession, r_smart.json()["session_id"])
            expired_sess.expires_at = datetime.now(timezone.utc) - timedelta(seconds=10)
            await db.commit()

        reclaim_dev, reclaim_hdr = device_headers[11]
        r_reclaim = await client.post(
            "/api/v1/sessions/reserve",
            headers=reclaim_hdr,
            json={"server_id": "de-test-1", "device_hash": reclaim_dev},
        )
        assert r_reclaim.status_code == 200


class _FakeSshConnection:
    def __init__(self) -> None:
        self.closed = False

    def close(self) -> None:
        self.closed = True

    async def wait_closed(self) -> None:
        return None


def test_active_websocket_tunnel_closes_on_revocation_and_expiry():
    fake_conns: list[_FakeSshConnection] = []

    async def fake_create_connection(*args, **kwargs):
        conn = _FakeSshConnection()
        fake_conns.append(conn)
        return conn, None

    admin_headers = {"Authorization": f"Bearer {os.environ['ADMIN_API_TOKEN']}"}
    enroll_headers = {"X-App-Enrollment-Key": os.environ["CLIENT_ENROLLMENT_KEY"]}

    with patch("app.ssh_gateway.asyncssh.create_connection", side_effect=fake_create_connection):
        with TestClient(app) as client:
            r_srv = client.post(
                "/api/v1/admin/servers",
                headers=admin_headers,
                json={
                    "id": "nl-ws-1",
                    "name": "Amsterdam WS Test",
                    "country_code": "NL",
                    "country_name_en": "Netherlands",
                    "country_name_fa": "هلند",
                    "region": "EU",
                    "host": "198.51.100.20",
                    "ssh_port": 22,
                    "ssh_username": "hayv_ws",
                    "ssh_password": "ws-test-password",
                    "ssh_host_fingerprint": "SHA256:47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU",
                    "max_sessions": 5,
                },
            )
            assert r_srv.status_code == 201

            async def _mark_online():
                async with AsyncSessionLocal() as db:
                    s = await db.get(SshServer, "nl-ws-1")
                    s.status = "online"
                    await db.commit()

            asyncio.run(_mark_online())

            tok = client.post(
                "/api/v1/auth/device",
                headers=enroll_headers,
                json={"device_hash": "device-ws-test-0001"},
            ).json()["client_token"]
            cli_headers = {"Authorization": f"Bearer {tok}"}

            # Case A: Admin revokes active WebSocket session -> closes immediately
            res1 = client.post(
                "/api/v1/sessions/reserve",
                headers=cli_headers,
                json={"server_id": "nl-ws-1", "device_hash": "device-ws-test-0001"},
            ).json()
            sid1 = res1["session_id"]
            ws_hdr1 = {"Authorization": f"Bearer {res1['session_token']}"}

            with client.websocket_connect(f"/api/v1/sessions/{sid1}/tunnel", headers=ws_hdr1) as ws:
                ping = bytes([FRAME_PING]) + struct.pack(">Q", 123456)
                ws.send_bytes(ping)
                pong = ws.receive_bytes()
                assert pong[0] == FRAME_PONG

                rev_resp = client.post(f"/api/v1/admin/sessions/{sid1}/revoke", headers=admin_headers)
                assert rev_resp.status_code == 200

                with pytest.raises(WebSocketDisconnect) as exc:
                    ws.receive_bytes()
                assert exc.value.code == 4403
            assert fake_conns[-1].closed is True

            # Case B: Session lease expires while WebSocket is open -> watchdog closes SSH & WS
            res2 = client.post(
                "/api/v1/sessions/reserve",
                headers=cli_headers,
                json={"server_id": "nl-ws-1", "device_hash": "device-ws-test-0001"},
            ).json()
            sid2 = res2["session_id"]
            ws_hdr2 = {"Authorization": f"Bearer {res2['session_token']}"}

            with client.websocket_connect(f"/api/v1/sessions/{sid2}/tunnel", headers=ws_hdr2) as ws:
                ws.send_bytes(bytes([FRAME_PING]) + struct.pack(">Q", 654321))
                assert ws.receive_bytes()[0] == FRAME_PONG

                def _expire_in_thread():
                    async def _do_expire():
                        await asyncio.sleep(0.15)
                        async with AsyncSessionLocal() as db:
                            row = await db.get(VpnSession, sid2)
                            row.expires_at = datetime.now(timezone.utc) - timedelta(seconds=5)
                            await db.commit()
                    asyncio.run(_do_expire())

                t = threading.Thread(target=_expire_in_thread, daemon=True)
                t.start()

                with pytest.raises(WebSocketDisconnect) as exc:
                    ws.receive_bytes()
                assert exc.value.code == 4408
                t.join(timeout=2)
            assert fake_conns[-1].closed is True


@pytest.mark.asyncio
async def test_ssh_host_key_pinning_real_asyncssh_handshake():
    host_key = asyncssh.generate_private_key("ssh-ed25519")
    digest = hashlib.sha256(host_key.get_ssh_public_key()).digest()
    pinned_fp = "SHA256:" + base64.b64encode(digest).decode("ascii").rstrip("=")
    wrong_fp = "SHA256:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

    class _LoopbackSshServer(asyncssh.SSHServer):
        def begin_auth(self, username: str) -> bool:
            return False

    server = await asyncssh.listen(
        "127.0.0.1",
        0,
        server_factory=_LoopbackSshServer,
        server_host_keys=[host_key],
    )
    port = server.sockets[0].getsockname()[1]

    try:
        with pytest.raises(asyncssh.HostKeyNotVerifiable):
            await asyncssh.create_connection(
                lambda: _PinnedHostKeyClient(wrong_fp),
                host="127.0.0.1",
                port=port,
                username="testuser",
                known_hosts=(),
            )

        conn, _ = await asyncssh.create_connection(
            lambda: _PinnedHostKeyClient(pinned_fp),
            host="127.0.0.1",
            port=port,
            username="testuser",
            known_hosts=(),
        )
        conn.close()
        await conn.wait_closed()
    finally:
        server.close()
        await server.wait_closed()
