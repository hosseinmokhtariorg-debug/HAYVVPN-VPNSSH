from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession
from app.models import SshServer

PLANNED_SERVERS = [
    ("de-fra-1", "Frankfurt Prime", "DE", "Germany", "آلمان", "EU-Central"),
    ("nl-ams-1", "Amsterdam Edge", "NL", "Netherlands", "هلند", "EU-West"),
    ("us-nyc-1", "New York Core", "US", "United States", "آمریکا", "US-East"),
    ("tr-ist-1", "Istanbul Gate", "TR", "Turkey", "ترکیه", "EU-South"),
    ("fi-hel-1", "Helsinki North", "FI", "Finland", "فنلاند", "EU-North"),
    ("jp-tyo-1", "Tokyo Pulse", "JP", "Japan", "ژاپن", "AP-East"),
    ("gb-lon-1", "London Shield", "GB", "United Kingdom", "انگلستان", "EU-West"),
    ("sg-sin-1", "Singapore Hub", "SG", "Singapore", "سنگاپور", "AP-South"),
    ("de-fra-2", "Frankfurt Vault", "DE", "Germany", "آلمان", "EU-Central"),
    ("de-ber-1", "Berlin Grid", "DE", "Germany", "آلمان", "EU-Central"),
    ("nl-ams-2", "Amsterdam Relay", "NL", "Netherlands", "هلند", "EU-West"),
    ("fr-par-1", "Paris Bastion", "FR", "France", "فرانسه", "EU-West"),
    ("ch-zrh-1", "Zurich Alpine", "CH", "Switzerland", "سوئیس", "EU-Central"),
    ("se-arn-1", "Stockholm Nordic", "SE", "Sweden", "سوئد", "EU-North"),
    ("no-osl-1", "Oslo Fjord", "NO", "Norway", "نروژ", "EU-North"),
    ("at-vie-1", "Vienna Bridge", "AT", "Austria", "اتریش", "EU-Central"),
    ("pl-waw-1", "Warsaw Link", "PL", "Poland", "لهستان", "EU-East"),
    ("it-mil-1", "Milan Axis", "IT", "Italy", "ایتالیا", "EU-South"),
    ("es-mad-1", "Madrid Crest", "ES", "Spain", "اسپانیا", "EU-South"),
    ("ie-dub-1", "Dublin Harbour", "IE", "Ireland", "ایرلند", "EU-West"),
    ("ro-buh-1", "Bucharest Route", "RO", "Romania", "رومانی", "EU-East"),
    ("us-ewr-1", "Newark Express", "US", "United States", "آمریکا", "US-East"),
    ("us-sjc-1", "Silicon Coast", "US", "United States", "آمریکا", "US-West"),
    ("us-lax-1", "Los Angeles Wave", "US", "United States", "آمریکا", "US-West"),
    ("us-dfw-1", "Dallas Central", "US", "United States", "آمریکا", "US-Central"),
    ("ca-yyz-1", "Toronto Maple", "CA", "Canada", "کانادا", "NA-East"),
    ("ca-yvr-1", "Vancouver Pacific", "CA", "Canada", "کانادا", "NA-West"),
    ("ae-dxb-1", "Dubai Nexus", "AE", "UAE", "امارات", "ME-Gulf"),
    ("tr-ank-1", "Ankara Relay", "TR", "Turkey", "ترکیه", "EU-South"),
    ("kr-icn-1", "Seoul Orbit", "KR", "South Korea", "کره جنوبی", "AP-East"),
    ("jp-osa-1", "Osaka Stream", "JP", "Japan", "ژاپن", "AP-East"),
    ("au-syd-1", "Sydney Horizon", "AU", "Australia", "استرالیا", "AP-Oceania"),
    ("in-bom-1", "Mumbai Gateway", "IN", "India", "هند", "AP-South"),
    ("br-gru-1", "Sao Paulo Mesh", "BR", "Brazil", "برزیل", "SA-East"),
    ("ee-tll-1", "Tallinn Cyber", "EE", "Estonia", "استونی", "EU-North"),
    ("cz-prg-1", "Prague Tower", "CZ", "Czechia", "جمهوری چک", "EU-Central"),
]


async def seed_planned_servers(db: AsyncSession) -> None:
    existing = await db.execute(select(SshServer.id).limit(1))
    if existing.first() is not None:
        return
    for sid, name, cc, en, fa, region in PLANNED_SERVERS:
        db.add(
            SshServer(
                id=sid,
                name=name,
                country_code=cc,
                country_name_en=en,
                country_name_fa=fa,
                region=region,
                host="",
                ssh_port=22,
                ssh_username="",
                max_sessions=5,
                active_sessions=0,
                status="offline",
                is_enabled=True,
            )
        )
    await db.commit()
