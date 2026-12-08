package com.dwixlabs.remotecontroller.core.network

import com.dwixlabs.remotecontroller.core.network.protocol.CommandRequestEnvelopeDto
import com.dwixlabs.remotecontroller.core.network.protocol.CommandStatusEnvelopeDto
import com.dwixlabs.remotecontroller.core.network.protocol.DevicePatchRequestDto
import com.dwixlabs.remotecontroller.core.network.protocol.DeviceRegistrationDto
import com.dwixlabs.remotecontroller.core.network.protocol.IceServersResponseDto
import com.dwixlabs.remotecontroller.core.network.protocol.PairingConfirmRequestDto
import com.dwixlabs.remotecontroller.core.network.protocol.PairingSessionCreateRequestDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface DwixApiService {

    @POST("pairing/sessions")
    suspend fun createPairingSession(
        @Body body: PairingSessionCreateRequestDto,
    ): Response<Unit>

    @POST("pairing/confirm")
    suspend fun confirmPairing(
        @Body body: PairingConfirmRequestDto,
    ): Response<DeviceRegistrationDto>

    @GET("devices")
    suspend fun listDevices(): Response<List<DeviceRegistrationDto>>

    @PATCH("devices/{deviceId}")
    suspend fun updateDevice(
        @Path("deviceId") deviceId: String,
        @Body body: DevicePatchRequestDto,
    ): Response<Unit>

    @DELETE("devices/{deviceId}")
    suspend fun revokeDevice(
        @Path("deviceId") deviceId: String,
    ): Response<Unit>

    @POST("devices/{deviceId}/commands")
    suspend fun dispatchCommand(
        @Path("deviceId") deviceId: String,
        @Body body: CommandRequestEnvelopeDto,
    ): Response<CommandStatusEnvelopeDto>

    @POST("devices/{deviceId}/commands/{commandId}/cancel")
    suspend fun cancelCommand(
        @Path("deviceId") deviceId: String,
        @Path("commandId") commandId: String,
    ): Response<CommandStatusEnvelopeDto>

    @GET("webrtc/ice-servers")
    suspend fun getIceServers(): Response<IceServersResponseDto>
}
