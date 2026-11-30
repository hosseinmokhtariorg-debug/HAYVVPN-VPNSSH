from pydantic import BaseModel, Field


class DeviceAuthRequest(BaseModel):
    device_hash: str = Field(min_length=16, max_length=128)


class DeviceAuthResponse(BaseModel):
    client_token: str
    expires_at_epoch_ms: int


class ServerPublicOut(BaseModel):
    id: str
    name: str
    country_code: str
    country_name_en: str
    country_name_fa: str
    region: str
    max_sessions: int
    active_sessions: int
    remaining_capacity: int
    latency_ms: int | None
    reliability_score: float
    status: str
    is_enabled: bool


class ServerAdminOut(ServerPublicOut):
    host: str
    ssh_port: int
    ssh_username: str
    has_fingerprint: bool


class ServerListResponse(BaseModel):
    servers: list[ServerPublicOut]
    total: int
    online_count: int


class AdminServerListResponse(BaseModel):
    servers: list[ServerAdminOut]
    total: int
    online_count: int


class ReserveSessionRequest(BaseModel):
    server_id: str = Field(min_length=1, max_length=64)
    device_hash: str = Field(min_length=16, max_length=128)


class SmartConnectRequest(BaseModel):
    device_hash: str = Field(min_length=16, max_length=128)
    exclude_server_ids: list[str] = Field(default_factory=list)


class SessionReservationResponse(BaseModel):
    session_id: str
    session_token: str
    tunnel_ws_path: str
    server: ServerPublicOut
    expires_at_epoch_ms: int


class SessionActionResponse(BaseModel):
    session_id: str
    status: str
    expires_at_epoch_ms: int | None = None


class AdminServerUpsert(BaseModel):
    id: str | None = Field(default=None, max_length=64)
    name: str = Field(min_length=2, max_length=120)
    country_code: str = Field(min_length=2, max_length=8)
    country_name_en: str = Field(min_length=2, max_length=80)
    country_name_fa: str = Field(min_length=2, max_length=80)
    region: str = Field(default="Custom", max_length=48)
    host: str = Field(min_length=1, max_length=255)
    ssh_port: int = Field(default=22, ge=1, le=65535)
    ssh_username: str = Field(min_length=1, max_length=120)
    ssh_password: str | None = None
    ssh_private_key: str | None = None
    ssh_host_fingerprint: str = Field(min_length=16, max_length=128)
    max_sessions: int = Field(default=5, ge=1, le=50)
    is_enabled: bool = True


class AdminOverviewResponse(BaseModel):
    total_servers: int
    online_servers: int
    active_sessions: int
    total_capacity: int


class AdminSessionOut(BaseModel):
    session_id: str
    server_id: str
    device_hash: str
    status: str
    expires_at_epoch_ms: int
