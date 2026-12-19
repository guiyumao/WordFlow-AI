FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app

RUN apt-get update && apt-get install -y --no-install-recommends build-essential libpq5 \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt "psycopg[binary]==3.3.10"

COPY app ./app
COPY alembic ./alembic
COPY alembic.ini ./

EXPOSE 8001
# Migrations run once through the app startup takeover, never in parallel workers.
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8001"]
