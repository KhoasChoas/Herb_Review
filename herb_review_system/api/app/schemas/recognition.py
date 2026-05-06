from __future__ import annotations

from pydantic import Field

from app.schemas.common import ConfigModel


class HerbRecognitionRequest(ConfigModel):
    session_id: str = Field(..., description="Review session id")
    step_id: int = Field(..., ge=1, description="Session step id")
    expected_herb_name: str | None = Field(default=None, description="Expected herb name in prescription")
    image_base64: str = Field(..., min_length=16, description="Base64-encoded image bytes")


class HerbRecognitionCandidate(ConfigModel):
    name: str
    score: float
    mapped_name: str | None = None


class HerbRecognitionResponse(ConfigModel):
    provider: str = Field(default="baidu_plant", description="baidu_plant | local_torch")
    #: 别名映射后的首选药名（与写入 session_steps.llm_recognized_name 一致）
    recognized_name: str | None = None
    #: 百度 Top1 原始名称（映射前）
    original_name: str | None = None
    confidence: float | None = None
    match_status: str
    candidates: list[HerbRecognitionCandidate] = Field(default_factory=list)
    raw_response: dict = Field(default_factory=dict)
