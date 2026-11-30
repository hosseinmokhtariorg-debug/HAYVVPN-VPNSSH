import asyncio
from contextlib import asynccontextmanager
from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware

from app.config import settings
from app.database import AsyncSessionLocal, init_db
from app.health_monitor import health_monitor_loop
from app.routers import admin, public
from app.seed import seed_planned_servers


@asynccontextmanager
async def lifespan(_: FastAPI):
    settings.validate_required_secrets()
    await init_db()
    async with AsyncSessionLocal() as db:
        await seed_planned_servers(db)
    stop_event = asyncio.Event()
    monitor_task = asyncio.create_task(health_monitor_loop(stop_event))
    try:
        yield
    finally:
        stop_event.set()
        await monitor_task


app = FastAPI(
    title="HAYV VPN Control Plane",
    version="1.4.1",
    lifespan=lifespan,
)

origins = [o.strip() for o in settings.allowed_origins.split(",") if o.strip()]
if origins:
    app.add_middleware(
        CORSMiddleware,
        allow_origins=origins,
        allow_methods=["GET", "POST", "PATCH", "DELETE"],
        allow_headers=["Authorization", "Content-Type"],
    )

app.include_router(public.router)
app.include_router(admin.router)
