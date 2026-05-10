from __future__ import annotations

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import select

from app.deps import CurrentPharmacist, DbSession
from app.models.db_models import Pharmacist
from app.schemas.auth import ChangePasswordRequest, LoginRequest, MeResponse, TokenResponse
from app.schemas.pharmacist import PharmacistBrief
from app.security import create_access_token, hash_password, verify_password

router = APIRouter()


@router.post("/login", response_model=TokenResponse)
def login(db: DbSession, body: LoginRequest) -> TokenResponse:
    p = db.scalar(select(Pharmacist).where(Pharmacist.employee_id == body.employee_id))
    if p is None:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Unknown employee_id")

    if not verify_password(body.password, p.password_credential):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid password")

    token = create_access_token(str(p.id))
    return TokenResponse(access_token=token)


@router.get("/me", response_model=MeResponse)
def me(pharmacist: CurrentPharmacist) -> MeResponse:
    return MeResponse(pharmacist=PharmacistBrief.model_validate(pharmacist))


@router.post("/me/change-password")
def change_password(
    db: DbSession,
    pharmacist: CurrentPharmacist,
    body: ChangePasswordRequest,
) -> dict[str, str]:
    if body.new_password != body.confirm_new_password:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="两次输入的新密码不一致",
        )
    if len(body.new_password) < 4:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="新密码至少 4 位",
        )
    if not verify_password(body.current_password, pharmacist.password_credential):
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="原密码不正确",
        )
    pharmacist.password_credential = hash_password(body.new_password)
    db.add(pharmacist)
    db.commit()
    return {"status": "ok"}
