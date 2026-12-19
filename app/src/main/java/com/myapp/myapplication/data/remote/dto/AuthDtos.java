package com.myapp.myapplication.data.remote.dto;

import com.google.gson.annotations.SerializedName;

public final class AuthDtos {

    private AuthDtos() {
    }

    public static class Envelope<T> {
        public int code;
        public String message;
        public T data;
    }

    public static class DeviceInfo {
        @SerializedName("device_id")
        public String deviceId;
        @SerializedName("device_name")
        public String deviceName;
        public String platform = "android";
        @SerializedName("app_version")
        public String appVersion;

        public DeviceInfo(String deviceId, String deviceName, String appVersion) {
            this.deviceId = deviceId;
            this.deviceName = deviceName;
            this.appVersion = appVersion;
        }
    }

    public static class RegisterRequest {
        public String username;
        public String password;
        public String email;
        public DeviceInfo device;

        public RegisterRequest(String username, String password, DeviceInfo device) {
            this.username = username;
            this.password = password;
            this.device = device;
        }
    }

    public static class LoginRequest {
        public String username;
        public String password;
        public DeviceInfo device;

        public LoginRequest(String username, String password, DeviceInfo device) {
            this.username = username;
            this.password = password;
            this.device = device;
        }
    }

    public static class RefreshRequest {
        @SerializedName("refresh_token")
        public String refreshToken;
        public DeviceInfo device;

        public RefreshRequest(String refreshToken, DeviceInfo device) {
            this.refreshToken = refreshToken;
            this.device = device;
        }
    }

    public static class LogoutRequest {
        @SerializedName("refresh_token")
        public String refreshToken;
        @SerializedName("all_devices")
        public boolean allDevices;
    }

    public static class UserInfo {
        public String id;
        public String username;
        public String email;
        public String nickname;
        public String status;
        @SerializedName("is_admin")
        public boolean isAdmin;
    }

    public static class AuthData {
        @SerializedName("server_instance_id") public String instanceId;
        @SerializedName("access_token")
        public String accessToken;
        @SerializedName("refresh_token")
        public String refreshToken;
        @SerializedName("token_type")
        public String tokenType;
        @SerializedName("expires_in")
        public long expiresIn;
        public UserInfo user;
        @SerializedName("device_id")
        public String deviceId;
    }

    public static class MeData {
        public UserInfo user;
        public Settings settings;
    }

    public static class Settings {
        @SerializedName("daily_new_word_goal")
        public int dailyNewWordGoal;
        @SerializedName("daily_review_goal")
        public int dailyReviewGoal;
        @SerializedName("preferred_theme")
        public String preferredTheme;
        public int version;
    }

    public static class DeviceRow {
        public String id;
        @SerializedName("device_id")
        public String deviceId;
        @SerializedName("device_name")
        public String deviceName;
        public String platform;
        @SerializedName("last_seen_at")
        public long lastSeenAt;
        public String status;
    }

    public static class DevicesData {
        public java.util.List<DeviceRow> devices;
    }

    public static class LegacySummary {
        @SerializedName("word_progress")
        public int wordProgress;
        @SerializedName("review_logs")
        public int reviewLogs;
        @SerializedName("exam_attempts")
        public int examAttempts;
        @SerializedName("ai_stories")
        public int aiStories;
    }

    public static class HealthData {
        public String status;
        @SerializedName("app_version")
        public String appVersion;
        public String database;
        public boolean auth_required;
    }
}
