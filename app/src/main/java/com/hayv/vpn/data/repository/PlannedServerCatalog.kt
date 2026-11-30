package com.hayv.vpn.data.repository

import com.hayv.vpn.domain.model.ServerStatus
import com.hayv.vpn.domain.model.VpnServer

/**
 * Planned 36-server global registry metadata matching the official HAYV VPN catalog.
 * Note: This contains NO embedded SSH credentials, passwords, or private keys.
 * Real host endpoints, active capacity, and short-lived SSH leases are retrieved
 * exclusively from the owner's HTTPS FastAPI/PostgreSQL backend.
 */
object PlannedServerCatalog {

    val servers: List<VpnServer> = listOf(
        VpnServer("de-fra-1", "Frankfurt Prime", "DE", "Germany", "آلمان", "EU-Central", "", 22, 5, 0, null, 0.99, ServerStatus.OFFLINE),
        VpnServer("nl-ams-1", "Amsterdam Edge", "NL", "Netherlands", "هلند", "EU-West", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("us-nyc-1", "New York Core", "US", "United States", "آمریکا", "US-East", "", 22, 5, 0, null, 0.99, ServerStatus.OFFLINE),
        VpnServer("tr-ist-1", "Istanbul Gate", "TR", "Turkey", "ترکیه", "EU-South", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("fi-hel-1", "Helsinki North", "FI", "Finland", "فنلاند", "EU-North", "", 22, 5, 0, null, 0.99, ServerStatus.OFFLINE),
        VpnServer("jp-tyo-1", "Tokyo Pulse", "JP", "Japan", "ژاپن", "AP-East", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("gb-lon-1", "London Shield", "GB", "United Kingdom", "انگلستان", "EU-West", "", 22, 5, 0, null, 0.99, ServerStatus.OFFLINE),
        VpnServer("sg-sin-1", "Singapore Hub", "SG", "Singapore", "سنگاپور", "AP-South", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("de-fra-2", "Frankfurt Vault", "DE", "Germany", "آلمان", "EU-Central", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("de-ber-1", "Berlin Grid", "DE", "Germany", "آلمان", "EU-Central", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("nl-ams-2", "Amsterdam Relay", "NL", "Netherlands", "هلند", "EU-West", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("fr-par-1", "Paris Bastion", "FR", "France", "فرانسه", "EU-West", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("ch-zrh-1", "Zurich Alpine", "CH", "Switzerland", "سوئیس", "EU-Central", "", 22, 5, 0, null, 0.99, ServerStatus.OFFLINE),
        VpnServer("se-arn-1", "Stockholm Nordic", "SE", "Sweden", "سوئد", "EU-North", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("no-osl-1", "Oslo Fjord", "NO", "Norway", "نروژ", "EU-North", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("at-vie-1", "Vienna Bridge", "AT", "Austria", "اتریش", "EU-Central", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("pl-waw-1", "Warsaw Link", "PL", "Poland", "لهستان", "EU-East", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
        VpnServer("it-mil-1", "Milan Axis", "IT", "Italy", "ایتالیا", "EU-South", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
        VpnServer("es-mad-1", "Madrid Crest", "ES", "Spain", "اسپانیا", "EU-South", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
        VpnServer("ie-dub-1", "Dublin Harbour", "IE", "Ireland", "ایرلند", "EU-West", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("ro-buh-1", "Bucharest Route", "RO", "Romania", "رومانی", "EU-East", "", 22, 5, 0, null, 0.95, ServerStatus.OFFLINE),
        VpnServer("us-ewr-1", "Newark Express", "US", "United States", "آمریکا", "US-East", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("us-sjc-1", "Silicon Coast", "US", "United States", "آمریکا", "US-West", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("us-lax-1", "Los Angeles Wave", "US", "United States", "آمریکا", "US-West", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("us-dfw-1", "Dallas Central", "US", "United States", "آمریکا", "US-Central", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
        VpnServer("ca-yyz-1", "Toronto Maple", "CA", "Canada", "کانادا", "NA-East", "", 22, 5, 0, null, 0.98, ServerStatus.OFFLINE),
        VpnServer("ca-yvr-1", "Vancouver Pacific", "CA", "Canada", "کانادا", "NA-West", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("ae-dxb-1", "Dubai Nexus", "AE", "UAE", "امارات", "ME-Gulf", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("tr-ank-1", "Ankara Relay", "TR", "Turkey", "ترکیه", "EU-South", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
        VpnServer("kr-icn-1", "Seoul Orbit", "KR", "South Korea", "کره جنوبی", "AP-East", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("jp-osa-1", "Osaka Stream", "JP", "Japan", "ژاپن", "AP-East", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("au-syd-1", "Sydney Horizon", "AU", "Australia", "استرالیا", "AP-Oceania", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
        VpnServer("in-bom-1", "Mumbai Gateway", "IN", "India", "هند", "AP-South", "", 22, 5, 0, null, 0.95, ServerStatus.OFFLINE),
        VpnServer("br-gru-1", "Sao Paulo Mesh", "BR", "Brazil", "برزیل", "SA-East", "", 22, 5, 0, null, 0.94, ServerStatus.OFFLINE),
        VpnServer("ee-tll-1", "Tallinn Cyber", "EE", "Estonia", "استونی", "EU-North", "", 22, 5, 0, null, 0.97, ServerStatus.OFFLINE),
        VpnServer("cz-prg-1", "Prague Tower", "CZ", "Czechia", "جمهوری چک", "EU-Central", "", 22, 5, 0, null, 0.96, ServerStatus.OFFLINE),
    )
}
