from fastapi import APIRouter

from app.api.v1 import (
    ai_exam,
    ai_extended,
    ai_story,
    auth,
    coach,
    exams,
    health,
    p11,
    p12,
    p13,
    p14,
    scene_image,
    scene_practice,
    scene_workflow,
    stats_sync,
    sync,
    vocab,
    web_checkins,
)

api_router = APIRouter(prefix="/api/v1")
api_router.include_router(health.router)
api_router.include_router(auth.router)
api_router.include_router(auth.admin_router)
api_router.include_router(ai_story.router)
api_router.include_router(ai_extended.router)
api_router.include_router(scene_image.router)
api_router.include_router(scene_workflow.router)
api_router.include_router(scene_practice.router)
api_router.include_router(exams.router)
api_router.include_router(ai_exam.router)
api_router.include_router(stats_sync.router)
api_router.include_router(sync.router)
api_router.include_router(web_checkins.router)
api_router.include_router(coach.router)
api_router.include_router(p11.router)
api_router.include_router(p12.router)
api_router.include_router(p13.router)
api_router.include_router(p14.router)
api_router.include_router(vocab.router)
