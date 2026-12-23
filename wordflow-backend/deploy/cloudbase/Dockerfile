FROM python:3.13-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /srv
COPY requirements.txt ./
RUN python -m pip install --no-cache-dir --prefer-binary -r requirements.txt
COPY app ./app
COPY alembic ./alembic
COPY alembic.ini cloud_main.py ./
COPY web ./web
RUN mkdir -p media p12_data p13_data p14_data && chown -R 10001:10001 media p12_data p13_data p14_data
USER 10001
EXPOSE 8001
CMD ["sh","-c","exec python -m uvicorn cloud_main:app --host 0.0.0.0 --port ${PORT:-8001} --no-access-log"]
