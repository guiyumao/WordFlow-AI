from fastapi import APIRouter, Depends
from sqlalchemy.orm import Session

from app.api.deps import get_current_device, get_current_user
from app.database.session import get_db
from app.models.all_models import (
    AIConversationModel,
    AIStoryModel,
    ExamAttemptModel,
    ReviewLogModel,
    UserModel,
    UserWordProgressModel,
    WrongQuestionModel,
)
from app.schemas.sync_schemas import SyncBatchRequest
from app.services import sync_service

router = APIRouter(tags=["Sync & Statistics"])


@router.post("/reviews/submit")
def sync_reviews(
    req: SyncBatchRequest,
    user: UserModel = Depends(get_current_user),
    device_id: str = Depends(get_current_device),
    db: Session = Depends(get_db),
):
    """Legacy single-batch endpoint, now user-scoped and still idempotent per record."""
    result = sync_service.apply_batch(db, user.id, device_id, req)
    return {"code": 0, "message": "ok", "data": result}


@router.get("/statistics/dashboard")
def get_dashboard_stats(user: UserModel = Depends(get_current_user), db: Session = Depends(get_db)):
    progress = db.query(UserWordProgressModel).filter(UserWordProgressModel.user_id == user.id)
    tracked = progress.count()
    mastered = progress.filter(UserWordProgressModel.mastery_level >= 4).count()

    logs = db.query(ReviewLogModel).filter(
        ReviewLogModel.user_id == user.id, ReviewLogModel.voided_at == 0
    )
    total_reviews = logs.count()
    passed_reviews = logs.filter(ReviewLogModel.rating >= 3).count()
    retention_rate = round((passed_reviews / total_reviews) * 100.0, 1) if total_reviews > 0 else 0.0

    attempts = db.query(ExamAttemptModel).filter(
        ExamAttemptModel.user_id == user.id, ExamAttemptModel.submitted_at > 0
    ).count()
    unresolved = db.query(WrongQuestionModel).filter(
        WrongQuestionModel.user_id == user.id, WrongQuestionModel.is_resolved == False  # noqa: E712
    ).count()
    stories = db.query(AIStoryModel).filter(AIStoryModel.user_id == user.id).count()
    dialogues = db.query(AIConversationModel).filter(AIConversationModel.user_id == user.id).count()

    weak_points = []
    if total_reviews >= 5 and retention_rate < 75.0:
        weak_points.append("近期词汇复习正确率低于 75%，建议适当降低每日新词上限，优先清理到期复习。")
    if unresolved > 0:
        weak_points.append(f"当前有 {unresolved} 道真题错题待巩固，建议前往「错题本」重练。")
    if not weak_points:
        weak_points.append("暂无足够记录进行综合诊断。" if total_reviews < 5
                           else f"已同步 {total_reviews} 次评分，掌握和简单占 {retention_rate:g}%。")

    return {
        "code": 0,
        "message": "ok",
        "data": {
            "vocab": {"tracked": tracked, "mastered": mastered,
                      "total_reviews": total_reviews, "retention_rate": retention_rate},
            "exam": {"attempts": attempts, "unresolved_wrong": unresolved},
            "ai": {"stories": stories, "dialogues": dialogues},
            "weak_points": weak_points,
        },
    }
