from pydantic import BaseModel, ConfigDict, Field, StringConstraints
from typing import Annotated

from app.core.roles import AccountRole


class DeviceInfo(BaseModel):
    device_id: str = Field(min_length=1, max_length=64)
    device_name: str = Field(default="", max_length=128)
    platform: str = Field(default="android", max_length=32)
    app_version: str = Field(default="", max_length=32)


class RoleUpdateRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    role: AccountRole
    reason: Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=200)]


class RegisterRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")
    username: str = Field(min_length=3, max_length=32, pattern=r"^[A-Za-z0-9_\-]+$")
    password: str = Field(min_length=8, max_length=128)
    email: str | None = Field(default=None, max_length=128)
    nickname: str = Field(default="", max_length=64)
    device: DeviceInfo


class LoginRequest(BaseModel):
    username: str = Field(min_length=1, max_length=64)
    password: str = Field(min_length=1, max_length=128)
    device: DeviceInfo


class RefreshRequest(BaseModel):
    refresh_token: str = Field(min_length=20, max_length=512)
    device: DeviceInfo | None = None


class LogoutRequest(BaseModel):
    refresh_token: str = Field(default="", max_length=512)
    all_devices: bool = False


class ChangePasswordRequest(BaseModel):
    current_password: str = Field(min_length=1, max_length=128)
    new_password: str = Field(min_length=8, max_length=128)


class ProfileUpdateRequest(BaseModel):
    nickname: str | None = Field(default=None, max_length=64)
    english_level: str | None = Field(default=None, max_length=16)
    current_goal: str | None = Field(default=None, max_length=128)
    target_exam: str | None = Field(default=None, max_length=32)
    avatar: str | None = Field(default=None, max_length=256)


class ClaimLegacyRequest(BaseModel):
    confirm: bool = False
