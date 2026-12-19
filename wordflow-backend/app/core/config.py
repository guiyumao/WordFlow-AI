from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    server_instance_id: str = ""  # Stable public ID shared by all replicas of one deployment.
    app_name: str = "WordFlow AI Backend"
    app_version: str = "1.3.0"
    app_env: str = "development"
    host: str = "0.0.0.0"
    port: int = 8001
    database_url: str = "sqlite:///./wordflow_backend.db"
    db_pool_size: int = 5
    db_max_overflow: int = 5
    db_pool_recycle_sec: int = 1800

    # Optional shared secret for the pre-1.3 single-user deployment. The multi-user
    # deployment relies on per-user JWTs instead; leave this empty only for a local
    # development box. An empty value disables the X-Client-Token check entirely, so
    # lan_test/production must set a non-empty token and CLIENT_TOKEN_REQUIRED=true.
    client_token: str = ""
    # When true, an empty CLIENT_TOKEN refuses to start instead of silently serving
    # every /api/v1 route without the shared secret.
    client_token_required: bool = False

    # Authentication. Every value below must be overridden per environment before a
    # LAN or production deployment; the placeholder is refused when APP_ENV=prod.
    jwt_secret: str = "wordflow-dev-only-secret-change-me"
    jwt_issuer: str = "wordflow"
    access_token_ttl_min: int = 30
    refresh_token_ttl_days: int = 30
    password_min_length: int = 8
    login_max_failures: int = 10
    login_failure_window_sec: int = 300
    legacy_scope: str = "legacy"

    # AI provider stays server-side only; never shipped inside the APK.
    llm_provider: str = "openai_compatible"
    llm_base_url: str = "https://api.openai.com/v1"
    llm_api_key: str = Field(default="", repr=False)
    llm_model: str = "gpt-4o-mini"
    llm_timeout_sec: int = 60
    llm_windows_key: bool = False

    # Scene illustrations for picture-memory practice. Search a free-licensed photo
    # library first and only generate when nothing usable comes back.
    scene_image_dir: str = "media/scene"
    scene_image_size: str = "800x600"
    scene_image_search: bool = True
    scene_image_generate: bool = True
    # Openverse is the widest free-licensed pool (Flickr, museums, libraries) and its
    # anonymous read API answers with real thumbnails, so it is on by default; set
    # SCENE_IMAGE_OPENVERSE=false to keep traffic on Wikimedia only.
    scene_image_openverse: bool = True
    # Optional paid/free image API (OpenAI-compatible /images/generations).
    # Without it, generation stays off: the free channel (pollinations) stamps a visible
    # "pollinations.ai" watermark on every picture and returns abstract shapes for most
    # abstract words, so it is an experiment switch, never a default.
    scene_image_api_url: str = ""
    scene_image_api_key: str = Field(default="", repr=False)
    scene_image_model: str = "Kwai-Kolors/Kolors"
    scene_image_cooldown_sec: int = 45
    scene_image_generate_free: bool = False

    # "strict" serves only auto-approved assets, so an unverifiable picture never reaches
    # a learner; "balanced" also serves candidates that need human review and flags them;
    # "off" restores the 1.7.0 path. The default is balanced until the vision tier and the
    # human review pass are both complete — strict is the release target.
    scene_audit_mode: str = "balanced"
    scene_audit_dir: str = "media/scene/_audit"
    scene_quarantine_dir: str = "media/scene/_quarantine"
    scene_audit_approve_score: float = 0.80
    scene_audit_review_score: float = 0.40
    # Optional local CLIP/SigLIP exported to ONNX. Empty keeps the deterministic
    # text/geometry scorer; the model never downloads itself.
    scene_clip_dir: str = ""

    def model_post_init(self, __context):
        if self.llm_windows_key and self.llm_provider == "deepseek":
            if self.llm_base_url.rstrip("/") != "https://api.deepseek.com":
                raise ValueError("DeepSeek 本机密钥只允许使用官方接口")
            from app.core.deepseek_key import read
            self.llm_api_key = read()

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    @property
    def is_production(self) -> bool:
        return self.app_env.strip().lower() in {"prod", "production"}


settings = Settings()
