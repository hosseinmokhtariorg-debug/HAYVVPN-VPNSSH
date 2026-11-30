from datetime import datetime, timezone
from sqlalchemy import Boolean, DateTime, Float, ForeignKey, Integer, String, Text
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, relationship


def utc_now() -> datetime:
    return datetime.now(timezone.utc)


class Base(DeclarativeBase):
    pass


class SshServer(Base):
    __tablename__ = "ssh_servers"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    name: Mapped[str] = mapped_column(String(120), nullable=False)
    country_code: Mapped[str] = mapped_column(String(8), nullable=False)
    country_name_en: Mapped[str] = mapped_column(String(80), nullable=False)
    country_name_fa: Mapped[str] = mapped_column(String(80), nullable=False)
    region: Mapped[str] = mapped_column(String(48), nullable=False, default="Global")

    host: Mapped[str] = mapped_column(String(255), nullable=False, default="")
    ssh_port: Mapped[int] = mapped_column(Integer, nullable=False, default=22)
    ssh_username: Mapped[str] = mapped_column(String(120), nullable=False, default="")
    encrypted_password: Mapped[str | None] = mapped_column(Text, nullable=True)
    encrypted_private_key: Mapped[str | None] = mapped_column(Text, nullable=True)
    ssh_host_fingerprint: Mapped[str | None] = mapped_column(String(128), nullable=True)

    max_sessions: Mapped[int] = mapped_column(Integer, nullable=False, default=5)
    active_sessions: Mapped[int] = mapped_column(Integer, nullable=False, default=0)
    latency_ms: Mapped[int | None] = mapped_column(Integer, nullable=True)
    reliability_score: Mapped[float] = mapped_column(Float, nullable=False, default=0.98)
    status: Mapped[str] = mapped_column(String(24), nullable=False, default="offline")
    is_enabled: Mapped[bool] = mapped_column(Boolean, nullable=False, default=True)

    last_health_check_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utc_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utc_now, onupdate=utc_now)

    sessions: Mapped[list["VpnSession"]] = relationship(back_populates="server", cascade="all, delete-orphan")


class VpnSession(Base):
    __tablename__ = "vpn_sessions"

    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    server_id: Mapped[str] = mapped_column(ForeignKey("ssh_servers.id", ondelete="CASCADE"), index=True)
    device_hash: Mapped[str] = mapped_column(String(128), nullable=False, index=True)
    status: Mapped[str] = mapped_column(String(24), nullable=False, default="active")
    reserved_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utc_now)
    last_heartbeat_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=utc_now)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), nullable=False)
    released_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)

    server: Mapped[SshServer] = relationship(back_populates="sessions")
