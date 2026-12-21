from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    mongo_url: str = "mongodb://localhost:27017"
    db_name: str = "saferesale"
    jwt_secret: str = "change-me-to-a-random-32-char-string"
    jwt_ttl_access: int = 900
    jwt_ttl_refresh: int = 2592000
    cache_driver: str = "memory"
    redis_url: str = ""
    storage_driver: str = "local"
    storage_dir: str = "uploads"
    vision_provider: str = "stub"
    ml_weights_dir: str = ""
    dev_verify_enabled: bool = True
    firebase_project_id: str = ""
    firebase_admin_emails: str = ""
    firebase_service_account_file: str = ""
    google_client_id: str = ""
    google_client_secret: str = ""
    public_base_url: str = "http://localhost:8000"
    log_level: str = "info"
    mobileapi_key: str = ""
    razorpay_key_id: str = ""
    razorpay_key_secret: str = ""
    gemini_api_key: str = ""
    rc_gemini_api_key: str = ""
    nvapi_key: str = ""
    nvidia_api_key: str = ""
    nvidia_model: str = "nvidia/nemotron-3.5-super-vl-120b-a12b"
    nvidia_endpoint: str = "https://integrate.api.nvidia.com/v1/chat/completions"

    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

settings = Settings()
