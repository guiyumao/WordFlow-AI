import uuid


class AuthedClient:
    """Thin wrapper that attaches the bearer token so legacy test bodies stay readable."""

    def __init__(self, client, headers, data=None):
        self._client = client
        self.headers = headers
        self.data = data or {}

    def _merge(self, kwargs):
        headers = dict(kwargs.pop("headers", {}) or {})
        headers.update(self.headers)
        return headers

    def get(self, url, **kwargs):
        return self._client.get(url, headers=self._merge(kwargs), **kwargs)

    def post(self, url, **kwargs):
        return self._client.post(url, headers=self._merge(kwargs), **kwargs)

    def patch(self, url, **kwargs):
        return self._client.patch(url, headers=self._merge(kwargs), **kwargs)

    def put(self, url, **kwargs):
        return self._client.put(url, headers=self._merge(kwargs), **kwargs)

    def delete(self, url, **kwargs):
        return self._client.delete(url, headers=self._merge(kwargs), **kwargs)


def register(client, username=None):
    username = username or f"u{uuid.uuid4().hex[:10]}"
    device = {
        "device_id": f"dev-{uuid.uuid4().hex[:8]}",
        "device_name": "pytest device",
        "platform": "test",
        "app_version": "1.3.0",
    }
    response = client.post(
        "/api/v1/auth/register",
        json={"username": username, "password": "Passw0rd!", "device": device},
    )
    assert response.status_code == 200, response.text
    data = response.json()["data"]
    return AuthedClient(client, {"Authorization": "Bearer " + data["access_token"]}, data)
