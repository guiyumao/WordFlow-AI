import logging

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse


class AppBusinessError(Exception):
    def __init__(self, code: int, message: str, status_code: int = 400):
        self.code = code
        self.message = message
        self.status_code = status_code
        super().__init__(message)


def register_exception_handlers(app: FastAPI) -> None:
    @app.exception_handler(AppBusinessError)
    async def business_error_handler(_: Request, exc: AppBusinessError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.status_code,
            content={"code": exc.code, "message": exc.message, "data": None},
        )

    @app.exception_handler(Exception)
    async def generic_error_handler(request: Request, exc: Exception) -> JSONResponse:
        request_id = getattr(request.state, "request_id", "-")
        logging.getLogger(__name__).error(
            "Unhandled backend error method=%s path=%s request_id=%s",
            request.method, request.url.path, request_id, exc_info=exc,
        )
        return JSONResponse(
            status_code=500,
            content={"code": 50000, "message": "服务暂时不可用，请重试。", "data": None},
            headers={"X-Request-Id": request_id},
        )
