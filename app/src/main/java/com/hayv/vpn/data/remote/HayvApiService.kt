package com.hayv.vpn.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface HayvApiService {

    @POST("api/v1/auth/device")
    suspend fun registerDevice(
        @Header("X-App-Enrollment-Key") enrollmentKey: String,
        @Body request: DeviceAuthRequestDto,
    ): DeviceAuthResponseDto

    @GET("api/v1/servers")
    suspend fun getServers(): ServerListResponseDto

    @POST("api/v1/sessions/reserve")
    suspend fun reserveSession(
        @Header("Authorization") bearerToken: String,
        @Body request: ReserveSessionRequestDto,
    ): SessionReservationResponseDto

    @POST("api/v1/smart-connect/reserve")
    suspend fun smartConnectReserve(
        @Header("Authorization") bearerToken: String,
        @Body request: SmartConnectRequestDto,
    ): SessionReservationResponseDto

    @POST("api/v1/sessions/{sessionId}/heartbeat")
    suspend fun heartbeatSession(
        @Header("Authorization") bearerToken: String,
        @Path("sessionId") sessionId: String,
    ): Response<SessionActionResponseDto>

    @POST("api/v1/sessions/{sessionId}/release")
    suspend fun releaseSession(
        @Header("Authorization") bearerToken: String,
        @Path("sessionId") sessionId: String,
    ): SessionActionResponseDto

    @GET("api/v1/admin/overview")
    suspend fun adminOverview(
        @Header("Authorization") bearerToken: String,
    ): AdminOverviewDto

    @GET("api/v1/admin/servers")
    suspend fun adminListServers(
        @Header("Authorization") bearerToken: String,
    ): ServerListResponseDto

    @POST("api/v1/admin/servers")
    suspend fun adminCreateServer(
        @Header("Authorization") bearerToken: String,
        @Body body: AdminServerUpsertDto,
    ): ServerDto

    @PATCH("api/v1/admin/servers/{serverId}")
    suspend fun adminUpdateServer(
        @Header("Authorization") bearerToken: String,
        @Path("serverId") serverId: String,
        @Body body: AdminServerUpsertDto,
    ): ServerDto

    @DELETE("api/v1/admin/servers/{serverId}")
    suspend fun adminDeleteServer(
        @Header("Authorization") bearerToken: String,
        @Path("serverId") serverId: String,
    )
}
