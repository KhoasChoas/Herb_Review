from __future__ import annotations

from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


def _default_sqlite_path() -> Path:
    # herb_review_system/api/app/config.py -> parents[2] == herb_review_system
    return Path(__file__).resolve().parents[2] / "data" / "herb_review.db"


def _default_step_image_dir() -> Path:
    """默认与 SQLite 同盘符下的 data 子目录，便于备份与权限管理。"""
    return Path(__file__).resolve().parents[2] / "data" / "herb_step_images"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    api_v1_prefix: str = Field(default="/api/v1", validation_alias="API_V1_PREFIX")
    api_root_path: str = Field(default="", validation_alias="API_ROOT_PATH")

    database_url: str | None = Field(default=None, validation_alias="DATABASE_URL")
    sqlite_path: Path = Field(default_factory=_default_sqlite_path, validation_alias="SQLITE_PATH")

    #: 识别/报错关联图片本地目录；不设置则使用 ``herb_review_system/data/herb_step_images``（在工程内，不高于 Work 路径）
    herb_step_image_dir: Path | None = Field(default=None, validation_alias="HERB_STEP_IMAGE_DIR")

    cors_origins: str = Field(default="*", validation_alias="CORS_ORIGINS")

    jwt_secret: str = Field(default="change-me", validation_alias="JWT_SECRET")
    jwt_expire_minutes: int = Field(default=60 * 24 * 7, validation_alias="JWT_EXPIRE_MINUTES")
    jwt_algorithm: str = Field(default="HS256", validation_alias="JWT_ALGORITHM")

    dev_allow_header_auth: bool = Field(default=True, validation_alias="DEV_ALLOW_HEADER_AUTH")
    baidu_ai_api_key: str | None = Field(default=None, validation_alias="BAIDU_AI_API_KEY")
    baidu_ai_secret_key: str | None = Field(default=None, validation_alias="BAIDU_AI_SECRET_KEY")
    baidu_ai_plant_endpoint: str = Field(
        default="https://aip.baidubce.com/rest/2.0/image-classify/v1/plant",
        validation_alias="BAIDU_AI_PLANT_ENDPOINT",
    )
    #: JSON object: Baidu API plant name (or synonym) -> 业务内标准药材名
    baidu_herb_alias_json: str | None = Field(default=None, validation_alias="BAIDU_HERB_ALIAS_JSON")
    recognition_raw_max_chars: int = Field(default=8000, validation_alias="RECOGNITION_RAW_MAX_CHARS")
    recognition_expected_boost_delta: float = Field(
        default=0.18,
        validation_alias="RECOGNITION_EXPECTED_BOOST_DELTA",
    )
    #: 低于该置信度（0~1）写入 needs_review（存疑）；不低于且与期望不等价则为 incorrect
    recognition_needs_review_below_confidence: float = Field(
        default=0.8,
        validation_alias="RECOGNITION_NEEDS_REVIEW_BELOW_CONFIDENCE",
    )
    #: 若指向 train_herb_classifier 产出的 best_model.pt 且文件存在，则 /recognition/herb 走本地 PyTorch，不再调用百度
    herb_local_model_path: Path | None = Field(default=None, validation_alias="HERB_LOCAL_MODEL_PATH")
    #: 本地模型推理设备：auto（有 CUDA 则用 GPU）| cuda | cpu
    herb_local_model_device: str = Field(default="auto", validation_alias="HERB_LOCAL_MODEL_DEVICE")

    @property
    def sqlalchemy_database_uri(self) -> str:
        if self.database_url:
            return self.database_url
        p = self.sqlite_path.resolve()
        return f"sqlite:///{p.as_posix()}"

    @property
    def cors_origin_list(self) -> list[str]:
        raw = (self.cors_origins or "").strip()
        if not raw or raw == "*":
            return ["*"]
        return [x.strip() for x in raw.split(",") if x.strip()]

    @property
    def herb_step_image_storage_dir(self) -> Path:
        if self.herb_step_image_dir is not None:
            return Path(self.herb_step_image_dir).expanduser().resolve()
        return _default_step_image_dir().resolve()


settings = Settings()
