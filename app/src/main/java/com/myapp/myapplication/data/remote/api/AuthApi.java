package com.myapp.myapplication.data.remote.api;

import com.myapp.myapplication.data.remote.dto.AuthDtos;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface AuthApi {

    @POST("api/v1/auth/register")
    Call<AuthDtos.Envelope<AuthDtos.AuthData>> register(@Body AuthDtos.RegisterRequest request);

    @POST("api/v1/auth/login")
    Call<AuthDtos.Envelope<AuthDtos.AuthData>> login(@Body AuthDtos.LoginRequest request);

    @POST("api/v1/auth/refresh")
    Call<AuthDtos.Envelope<AuthDtos.AuthData>> refresh(@Body AuthDtos.RefreshRequest request);

    @POST("api/v1/auth/logout")
    Call<AuthDtos.Envelope<Object>> logout(@Body AuthDtos.LogoutRequest request);

    @GET("api/v1/auth/me")
    Call<AuthDtos.Envelope<AuthDtos.MeData>> me();

    @GET("api/v1/auth/devices")
    Call<AuthDtos.Envelope<java.util.List<AuthDtos.DeviceRow>>> devices();

    @DELETE("api/v1/auth/devices/{id}")
    Call<AuthDtos.Envelope<Object>> revokeDevice(@Path("id") String deviceId);

    @GET("api/v1/auth/legacy-data")
    Call<AuthDtos.Envelope<AuthDtos.LegacySummary>> legacyData();

    @POST("api/v1/auth/claim-legacy")
    Call<AuthDtos.Envelope<Object>> claimLegacy();

    @POST("api/v1/auth/change-password")
    Call<AuthDtos.Envelope<Object>> changePassword(@Body java.util.Map<String, String> body);

    @GET("api/v1/health/ready")
    Call<AuthDtos.Envelope<AuthDtos.HealthData>> ready();

    @GET("api/v1/sync/status")
    Call<AuthDtos.Envelope<java.util.Map<String, Object>>> syncStatus();

    @DELETE("api/v1/auth/account")
    Call<AuthDtos.Envelope<Object>> deleteAccount(@Query("purge_data") boolean purgeData);
}
