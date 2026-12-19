"""Scene illustration pipeline: query building, gating, caching and the HTTP layer."""
import asyncio

import pytest
from fastapi.testclient import TestClient

from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.main import app
from app.services.ai import scene_image as scene

JPEG = b"\xff\xd8\xff\xe0" + b"scene" * 4096


@pytest.fixture()
def media(tmp_path, monkeypatch):
    monkeypatch.setattr(settings, "scene_image_dir", str(tmp_path / "scene"))
    monkeypatch.setattr(settings, "scene_image_search", True)
    monkeypatch.setattr(settings, "scene_image_generate", True)
    monkeypatch.setattr(settings, "scene_image_generate_free", True)
    monkeypatch.setattr(settings, "scene_image_openverse", False)
    # Balanced keeps reviewable candidates servable here; the strict gate has its own
    # tests in test_scene_assets.py.
    monkeypatch.setattr(settings, "scene_audit_mode", "balanced")
    monkeypatch.setattr(scene, "_generate_blocked_until", 0.0)
    scene._slots = None
    scene._source_health.clear()
    return tmp_path / "scene"


def candidate(**overrides):
    data = dict(provider="search", provider_name="wikimedia",
                url="https://upload.wikimedia.org/x/800px-dog.jpg",
                width=800, height=600, license="CC BY 4.0", author="A. Photographer",
                source_url="https://commons.wikimedia.org/wiki/File:Dog.jpg", title="Dog in a park")
    data.update(overrides)
    return scene.Candidate(**data)


def test_query_keeps_the_word_and_drops_grammar():
    request = scene.SceneImageRequest(word="come up with", meaning_zh="想出",
                                      sentence="We came up with a plan at the meeting.")
    assert scene.search_query(request) == "come up with"
    prompt = scene.generation_prompt(request)
    assert "想出" not in prompt, "Chinese characters would be painted as glyphs"
    assert "no text" in prompt and "come up with" in prompt


def test_mention_gate_accepts_inflections_and_rejects_lookalikes():
    assert scene._mentions("Two dogs running", "dog")
    assert scene._mentions("A jerk lifts the bar", "jerk")
    assert not scene._mentions("Beef jerky on a plate", "jerk")
    assert not scene._mentions("", "dog")


def test_candidates_are_gated_on_license_size_and_title():
    payload = {"query": {"pages": {
        "1": {"imageinfo": [{"mime": "image/jpeg", "width": 1600, "height": 1100,
                             "thumburl": "https://upload.wikimedia.org/1.jpg",
                             "descriptionurl": "https://commons.wikimedia.org/wiki/File:1",
                             "extmetadata": {"LicenseShortName": {"value": "CC BY-SA 4.0"},
                                             "Artist": {"value": "<a>Jane</a>"},
                                             "ObjectName": {"value": "A dog jumping"}}}]},
        "2": {"imageinfo": [{"mime": "image/jpeg", "width": 300, "height": 200,
                             "thumburl": "https://upload.wikimedia.org/2.jpg",
                             "extmetadata": {"LicenseShortName": {"value": "CC BY 4.0"}}}]},
        "3": {"imageinfo": [{"mime": "image/jpeg", "width": 1600, "height": 1100,
                             "thumburl": "https://upload.wikimedia.org/3.jpg",
                             "extmetadata": {"LicenseShortName": {"value": "Fair use"}}}]},
        "4": {"imageinfo": [{"mime": "image/jpeg", "width": 1600, "height": 1100,
                             "thumburl": "https://upload.wikimedia.org/4.jpg",
                             "extmetadata": {"LicenseShortName": {"value": "CC BY 4.0"},
                                             "ObjectName": {"value": "A harbour"}}}]},
    }}}
    found = scene.candidates_from_wikimedia(payload, "dog")
    assert [item.url for item in found] == ["https://upload.wikimedia.org/1.jpg"]
    assert found[0].author == "Jane"


def test_portrait_is_allowed_for_people(media, monkeypatch):
    payload = {"query": {"pages": {"1": {"imageinfo": [{
        "mime": "image/jpeg", "width": 800, "height": 1000,
        "thumburl": "https://upload.wikimedia.org/w.jpg",
        "extmetadata": {"LicenseShortName": {"value": "CC BY-SA 4.0"},
                        "ObjectName": {"value": "A woman"}}}]}}}}
    assert len(scene.candidates_from_wikimedia(payload, "woman")) == 1


def test_provide_caches_the_download(media, monkeypatch):
    calls = {"search": 0, "download": 0}

    async def fake_search(word):
        calls["search"] += 1
        return [candidate()], []

    async def fake_download(item):
        calls["download"] += 1
        return JPEG, "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)

    request = scene.SceneImageRequest(word="dog", meaning_zh="狗")
    first = asyncio.run(scene.provide(request))
    assert first["provider"] == "search" and first["cached"] is False
    assert first["attribution"].startswith("图片：A. Photographer")
    assert calls == {"search": 1, "download": 1}

    second = asyncio.run(scene.provide(request))
    assert second["cached"] is True and second["key"] == first["key"]
    assert calls == {"search": 1, "download": 1}, "a cached picture must not re-query"


def test_variant_picks_a_different_picture(media, monkeypatch):
    async def fake_search(word):
        return [candidate(title="Dog one"), candidate(title="Dog two",
                                                      url="https://upload.wikimedia.org/2.jpg")], []

    async def fake_download(item):
        return JPEG + item.url.encode(), "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)
    base = dict(word="dog", meaning_zh="狗")
    first = asyncio.run(scene.provide(scene.SceneImageRequest(**base, variant=0)))
    second = asyncio.run(scene.provide(scene.SceneImageRequest(**base, variant=1)))
    assert first["key"] != second["key"]
    assert first["title"] != second["title"]


def test_falls_back_to_generation_when_search_is_empty(media, monkeypatch):
    async def empty_search(word):
        return [], ["wikimedia:empty"]

    async def fake_free(request, prompt):
        return JPEG, "jpg"

    monkeypatch.setattr(scene, "search", empty_search)
    monkeypatch.setattr(scene, "_generate_free", fake_free)
    meta = asyncio.run(scene.provide(scene.SceneImageRequest(word="resilient")))
    assert meta["provider"] == "generate" and meta["provider_name"] == "pollinations"
    assert meta["attribution"] == "AI 生成配图"


def test_no_source_raises_a_readable_error(media, monkeypatch):
    async def empty_search(word):
        return [], []

    monkeypatch.setattr(scene, "search", empty_search)
    monkeypatch.setattr(settings, "scene_image_generate", False)
    with pytest.raises(AppBusinessError) as failure:
        asyncio.run(scene.provide(scene.SceneImageRequest(word="skill")))
    assert failure.value.code == 50312


def test_free_generator_is_off_unless_explicitly_enabled(media, monkeypatch):
    """pollinations watermarks every picture, so no search hit must not mean 'generate'."""
    async def empty_search(word):
        return [], ["wikimedia:empty"]

    def refuse(request, prompt):
        raise AssertionError("free generator must stay off by default")

    monkeypatch.setattr(scene, "search", empty_search)
    monkeypatch.setattr(scene, "_generate_free", refuse)
    monkeypatch.setattr(settings, "scene_image_generate", True)
    monkeypatch.setattr(settings, "scene_image_generate_free", False)
    assert scene.generation_available() is False
    with pytest.raises(AppBusinessError) as failure:
        asyncio.run(scene.provide(scene.SceneImageRequest(word="resilient")))
    assert failure.value.code == 50312
    # An explicitly configured OpenAI-compatible endpoint still counts as available.
    monkeypatch.setattr(settings, "scene_image_api_url", "https://images.example/v1")
    monkeypatch.setattr(settings, "scene_image_api_key", "test-key")
    assert scene.generation_available() is True


def test_wikipedia_lead_may_be_a_portrait_frame():
    """The lead photo of 'Shadow' is 2667x4000 (2:3); the old 0.75 floor dropped it."""
    payload = {"query": {"pages": {"1": {"imageinfo": [{
        "mime": "image/jpeg", "width": 2667, "height": 4000,
        "thumburl": "https://upload.wikimedia.org/shadow.jpg",
        "extmetadata": {"LicenseShortName": {"value": "CC BY 4.0"},
                        "ObjectName": {"value": "The shadow of a musician"}}}]}}}}
    assert scene.candidates_from_wikimedia(payload, "shadow", require_mention=False) == []
    lead = scene.candidates_from_wikimedia(payload, "shadow", require_mention=False, lead=True)
    assert len(lead) == 1 and lead[0].width == 2667 and lead[0].height == 4000
    # A 1:3 banner is still refused even on the lead path.
    payload["query"]["pages"]["1"]["imageinfo"][0].update({"width": 600, "height": 1800})
    assert scene.candidates_from_wikimedia(payload, "shadow", require_mention=False, lead=True) == []


def test_http_metadata_and_file(media, monkeypatch):
    async def fake_search(word):
        return [candidate()], []

    async def fake_download(item):
        return JPEG, "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)

    with TestClient(app) as client:
        meta = client.get("/api/v1/ai/scene-image", params={"word": "dog", "meaning_zh": "狗"})
        assert meta.status_code == 200
        data = meta.json()["data"]
        assert data["provider"] == "search" and data["url"].endswith(f"key={data['key']}")

        image = client.get("/api/v1/ai/scene-image/file", params={"key": data["key"]})
        assert image.status_code == 200
        assert image.headers["content-type"] == "image/jpeg"
        assert image.headers["cache-control"].startswith("public")
        assert image.content == JPEG

        assert client.get("/api/v1/ai/scene-image/file",
                          params={"key": "0" * 16}).status_code == 404
        assert client.get("/api/v1/ai/scene-image/file",
                          params={"key": "../../etc"}).status_code in {404, 422}
        assert client.get("/api/v1/ai/scene-image", params={"word": "*"}).status_code == 422


def test_concept_title_prefers_the_idea_not_a_named_entity():
    """Adjectives borrow their concept article, but numbered or partial names are refused."""
    assert scene._concept_title(["Pain", "Painting"], "painful") == "Pain"
    assert scene._concept_title(["Enthusiasm"], "enthusiastic") == "Enthusiasm"
    assert scene._concept_title(["Crime"], "criminal") == "Crime"
    # A numbered unit, a list page and a merely nearby word are all rejected.
    assert scene._concept_title(["Unit 731"], "unit") is None
    assert scene._concept_title(["List of countries"], "list") is None
    assert scene._concept_title(["Navy"], "naval") is None
    assert scene._concept_title(["Resilient Lady"], "resilient") is None


def test_search_merges_sources_so_one_dead_cdn_does_not_lose_the_word(media, monkeypatch):
    """Commons answering with undownloadable files must not hide Openverse's answer."""
    async def wikipedia(word):
        return []

    async def commons(word):
        return [candidate(url="https://upload.example/broken.jpg")]

    async def openverse(word):
        return [candidate(url="https://live.example/ok.jpg", provider_name="openverse")]

    monkeypatch.setattr(scene, "_wikipedia", wikipedia)
    monkeypatch.setattr(scene, "_wikipedia_concept", wikipedia)
    monkeypatch.setattr(scene, "_wikimedia", commons)
    monkeypatch.setattr(scene, "_openverse", openverse)
    monkeypatch.setattr(settings, "scene_image_openverse", True)

    found, _ = asyncio.run(scene.search("criminal"))
    assert [item.url for item in found] == ["https://upload.example/broken.jpg",
                                            "https://live.example/ok.jpg"]


def test_search_tries_curated_hints_and_stops_at_an_approved_match(media, monkeypatch):
    """'practice' alone returns racing sessions; the hint 'piano practice' is tried first."""
    calls = []

    async def empty(word):
        return []

    async def commons(query, mention=None):
        calls.append(("wikimedia", query, mention))
        if query == "piano practice":
            return [candidate(title="Practice", provider_name="wikimedia",
                              url="https://upload.example/piano.jpg")]
        return []

    async def openverse(query, mention=None):
        calls.append(("openverse", query, mention))
        return []

    monkeypatch.setattr(scene, "_wikipedia", empty)
    monkeypatch.setattr(scene, "_wikipedia_concept", empty)
    monkeypatch.setattr(scene, "_wikimedia", commons)
    monkeypatch.setattr(scene, "_openverse", openverse)

    found, _ = asyncio.run(scene.search("practice"))
    assert calls[0] == ("wikimedia", "piano practice", "practice")
    assert [item.title for item in found] == ["Practice"]
    assert not any(entry[1] == "practice" for entry in calls), \
        "an auto-approvable candidate ends the search"


def test_curated_concept_article_is_tried_before_noisy_hints(media, monkeypatch):
    """'share' → the hand-picked article 'Sharing' is asked before Commons hints."""
    calls = []

    async def empty(*args, **kwargs):
        return []

    async def article(title, word):
        calls.append(("article", title, word))
        return [candidate(provider_name="wikipedia", title="Sharing",
                          url="https://upload.example/sharing-lead.jpg")]

    async def commons(query, mention=None):
        calls.append(("wikimedia", query, mention))
        return []

    async def openverse(query, mention=None):
        return []

    monkeypatch.setattr(scene, "_wikipedia", empty)
    monkeypatch.setattr(scene, "_wikipedia_article", article)
    monkeypatch.setattr(scene, "_wikipedia_concept", empty)
    monkeypatch.setattr(scene, "_wikimedia", commons)
    monkeypatch.setattr(scene, "_openverse", openverse)

    found, _ = asyncio.run(scene.search("share"))
    assert calls[0] == ("article", "Sharing", "share")
    assert found and found[0].title == "Sharing"


def test_wikipedia_lead_uses_the_article_lead_and_skips_disambiguation(monkeypatch):
    asked = []

    async def fake_get(self, url, headers=None):
        asked.append(url)
        if "Rabbit" in url:
            return _FakeResponse({"query": {"pages": {"7": {
                "title": "Rabbit–duck illusion", "pageimage": "Duck-Rabbit_illusion.jpg"}}}})
        return _FakeResponse({"query": {"pages": {"8": {
            "title": "Share", "pageprops": {"disambiguation": ""}}}}})

    async def fake_commons(file_name, word):
        return candidate(provider_name="wikimedia", title="", url="https://upload.example/duck.jpg")

    monkeypatch.setattr(scene.httpx.AsyncClient, "get", fake_get)
    monkeypatch.setattr(scene, "_commons_file", fake_commons)

    found = asyncio.run(scene._wikipedia_article("Rabbit–duck illusion", "ambiguous"))
    assert [item.title for item in found] == ["Rabbit–duck illusion"]
    assert found[0].provider_name == "wikipedia"
    assert asyncio.run(scene._wikipedia_article("Share", "share")) == []


def test_concept_fallback_is_judged_by_the_article_it_came_from(media, monkeypatch):
    """'share' falls back to the lead of 'Sharing'; the disambiguation page at 'Share' must
    not reject that article's own picture."""
    seen = []

    async def fake_search(word):
        return [candidate(provider_name="wikipedia", title="Sharing",
                          url="https://upload.example/sharing.jpg")], []

    async def fake_download(item):
        return JPEG, "jpg"

    async def fake_context(title):
        seen.append(title)
        return {"found": True, "disambiguation": False, "categories": ["Sharing"]}

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)
    monkeypatch.setattr(scene, "article_context", fake_context)
    meta = asyncio.run(scene.provide(scene.SceneImageRequest(word="share")))
    assert seen == ["Sharing"]
    # Article context no longer rejects the lead image, but a Wikipedia lead is queued for
    # a human/vision gate instead of auto-approving.
    assert meta["audit_status"] == "REVIEW_REQUIRED"
    assert "gate:wikipedia-lead" in meta.get("audit_reasons", [])


def test_brand_names_are_demoted_below_common_nouns():
    """"Penny Market" is a shop: a title with a capitalised word after the match ranks last."""
    assert scene._brand_like("Penny Market in Leipzig", "penny") is True
    assert scene._brand_like("Trade Winds sailing", "trade") is True
    assert scene._brand_like("A penny on the pavement", "penny") is False
    assert scene._brand_like("pennies in a jar", "penny") is False

    payload = {"query": {"pages": {
        "1": {"imageinfo": [{"mime": "image/jpeg", "width": 1200, "height": 800,
                            "thumburl": "https://upload.example/penny-markt.jpg",
                            "descriptionurl": "https://commons.example/a",
                            "extmetadata": {
                                "LicenseShortName": {"value": "CC BY-SA 4.0"},
                                "ObjectName": {"value": "Penny Markt Filiale"},
                                "ImageDescription": {"value": "a penny shop"},
                                "Artist": {"value": "Someone"}}}]},
        "2": {"imageinfo": [{"mime": "image/jpeg", "width": 900, "height": 700,
                            "thumburl": "https://upload.example/penny-coin.jpg",
                            "descriptionurl": "https://commons.example/b",
                            "extmetadata": {
                                "LicenseShortName": {"value": "CC BY-SA 4.0"},
                                "ObjectName": {"value": "A penny on the pavement"},
                                "ImageDescription": {"value": "single coin"},
                                "Artist": {"value": "Someone"}}}]},
    }}}
    found = scene.candidates_from_wikimedia(payload, "penny")
    assert [item.url for item in found] == ["https://upload.example/penny-coin.jpg",
                                           "https://upload.example/penny-markt.jpg"]


def test_upload_host_thumbnails_are_moved_to_the_serving_host():
    """upload.wikimedia.org answers 403 here; the same /thumb/ path on thumb.wikimedia.org works."""
    info = {"thumburl": "https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Dog.jpg/800px-Dog.jpg"}
    assert scene._download_url(info) == \
        "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/ab/Dog.jpg/800px-Dog.jpg"
    original = {"thumburl": "https://upload.wikimedia.org/wikipedia/commons/a/ab/Dog.jpg"}
    assert scene._unscaled_upload(original) is True
    assert scene._download_url(original).startswith("https://upload.wikimedia.org/")
    scaled = {"thumburl": "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/ab/Dog.jpg/500px-Dog.jpg"}
    assert scene._unscaled_upload(scaled) is False and scene._download_url(scaled) == scaled["thumburl"]


class _FakeResponse:
    status_code = 200

    def __init__(self, payload):
        self._payload = payload

    def raise_for_status(self):
        return None

    def json(self):
        return self._payload


class _FakeClient:
    def __init__(self, payload):
        self.payload = payload
        self.calls = []

    async def get(self, url, headers=None):
        self.calls.append(url)
        return _FakeResponse(self.payload)


def test_unscaled_original_is_replaced_by_a_real_thumbnail():
    payload = {"query": {"pages": {"11": {
        "pageid": 11, "title": "File:Painting.jpg",
        "imageinfo": [{"mime": "image/jpeg", "width": 619, "height": 768,
                       "thumburl": "https://upload.wikimedia.org/wikipedia/commons/f/f4/Painting.jpg",
                       "descriptionurl": "https://commons.wikimedia.org/wiki/File:Painting.jpg",
                       "extmetadata": {"LicenseShortName": {"value": "CC BY 4.0"},
                                       "ObjectName": {"value": "Budget"}}}]}}}}
    fixed = {"query": {"pages": {"11": {"pageid": 11, "imageinfo": [{
        "thumburl": "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/f4/Painting.jpg/500px-Painting.jpg"}]}}}}
    client = _FakeClient(fixed)
    repaired = asyncio.run(scene._repair_unscaled_thumbs(client, payload))
    assert client.calls and "iiurlwidth=480" in client.calls[0]
    info = repaired["query"]["pages"]["11"]["imageinfo"][0]
    assert info["thumburl"].startswith("https://thumb.wikimedia.org/")
    found = scene.candidates_from_wikimedia(repaired, "budget", require_mention=False, lead=True)
    assert found and found[0].url.startswith("https://thumb.wikimedia.org/")


def test_commons_file_name_handles_originals_and_thumb_paths():
    assert scene._commons_file_name(
        "https://upload.wikimedia.org/wikipedia/commons/a/a2/Protection_of_children.jpg") \
        == "Protection_of_children.jpg"
    assert scene._commons_file_name(
        "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a2/Protection_of_children.jpg/800px-Protection_of_children.jpg") \
        == "Protection_of_children.jpg"
    assert scene._commons_file_name("https://example.org/x.jpg") == ""


def test_forbidden_original_falls_back_to_a_commons_thumbnail(monkeypatch):
    """An Openverse link to upload.wikimedia.org 403s; the Commons thumb path is tried next."""
    tried = []

    async def fake_fetch(url):
        tried.append(url)
        if "upload.wikimedia.org" in url:
            raise scene.SourceError("forbidden", url)
        return JPEG

    async def fake_thumb(url):
        return "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a2/Dog.jpg/640px-Dog.jpg"

    monkeypatch.setattr(scene, "_fetch_bytes", fake_fetch)
    monkeypatch.setattr(scene, "_commons_thumb_url", fake_thumb)
    item = candidate(url="https://upload.wikimedia.org/wikipedia/commons/a/a2/Dog.jpg")
    data, ext = asyncio.run(scene._download(item))
    assert data == JPEG and ext == "jpg"
    assert tried[0].startswith("https://upload.wikimedia.org/")
    assert tried[1].startswith("https://thumb.wikimedia.org/")
