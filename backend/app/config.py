from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    hayv_env: str = "production"
    database_url: str = "sqlite+aiosqlite:///./hayv_dev.db"
    credential_encryption_key: str = ""
    admin_api_token: str = ""
    client_token_secret: str = ""
    client_enrollment_key: str = ""
    allowed_origins: str = ""
    session_ttl_seconds: int = 90
    session_watchdog_interval_seconds: float = 2.0
    client_token_ttl_seconds: int = 86400 * 7
    health_probe_interval_seconds: int = 45
    default_max_sessions: int = 5

    def validate_required_secrets(self) -> None:
        required = {
            "CREDENTIAL_ENCRYPTION_KEY": self.credential_encryption_key.strip(),
            "CLIENT_TOKEN_SECRET": self.client_token_secret.strip(),
            "ADMIN_API_TOKEN": self.admin_api_token.strip(),
            "CLIENT_ENROLLMENT_KEY": self.client_enrollment_key.strip(),
        }
        missing = [k for k, v in required.items() if len(v) < 16 or "CHANGE_ME" in v.upper()]
        if missing:
            raise RuntimeError(
                "Missing or too-short required persistent backend secrets (>= 16 chars): "
                + ", ".join(missing)
            )


settings = Settings()
