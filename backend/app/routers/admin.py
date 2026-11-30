import re
from datetime import datetime, timezone
from fastapi import APIRouter, Depends, Header, HTTPException, Response, status
from fastapi.responses import HTMLResponse
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.capacity import reconcile_server_sessions, server_to_admin
from app.crypto import encrypt_secret, verify_admin_bearer
from app.database import get_db
from app.health_monitor import probe_ssh_tcp
from app.models import SshServer, VpnSession
from app.schemas import (
    AdminOverviewResponse,
    AdminServerListResponse,
    AdminServerUpsert,
    AdminSessionOut,
    ServerAdminOut,
)
from app.ssh_gateway import force_close_session_tunnel

router = APIRouter(tags=["admin"])


def require_admin(authorization: str | None = Header(default=None)) -> None:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Missing Bearer token")
    token = authorization[7:].strip()
    if not verify_admin_bearer(token):
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid admin token")


@router.get("/api/v1/admin/overview", response_model=AdminOverviewResponse, dependencies=[Depends(require_admin)])
async def admin_overview(db: AsyncSession = Depends(get_db)) -> AdminOverviewResponse:
    servers = (await db.execute(select(SshServer))).scalars().all()
    return AdminOverviewResponse(
        total_servers=len(servers),
        online_servers=sum(1 for s in servers if s.status == "online" and s.is_enabled),
        active_sessions=sum(s.active_sessions for s in servers),
        total_capacity=sum(s.max_sessions for s in servers if s.is_enabled),
    )


@router.get("/api/v1/admin/servers", response_model=AdminServerListResponse, dependencies=[Depends(require_admin)])
async def admin_list_servers(db: AsyncSession = Depends(get_db)) -> AdminServerListResponse:
    rows = (await db.execute(select(SshServer).order_by(SshServer.id))).scalars().all()
    items = [server_to_admin(s) for s in rows]
    return AdminServerListResponse(
        servers=items,
        total=len(items),
        online_count=sum(1 for i in items if i.status == "online"),
    )


@router.post("/api/v1/admin/servers", response_model=ServerAdminOut, status_code=201, dependencies=[Depends(require_admin)])
async def admin_create_server(
    body: AdminServerUpsert,
    db: AsyncSession = Depends(get_db),
) -> ServerAdminOut:
    slug = body.id or re.sub(r"[^a-z0-9-]+", "-", f"{body.country_code.lower()}-{body.name.lower()}").strip("-")[:48]
    existing = await db.get(SshServer, slug)
    if existing is not None:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Server ID already exists")

    rtt = await probe_ssh_tcp(body.host, body.ssh_port, timeout=2.5)
    srv = SshServer(
        id=slug,
        name=body.name,
        country_code=body.country_code.upper(),
        country_name_en=body.country_name_en,
        country_name_fa=body.country_name_fa,
        region=body.region,
        host=body.host,
        ssh_port=body.ssh_port,
        ssh_username=body.ssh_username,
        encrypted_password=encrypt_secret(body.ssh_password),
        encrypted_private_key=encrypt_secret(body.ssh_private_key),
        ssh_host_fingerprint=body.ssh_host_fingerprint.strip(),
        max_sessions=body.max_sessions,
        active_sessions=0,
        latency_ms=rtt,
        status="online" if rtt is not None else "offline",
        is_enabled=body.is_enabled,
    )
    db.add(srv)
    await db.commit()
    await db.refresh(srv)
    return server_to_admin(srv)


@router.patch("/api/v1/admin/servers/{server_id}", response_model=ServerAdminOut, dependencies=[Depends(require_admin)])
async def admin_update_server(
    server_id: str,
    body: AdminServerUpsert,
    db: AsyncSession = Depends(get_db),
) -> ServerAdminOut:
    srv = await db.get(SshServer, server_id)
    if srv is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Server not found")
    srv.name = body.name
    srv.country_code = body.country_code.upper()
    srv.country_name_en = body.country_name_en
    srv.country_name_fa = body.country_name_fa
    srv.region = body.region
    srv.host = body.host
    srv.ssh_port = body.ssh_port
    srv.ssh_username = body.ssh_username
    if body.ssh_password:
        srv.encrypted_password = encrypt_secret(body.ssh_password)
    if body.ssh_private_key:
        srv.encrypted_private_key = encrypt_secret(body.ssh_private_key)
    srv.ssh_host_fingerprint = body.ssh_host_fingerprint.strip()
    srv.max_sessions = body.max_sessions
    srv.is_enabled = body.is_enabled
    rtt = await probe_ssh_tcp(srv.host, srv.ssh_port, timeout=2.5)
    srv.latency_ms = rtt
    srv.status = "online" if rtt is not None else "offline"
    await db.commit()
    await db.refresh(srv)
    return server_to_admin(srv)


@router.delete("/api/v1/admin/servers/{server_id}", status_code=204, dependencies=[Depends(require_admin)])
async def admin_delete_server(server_id: str, db: AsyncSession = Depends(get_db)) -> Response:
    srv = await db.get(SshServer, server_id)
    if srv is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Server not found")
    active_sessions = (
        await db.execute(select(VpnSession.id).where(VpnSession.server_id == server_id, VpnSession.status == "active"))
    ).scalars().all()
    await db.delete(srv)
    await db.commit()
    for sid in active_sessions:
        await force_close_session_tunnel(sid, reason="Server removed by admin", code=4403)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/api/v1/admin/sessions", response_model=list[AdminSessionOut], dependencies=[Depends(require_admin)])
async def admin_list_sessions(db: AsyncSession = Depends(get_db)) -> list[AdminSessionOut]:
    rows = (
        await db.execute(select(VpnSession).where(VpnSession.status == "active").order_by(VpnSession.reserved_at.desc()))
    ).scalars().all()
    return [
        AdminSessionOut(
            session_id=r.id,
            server_id=r.server_id,
            device_hash=r.device_hash[:12] + "...",
            status=r.status,
            expires_at_epoch_ms=int(r.expires_at.timestamp() * 1000),
        )
        for r in rows
    ]


@router.post("/api/v1/admin/sessions/{session_id}/revoke", status_code=200, dependencies=[Depends(require_admin)])
async def admin_revoke_session(session_id: str, db: AsyncSession = Depends(get_db)) -> dict[str, str]:
    sess = await db.get(VpnSession, session_id)
    if sess is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Session not found")
    if sess.status == "active":
        now = datetime.now(timezone.utc)
        sess.status = "revoked"
        sess.released_at = now
        srv = await db.get(SshServer, sess.server_id)
        if srv is not None:
            await reconcile_server_sessions(db, srv, now)
        await db.commit()
    await force_close_session_tunnel(session_id, reason="Session revoked by admin", code=4403)
    return {"session_id": session_id, "status": sess.status}


@router.get("/admin", response_class=HTMLResponse)
async def admin_dashboard() -> HTMLResponse:
    html = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1" />
<title>HAYV VPN · Owner Admin</title>
<style>
  body { background:#060c1a; color:#f8fafc; font-family:system-ui,sans-serif; margin:0; padding:24px; }
  .wrap { max-width:960px; margin:0 auto; }
  .card { background:#0e172a; border:1px solid #1e2b48; border-radius:16px; padding:18px; margin-bottom:16px; }
  input, button { padding:10px 12px; border-radius:10px; border:1px solid #26385d; background:#091122; color:#f8fafc; }
  button { background:#2563eb; border:none; font-weight:600; cursor:pointer; }
  table { width:100%; border-collapse:collapse; margin-top:12px; }
  th, td { text-align:left; padding:10px; border-bottom:1px solid #1a2744; font-size:14px; }
</style>
</head>
<body>
<div class="wrap">
  <h2>HAYV VPN · Owner Control Plane</h2>
  <div class="card">
    <input id="tok" type="password" placeholder="Admin Bearer Token" style="width:300px" />
    <button onclick="loginAndLoad()">Connect</button>
    <span id="msg" style="margin-left:12px;color:#38bdf8;"></span>
  </div>
  <div class="card" id="ovCard" style="display:none">
    <div id="ovText"></div>
  </div>
  <div class="card" id="srvCard" style="display:none">
    <h3>Registered SSH Servers</h3>
    <table><thead><tr><th>ID</th><th>Name</th><th>Host</th><th>Pinned FP</th><th>Sessions</th><th>Latency</th><th>Status</th></tr></thead><tbody id="rows"></tbody></table>
  </div>
</div>
<script>
let adminToken = "";
async function api(path, opts={}) {
  const res = await fetch(path, { ...opts, headers: { ...(opts.headers||{}), "Authorization": "Bearer " + adminToken } });
  if (!res.ok) throw new Error("HTTP " + res.status);
  return res.status === 204 ? null : res.json();
}
async function loginAndLoad() {
  adminToken = document.getElementById("tok").value.trim();
  const msg = document.getElementById("msg");
  try {
    const ov = await api("/api/v1/admin/overview");
    const list = await api("/api/v1/admin/servers");
    document.getElementById("ovCard").style.display = "block";
    document.getElementById("srvCard").style.display = "block";
    document.getElementById("ovText").textContent = `Servers: ${ov.online_servers}/${ov.total_servers} online · Active sessions: ${ov.active_sessions}/${ov.total_capacity}`;
    const tbody = document.getElementById("rows");
    tbody.replaceChildren();
    for (const s of list.servers) {
      const tr = document.createElement("tr");
      for (const val of [s.id, `${s.country_code} · ${s.name}`, s.host || "(unconfigured)", s.has_fingerprint ? "Pinned" : "Missing", `${s.active_sessions}/${s.max_sessions}`, s.latency_ms ? `${s.latency_ms} ms` : "—", s.status]) {
        const td = document.createElement("td");
        td.textContent = String(val);
        tr.appendChild(td);
      }
      tbody.appendChild(tr);
    }
    msg.textContent = "Authenticated";
  } catch (e) {
    msg.textContent = e.message;
  }
}
</script>
</body>
</html>"""
    return HTMLResponse(content=html)
