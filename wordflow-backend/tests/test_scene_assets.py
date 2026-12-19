"""v1.7.1 scene assets: semantic identity, audit verdicts and the serving gate."""
import asyncio
import json

import pytest
from fastapi.testclient import TestClient

from app.core.config import settings
from app.core.exceptions import AppBusinessError
from app.main import app
from app.services.ai import scene_audit as audit
from app.services.ai import scene_image as scene
from app.services.ai.scene_identity import asset_id, legacy_key

JPEG = b"\xff\xd8\xff\xe0" + b"scene" * 4096
PNG = b"\x89PNG\r\n\x1a\n" + b"scene" * 4096


@pytest.fixture()
def media(tmp_path, monkeypatch):
    monkeypatch.setattr(settings, "scene_image_dir", str(tmp_path / "scene"))
    monkeypatch.setattr(settings, "scene_image_search", True)
    monkeypatch.setattr(settings, "scene_image_generate", False)
    monkeypatch.setattr(settings, "scene_image_openverse", False)
    monkeypatch.setattr(settings, "scene_audit_mode", "strict")
    monkeypatch.setattr(scene, "_generate_blocked_until", 0.0)
    monkeypatch.setattr(scene, "_generate_free_ok", True, raising=False)
    scene._slots = None
    scene._source_health.clear()
    return tmp_path / "scene"


def candidate(**overrides):
    data = dict(provider="search", provider_name="wikimedia",
                url="https://upload.wikimedia.org/x/800px-dog.jpg",
                width=1200, height=900, license="CC BY 4.0", author="A. Photographer",
                source_url="https://commons.wikimedia.org/wiki/File:Dog.jpg",
                title="Dog in a park")
    data.update(overrides)
    return scene.Candidate(**data)


# ---------------------------------------------------------------- identity
def test_asset_id_ignores_page_text_and_separates_senses():
    request = scene.SceneImageRequest(word="Bank", meaning_zh="银行", scene_zh="去银行取钱",
                                      sentence="I went to the bank.", variant=0, sense=0)
    same = scene.SceneImageRequest(word="bank", meaning_zh="河岸", scene_zh="河边的斜坡",
                                   sentence="", variant=0, sense=1)
    assert scene.cache_key(request) == asset_id("bank", 0, 0)
    assert scene.cache_key(same) == asset_id("bank", 1, 0)
    assert scene.cache_key(request) != scene.cache_key(same)
    # The 1.7.0 key is reproducible only for migration, never for serving.
    assert legacy_key("bank", "银行", "去银行取钱", 0) != scene.cache_key(request)


def test_asset_id_is_stable_for_the_same_request():
    assert asset_id("dog", 0, 0) == asset_id(" dog ", 0, 0)
    assert asset_id("dog", 0, 0) != asset_id("dog", 0, 1)


# ---------------------------------------------------------------- audit verdicts
def test_label_titles_are_apprved_and_captions_are_not():
    label = candidate(title="Dog")
    assert audit.evaluate(label, "dog").status == audit.APPROVED
    caption = candidate(title="Dog running in the snow with a red collar",
                        width=1000)
    verdict = audit.evaluate(caption, "dog")
    assert verdict.status == audit.REVIEW_REQUIRED
    assert any("caption" in reason for reason in verdict.reasons)


def test_proper_names_and_name_phrases_are_refused():
    assert audit.proper_name("Treat Williams at a premiere", "treat") is True
    assert audit.proper_name("Trade-Tennessee bridge", "trade") is True
    assert audit.title_case_name("The Commercial") is True
    assert audit.evaluate(candidate(title="Treat Williams"), "treat").status \
        in {audit.REVIEW_REQUIRED, audit.REJECTED_SEMANTIC}
    verdict = audit.evaluate(candidate(title="Penny Market in Leipzig"), "penny")
    assert verdict.status != audit.APPROVED


def test_a_namesake_caption_is_no_longer_approved():
    # "Hurricane Able", "Honda Clarity", "Frantic Amber" are names that merely contain the
    # headword: the picture shows a storm, a car and a band, not what the card teaches.
    assert audit.proper_name("Hurricane Able", "able") is True
    assert audit.proper_name("Honda Clarity (24257532597)", "clarity") is True
    assert audit.proper_name("Slipper", "slipper") is False
    assert audit.evaluate(candidate(title="Hurricane Able"), "able").status != audit.APPROVED
    assert audit.evaluate(candidate(title="Slipper"), "slipper").status == audit.APPROVED


def test_unsafe_or_political_pictures_never_pass():
    graffiti = candidate(title="DENY graffiti", site_note="wall with fucking slogans")
    assert audit.evaluate(graffiti, "deny").status == audit.REJECTED_CONTENT
    rally = candidate(title="Opinion poll", site_note="campaign rally crowd")
    assert audit.evaluate(rally, "opinion").status != audit.APPROVED
    # A term that is the headword itself must not ban the word's own picture.
    assert audit.content_flags("gun shooting range", "gun") == []
    # "compare" surfaced a genital medical photo; it must never queue for a study card.
    anatomy = candidate(title="Flaccid penis to erect compare", provider_name="wikimedia")
    verdict = audit.evaluate(anatomy, "compare")
    assert verdict.status == audit.REJECTED_CONTENT
    assert any(reason.startswith("adult:") for reason in verdict.reasons)


def test_generated_pictures_always_need_a_human():
    generated = candidate(provider="generate", provider_name="pollinations", title="resilient",
                          license="AI 生成")
    assert audit.evaluate(generated, "resilient").status == audit.REVIEW_REQUIRED


def test_dated_or_id_suffixed_titles_never_auto_approve():
    """Each of these passed the label gate and turned out to be a band or a building."""
    for title, word in (("FAMOUS 2021", "famous"),
                        ("Squeeze 2020-02-26", "squeeze"),
                        ("Assimilation (14337535136)", "assimilation"),
                        ("Ornament (59277)", "ornament"),
                        ("Rule 380 at 6", "rule")):
        verdict = audit.evaluate(candidate(title=title), word)
        assert verdict.status == audit.REVIEW_REQUIRED, title
        assert "gate:title-noise" in verdict.reasons
    assert audit.title_noise_reasons("Dog") == []
    assert audit.title_noise_reasons("Dog in a park 2019") == ["title:year"]
    assert audit.title_noise_reasons("Rule 380 at 6") == ["title:digits"]
    # A clean label is still approved; the gate only removes evidence of an occasion.
    assert audit.evaluate(candidate(title="Dog"), "dog").status == audit.APPROVED


# ---------------------------------------------------------------- article context gate
def test_an_archive_scan_code_is_not_a_concept_picture():
    """Commons "File:Compromise (SAYRE 14497).jpg" is a 1920s film still, not 妥协."""
    film = candidate(title="Compromise",
                     source_url="https://commons.wikimedia.org/wiki/File:Compromise_(SAYRE_14497).jpg")
    verdict = audit.evaluate(film, "compromise")
    assert verdict.status == audit.REVIEW_REQUIRED
    assert "title:archive-code" in verdict.reasons and "gate:archive-code" in verdict.reasons
    # A plain Commons upload id is not an archive code and keeps the label gate.
    plain = candidate(title="Pin",
                      source_url="https://commons.wikimedia.org/wiki/File:Pin_(34485123960).jpg")
    assert audit.evaluate(plain, "pin").status == audit.APPROVED
    assert audit.archive_code_reasons("https://commons.wikimedia.org/wiki/File:Dog.jpg") == []
    assert audit.archive_code_reasons("File:X (14AB).jpg") == ["title:archive-code"]


def test_a_place_or_brand_article_is_not_the_word():
    assert audit.article_reasons({"found": True, "geo": True}, "nice") == ["article:geo"]
    assert audit.article_reasons({"found": True, "categories": ["Xerox", "Companies"]},
                                 "xerox") == ["article:entity:companies"]
    assert audit.article_reasons({"found": True, "categories": ["Units of length"]},
                                 "yard") == ["article:entity:units of length"]
    assert audit.article_reasons({"found": True, "disambiguation": True}, "work") == [
        "article:disambiguation"]
    # The word's own category must not reject the word.
    assert audit.article_reasons({"found": True, "categories": ["Companies"]}, "company") == []
    assert audit.article_reasons({"found": False}, "nice") == []
    assert audit.article_reasons({}, "nice") == []


def test_a_namesake_article_lead_image_is_rejected_although_the_title_matches():
    page = {"found": True, "geo": True}
    namesake = audit.evaluate(candidate(provider_name="wikipedia", title="Nice"),
                              "nice", True, page)
    assert namesake.status == audit.REJECTED_SEMANTIC
    assert "article:geo" in namesake.reasons and "gate:article" in namesake.reasons
    # Same candidate, article context says nothing wrong: the namesake rejection is gone,
    # but a Wikipedia lead never auto-approves any more — it queues for a human/vision gate.
    clean = audit.evaluate(candidate(provider_name="wikipedia", title="Nice"),
                           "nice", True, {"found": True, "categories": ["Cities in France"]})
    assert clean.status == audit.REVIEW_REQUIRED
    assert "gate:wikipedia-lead" in clean.reasons and "gate:article" not in clean.reasons


def test_a_wikipedia_lead_never_auto_approves_but_a_commons_label_does():
    """The artwork pollution (Analysis, Beauty, Knowledge...) came from article leads."""
    lead = candidate(provider_name="wikipedia", title="Dog",
                     url="https://upload.wikimedia.org/wikipedia/commons/a/ab/Dog.jpg")
    verdict = audit.evaluate(lead, "dog")
    assert verdict.status == audit.REVIEW_REQUIRED
    assert "gate:wikipedia-lead" in verdict.reasons
    # Commons search candidates keep the label gate: a clean filename still auto-approves.
    commons = candidate(provider_name="wikimedia", title="Dog")
    assert audit.evaluate(commons, "dog").status == audit.APPROVED
    # A Wikipedia lead that is a wrong entity is still rejected, not merely queued.
    place = audit.evaluate(candidate(provider_name="wikipedia", title="Nice"),
                           "nice", True, {"found": True, "geo": True})
    assert place.status == audit.REJECTED_SEMANTIC


def test_strict_mode_serves_only_approved(monkeypatch):
    monkeypatch.setattr(settings, "scene_audit_mode", "strict")
    assert audit.servable(audit.APPROVED) is True
    assert audit.servable(audit.REVIEW_REQUIRED) is False
    monkeypatch.setattr(settings, "scene_audit_mode", "balanced")
    assert audit.servable(audit.REVIEW_REQUIRED) is True
    assert audit.servable(audit.REJECTED_CONTENT) is False


# ---------------------------------------------------------------- serving
def test_strict_mode_refuses_a_caption_match_and_files_it_for_review(media, monkeypatch):
    async def fake_search(word):
        return [candidate(title="Dog running in the snow with a red collar")], []

    async def fake_download(item):
        return JPEG, "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)
    with pytest.raises(AppBusinessError) as failure:
        asyncio.run(scene.provide(scene.SceneImageRequest(word="dog")))
    assert failure.value.code == 50312
    assert "audit:" in str(failure.value.message)
    review = list((media / "_audit" / "review").glob("*.jpg"))
    assert review, "a refused candidate must still be available to the reviewer"


def test_a_slot_never_repeats_an_image(media, monkeypatch):
    async def fake_search(word):
        return [candidate(title="Dog"), candidate(title="Dog portrait",
                                                  url="https://upload.wikimedia.org/2.jpg")], []

    async def same_bytes(item):
        return JPEG, "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", same_bytes)
    first = asyncio.run(scene.provide(scene.SceneImageRequest(word="dog", variant=0)))
    assert first["audit_status"] == audit.APPROVED
    with pytest.raises(AppBusinessError) as failure:
        asyncio.run(scene.provide(scene.SceneImageRequest(word="dog", variant=1)))
    assert failure.value.code == 40912, "换一张 must say 没有更多 rather than repeat the file"


def test_variant_is_a_separate_asset_and_served_from_cache(media, monkeypatch):
    monkeypatch.setattr(settings, "scene_audit_mode", "balanced")
    async def fake_search(word):
        return [candidate(title="Dog"), candidate(title="Dog close-up",
                                                  url="https://upload.wikimedia.org/2.jpg")], []

    async def fake_download(item):
        return JPEG + item.url.encode(), "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)
    first = asyncio.run(scene.provide(scene.SceneImageRequest(word="dog", variant=0)))
    other = asyncio.run(scene.provide(scene.SceneImageRequest(word="dog", variant=1)))
    assert first["key"] == asset_id("dog", 0, 0)
    assert other["key"] == asset_id("dog", 0, 1)
    assert other["slot"] == 1 and other["cached"] is False
    again = asyncio.run(scene.provide(scene.SceneImageRequest(word="dog", variant=1)))
    assert again["cached"] is True


def test_sense_separates_bank_the_money_from_bank_the_river(media, monkeypatch):
    monkeypatch.setattr(settings, "scene_audit_mode", "balanced")
    async def fake_search(word):
        return [candidate(title="Bank building"), candidate(title="Bank of a river",
                                                            url="https://upload.wikimedia.org/2.jpg")], []

    async def fake_download(item):
        return JPEG + item.url.encode(), "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)
    money = asyncio.run(scene.provide(scene.SceneImageRequest(word="bank", sense=0)))
    river = asyncio.run(scene.provide(scene.SceneImageRequest(
        word="bank", sense=1, sentence="We walked along the river bank.")))
    assert money["key"] == asset_id("bank", 0, 0)
    assert money["title"] == "Bank building"
    assert river["key"] == asset_id("bank", 1, 0)
    assert river["sense"] == 1 and river["title"] == "Bank of a river"
    # A second sense with no context of its own must refuse rather than borrow sense 0.
    with pytest.raises(AppBusinessError):
        asyncio.run(scene.provide(scene.SceneImageRequest(word="bank", sense=2)))

def test_a_second_sense_without_context_is_never_generated(media, monkeypatch):
    """A sense we cannot describe must stay pictureless: generating invents the meaning."""
    async def empty_search(word):
        return [], []

    async def fake_free(request, prompt):
        raise AssertionError("a sense without context must not reach the generator")

    monkeypatch.setattr(settings, "scene_image_generate", True)
    monkeypatch.setattr(scene, "search", empty_search)
    monkeypatch.setattr(scene, "_generate_free", fake_free)
    with pytest.raises(AppBusinessError) as failure:
        asyncio.run(scene.provide(scene.SceneImageRequest(word="bank", sense=1)))
    assert failure.value.code == 50312
    assert "义项" in failure.value.message


# ---------------------------------------------------------------- failure classification
def test_statuses_are_classified_for_the_report():
    assert scene.classify_status(402) == "payment_required"
    assert scene.classify_status(403) == "forbidden"
    assert scene.classify_status(424) == "thumb_miss"
    assert scene.classify_status(429) == "rate_limited"
    assert scene.classify_status(503) == "server_error"


def test_a_dead_source_is_cooled_down_instead_of_hit_forever(monkeypatch):
    scene._source_health.clear()
    for _ in range(3):
        scene._note_source("wikimedia", "timeout")
    assert scene.source_open("wikimedia") is False
    assert scene.source_health()["wikimedia"]["cooling"] is True
    scene._note_source("wikimedia", None)
    assert scene.source_open("wikimedia") is True


def test_a_403_only_paces_and_never_shuts_the_source_down():
    """A forbidden answer comes from one file path, not the endpoint: batch B3 lost 56 of
    150 words to two-minute cooldowns triggered by three 403s."""
    scene._source_health.clear()
    for _ in range(6):
        scene._note_source("wikimedia", "forbidden")
    assert scene.source_open("wikimedia") is True
    assert scene.source_health()["wikimedia"]["errors"]["forbidden"] == 6


def test_search_skips_a_cooling_source(media, monkeypatch):
    async def commons(word):
        raise AssertionError("a cooling source must not be called")

    async def openverse(word):
        return [candidate(url="https://live.example/ok.jpg", provider_name="openverse")]

    monkeypatch.setattr(settings, "scene_image_openverse", True)
    monkeypatch.setattr(scene, "_wikipedia", lambda word: _empty())
    monkeypatch.setattr(scene, "_wikipedia_concept", lambda word: _empty())
    monkeypatch.setattr(scene, "_wikimedia", commons)
    monkeypatch.setattr(scene, "_openverse", openverse)
    for _ in range(3):
        scene._note_source("wikimedia", "timeout")
    found, notes = asyncio.run(scene.search("dog"))
    assert [item.url for item in found] == ["https://live.example/ok.jpg"]
    assert "wikimedia:cooling" in notes


async def _empty():
    return []


# ---------------------------------------------------------------- HTTP contract
def test_http_exposes_the_semantic_ids_and_audit_fields(media, monkeypatch):
    async def fake_search(word):
        return [candidate(title="Dog")], []

    async def fake_download(item):
        return JPEG, "jpg"

    monkeypatch.setattr(scene, "search", fake_search)
    monkeypatch.setattr(scene, "_download", fake_download)
    with TestClient(app) as client:
        payload = client.get("/api/v1/ai/scene-image",
                             params={"word": "dog", "sense": 0, "variant": 0}).json()["data"]
        assert payload["asset_id"] == payload["key"] == asset_id("dog", 0, 0)
        assert payload["audit_status"] == audit.APPROVED
        assert payload["sense"] == 0
        state = client.get("/api/v1/ai/scene-image/audit", params={"word": "dog"}).json()["data"]
        assert state["slots"] == 1 and state["mode"] == "strict"
        # 换一张 past the end must be a 409, not the same file.
        assert client.get("/api/v1/ai/scene-image",
                          params={"word": "dog", "variant": 1}).status_code == 409


# ---------------------------------------------------------------- human review
def scene_build_module(tmp_path, monkeypatch):
    """tools/scene_build.py is a script, so it is loaded by path and cached once."""
    import importlib.util
    from pathlib import Path
    cached = globals().get("_BUILD_MODULE")
    if cached is not None:
        monkeypatch.setattr(cached, "WORK", tmp_path / "not-yet-created" / "reports")
        return cached
    path = Path(__file__).resolve().parents[1] / "tools" / "scene_build.py"
    spec = importlib.util.spec_from_file_location("wf_scene_build", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    globals()["_BUILD_MODULE"] = module
    monkeypatch.setattr(module, "WORK", tmp_path / "not-yet-created" / "reports")
    return module


def _review_picture(media, digest: str, colour=(200, 40, 40)):
    from PIL import Image
    queue = media / "_audit" / "review"
    queue.mkdir(parents=True, exist_ok=True)
    path = queue / f"{digest}.jpg"
    Image.new("RGB", (800, 600), colour).save(path, quality=90)
    return path


def _review_json(tmp_path, payload: dict):
    import json
    path = tmp_path / "verdicts.json"
    path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    return path


def test_a_generated_fallback_never_reuses_an_external_slot(media, monkeypatch):
    """asset_id(word, sense, 0) collided across processes and overwrote an approved photo."""
    import json
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    scene._slots = None
    scene.media_root().mkdir(parents=True, exist_ok=True)
    claimed = asset_id("burger", 0, 0)
    (media / f"{claimed}.jpg").write_bytes(JPEG)
    (media / f"{claimed}.json").write_text(json.dumps({"word": "burger", "ext": "jpg"}),
                                          encoding="utf-8")
    assert scene._free_slot("burger", 0) == (1, asset_id("burger", 0, 1))


def test_slot_book_picks_up_an_external_review_batch(media, monkeypatch):
    """A review batch runs in another process; the server must not need a restart."""
    import json, os, time
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    scene._slots = None
    scene.slot_book()
    path = scene.slot_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps({"dog#s0": [{"asset": asset_id("dog", 0, 0)}]}),
                    encoding="utf-8")
    os.utime(path, (time.time() + 1, time.time() + 1))
    assert scene.slot_book()["dog#s0"][0]["asset"] == asset_id("dog", 0, 0)


def test_a_human_verdict_accepts_a_queued_picture(media, tmp_path, monkeypatch):
    """REVIEW_REQUIRED had no way back into the library: queued pictures stayed unusable."""
    import json
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    build = scene_build_module(tmp_path, monkeypatch)
    scene._slots = None
    picture = _review_picture(media, "abcdef0123456789")
    picture.with_suffix(".json").write_text(json.dumps({
        "word": "dog", "provider": "search", "provider_name": "wikimedia",
        "license": "CC BY 4.0", "author": "A. Photographer",
        "source_url": "https://commons.wikimedia.org/wiki/File:Dog.jpg"}, ensure_ascii=False),
        encoding="utf-8")
    index = audit.AuditIndex(media / "_audit" / "index.json")
    index.entries["rabcdef01234567"] = {"word": "dog", "sense": 0, "title": "Dog",
                                        "status": audit.REVIEW_REQUIRED,
                                        "reasons": ["title:label"]}
    index.save()

    verdicts = _review_json(tmp_path, {"reviewer": "visual",
                                       "accepts": [{"asset": "rabcdef01234567",
                                                    "note": "a dog"}]})
    summary = build.run_review(verdicts)
    assert summary["accepted"] == 1 and summary["promoted"] == 1
    assert not picture.exists(), "an accepted picture must leave the review queue"
    assert not picture.with_suffix(".json").exists(), "its queue sidecar leaves too"

    promoted = asset_id("dog", 0, 0)
    after = audit.AuditIndex(media / "_audit" / "index.json")
    assert after.entries[promoted]["status"] == audit.APPROVED
    assert after.entries[promoted]["reviewer"] == "visual"
    assert "rabcdef01234567" not in after.entries, "the queue entry is replaced, not duplicated"
    meta = json.loads(scene._meta_path(promoted).read_text(encoding="utf-8"))
    assert meta["audit_status"] == audit.APPROVED
    assert meta["audit_source"] == "review-visual" and meta["slot"] == 0
    assert meta["license"] == "CC BY 4.0" and meta["author"] == "A. Photographer"
    scene._slots = None
    assert scene.slot_book()["dog#s0"][0]["asset"] == promoted
    assert (scene.media_root() / f"{promoted}.jpg").exists()


def test_a_human_verdict_refuses_a_queued_picture(media, tmp_path, monkeypatch):
    """The other half of the queue: a wrong picture must leave the queue for quarantine."""
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    build = scene_build_module(tmp_path, monkeypatch)
    scene._slots = None
    picture = _review_picture(media, "fedcba9876543210", colour=(20, 20, 200))
    picture.with_suffix(".json").write_text('{"word": "algorithm", "license": "CC0"}',
                                            encoding="utf-8")
    index = audit.AuditIndex(media / "_audit" / "index.json")
    index.entries["rfedcba98765432"] = {"word": "algorithm", "sense": 0,
                                        "status": audit.REVIEW_REQUIRED}
    index.save()
    slot_file = media / "_audit" / "slots.json"
    slot_file.write_text(json.dumps({
        "algorithm#s0": [{"asset": "rfedcba98765432", "status": audit.REVIEW_REQUIRED}]},
        ensure_ascii=False), encoding="utf-8")
    scene._slots = None
    verdicts = _review_json(tmp_path, {"reviewer": "visual",
                                       "rejects": [{"asset": "rfedcba98765432",
                                                    "reason": "abstract blob, not 算法"}]})
    summary = build.run_review(verdicts)
    assert summary["withdrawn"] == 1
    assert not picture.exists()
    assert not picture.with_suffix(".json").exists(), "rejected queue sidecar leaves too"
    assert "algorithm#s0" not in json.loads(slot_file.read_text(encoding="utf-8")), \
        "a refused queue asset must not leave a ghost REVIEW slot"
    quarantined = list((media / "_quarantine").glob("fedcba9876543210.*"))
    assert len(quarantined) >= 2, "a refused queued picture and its sidecar are quarantined"
    after = audit.AuditIndex(media / "_audit" / "index.json")
    assert after.entries["rfedcba98765432"]["status"] == audit.REJECTED_SEMANTIC


# ---------------------------------------------------------------- overwrite lock
def _approved_picture(media, word: str) -> str:
    """Plant an APPROVED picture + sidecar exactly as the serving path stores it."""
    import json
    asset = asset_id(word, 0, 0)
    scene.media_root().mkdir(parents=True, exist_ok=True)
    (media / f"{asset}.jpg").write_bytes(JPEG)
    (media / f"{asset}.json").write_text(json.dumps({
        "key": asset, "asset_id": asset, "word": word, "sense": 0, "slot": 0,
        "ext": "jpg", "audit_status": audit.APPROVED, "license": "CC BY 4.0",
        "author": "A. Photographer"}, ensure_ascii=False), encoding="utf-8")
    return asset


def test_an_approved_slot_is_refused_without_force(media, monkeypatch):
    """The accident: a write aimed at an approved id replaced picture and sidecar."""
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    scene._slots = None
    asset = _approved_picture(media, "address")
    before = (media / f"{asset}.jpg").read_bytes()

    assert scene.protection_reason(asset) == "approved"
    with pytest.raises(scene.ProtectedAssetError):
        scene.guard_overwrite(asset)
    with pytest.raises(scene.ProtectedAssetError):
        scene._save(asset, "address", PNG, "jpg", candidate(), "p", "q",
                    sense=0, outcome=audit.Outcome(audit.APPROVED, 1.0, []))

    assert (media / f"{asset}.jpg").read_bytes() == before, "the picture must be untouched"
    assert scene.load_cached(asset)["audit_status"] == audit.APPROVED
    # Only an explicit force may replace it, and the caller has to ask for that.
    scene._save(asset, "address", PNG, "jpg", candidate(), "p", "q",
                sense=0, outcome=audit.Outcome(audit.APPROVED, 1.0, []), force=True)
    assert (media / f"{asset}.jpg").read_bytes() == PNG


def test_a_free_slot_is_not_protected(media, monkeypatch):
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    scene._slots = None
    free = asset_id("measure", 0, 1)
    assert scene.protection_reason(free) is None
    scene.guard_overwrite(free)  # must not raise


def test_refetch_refuses_an_approved_word_and_leaves_it_alone(media, tmp_path, monkeypatch):
    """The safe restore path: named words only, and an approved slot is off limits."""
    import json
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    build = scene_build_module(tmp_path, monkeypatch)
    scene._slots = None
    approved = _approved_picture(media, "burger")
    review = asset_id("address", 0, 0)
    (media / f"{review}.jpg").write_bytes(PNG)
    (media / f"{review}.json").write_text(json.dumps({
        "key": review, "word": "address", "ext": "jpg",
        "audit_status": audit.REVIEW_REQUIRED}, ensure_ascii=False), encoding="utf-8")
    slot_file = media / "_audit" / "slots.json"
    slot_file.parent.mkdir(parents=True, exist_ok=True)
    slot_file.write_text(json.dumps({
        "burger#s0": [{"asset": approved, "status": audit.APPROVED}],
        "address#s0": [{"asset": review, "status": audit.REVIEW_REQUIRED}]},
        ensure_ascii=False), encoding="utf-8")
    scene._slots = None

    result = asyncio.run(build.run_refetch(["burger", "address"], force=False, dry_run=True))

    by_word = {item["word"]: item for item in result["results"]}
    assert by_word["burger"]["result"] == "protected-approved"
    assert by_word["address"]["result"] == "would-refetch"
    assert (media / f"{approved}.jpg").read_bytes() == JPEG, "approved picture untouched"
    scene._slots = None
    assert scene.slot_book()["burger#s0"][0]["asset"] == approved


def test_reconcile_prunes_dead_slots_and_keeps_queued_and_approved(media, tmp_path, monkeypatch):
    """Ghost slots from refetch/promote must go, but a queued REVIEW can still be promoted."""
    import json
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    build = scene_build_module(tmp_path, monkeypatch)
    scene._slots = None
    media.mkdir(parents=True, exist_ok=True)
    approved = asset_id("burger", 0, 0)
    (media / f"{approved}.jpg").write_bytes(JPEG)
    (media / f"{approved}.json").write_text(json.dumps({
        "key": approved, "word": "burger", "sense": 0, "slot": 0, "ext": "jpg",
        "audit_status": audit.APPROVED, "license": "CC BY 4.0"}, ensure_ascii=False),
        encoding="utf-8")
    index_file = media / "_audit" / "index.json"
    index_file.parent.mkdir(parents=True, exist_ok=True)
    index_file.write_text(json.dumps({
        approved: {"status": audit.APPROVED, "word": "burger", "sense": 0}}, ensure_ascii=False),
        encoding="utf-8")
    queued = asset_id("dog", 0, 1)
    (media / "_audit" / "review").mkdir(parents=True, exist_ok=True)
    (media / "_audit" / "review" / f"{queued}.jpg").write_bytes(PNG)
    dead_review = asset_id("dog", 0, 2)
    dead_rejected = asset_id("dog", 0, 3)
    slot_file = media / "_audit" / "slots.json"
    slot_file.write_text(json.dumps({
        "burger#s0": [{"asset": approved, "status": audit.APPROVED}],
        "dog#s0": [
            {"asset": dead_rejected, "status": audit.REJECTED_SEMANTIC},
            {"asset": queued, "status": audit.REVIEW_REQUIRED},
            {"asset": dead_review, "status": audit.REVIEW_REQUIRED}]},
        ensure_ascii=False), encoding="utf-8")
    scene._slots = None

    summary = build.reconcile_slots()

    book = json.loads(slot_file.read_text(encoding="utf-8"))
    assert [s["asset"] for s in book["dog#s0"]] == [queued]
    assert [s["asset"] for s in book["burger#s0"]] == [approved]
    assert summary["pruned_dead_slots"] == 2
    assert summary["pruned_by_status"] == {"REJECTED_SEMANTIC": 1, "REVIEW_REQUIRED": 1}


def test_withdrawing_an_approved_picture_quarantines_it_from_the_queue(media, tmp_path,
                                                                       monkeypatch):
    """A wrong approved picture must not fall back into the review queue as a ghost REVIEW."""
    import json
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    build = scene_build_module(tmp_path, monkeypatch)
    scene._slots = None
    media.mkdir(parents=True, exist_ok=True)
    asset = asset_id("analysis", 0, 0)
    (media / f"{asset}.jpg").write_bytes(JPEG)
    (media / f"{asset}.json").write_text(json.dumps({
        "key": asset, "word": "analysis", "sense": 0, "slot": 0, "ext": "jpg",
        "audit_status": audit.APPROVED}, ensure_ascii=False), encoding="utf-8")
    index_file = media / "_audit" / "index.json"
    index_file.parent.mkdir(parents=True, exist_ok=True)
    index_file.write_text(json.dumps({
        asset: {"status": audit.APPROVED, "word": "analysis", "sense": 0,
                "title": "Analysis"}}, ensure_ascii=False), encoding="utf-8")
    slot_file = media / "_audit" / "slots.json"
    slot_file.write_text(json.dumps({
        "analysis#s0": [{"asset": asset, "status": audit.APPROVED}]}, ensure_ascii=False),
        encoding="utf-8")
    verdicts = tmp_path / "verdicts.json"
    verdicts.write_text(json.dumps({
        "reviewer": "qa", "rejects": [{"word": "analysis", "reason": "artwork"}]},
        ensure_ascii=False), encoding="utf-8")
    scene._slots = None

    build.run_review(verdicts)

    assert not (media / f"{asset}.jpg").exists()
    assert not (scene.review_dir() / f"{asset}.jpg").exists(), "not back in the review queue"
    assert list((media / "_quarantine").glob(f"{asset}.*")), "parked in quarantine"
    assert not (media / f"{asset}.json").exists(), "sidecar travels with the picture"
    assert "analysis#s0" not in json.loads(slot_file.read_text(encoding="utf-8"))
    index = json.loads(index_file.read_text(encoding="utf-8"))
    assert index[asset]["status"] == audit.REJECTED_SEMANTIC


def test_reconcile_parks_dead_queue_files_but_keeps_live_candidates(media, tmp_path, monkeypatch):
    """Refused and orphan queue pictures are parked; promotable ones and licence sidecars stay."""
    import json
    monkeypatch.setattr(settings, "scene_audit_dir", str(media / "_audit"))
    build = scene_build_module(tmp_path, monkeypatch)
    scene._slots = None
    media.mkdir(parents=True, exist_ok=True)
    queue = media / "_audit" / "review"
    queue.mkdir(parents=True, exist_ok=True)
    live_stem = "abcdef0123456789"
    live_key = "r" + live_stem[:15]
    (queue / f"{live_stem}.jpg").write_bytes(PNG)
    legacy_stem = "c91e0e56db1374ae"
    legacy_id = "rf9cffc1e23c4814"
    (queue / f"{legacy_stem}.jpg").write_bytes(PNG)
    dead_stem = "1111222233334444"
    dead_key = "r" + dead_stem[:15]
    (queue / f"{dead_stem}.jpg").write_bytes(JPEG)
    (queue / f"{dead_stem}.json").write_text("{}", encoding="utf-8")
    orphan_stem = "9999888877776666"
    (queue / f"{orphan_stem}.jpg").write_bytes(JPEG)
    (queue / "aabbccddeeff0011.json").write_text("{}", encoding="utf-8")
    (media / "_audit" / "index.json").write_text(json.dumps({
        live_key: {"status": audit.REVIEW_REQUIRED, "word": "telescope", "sense": 0},
        legacy_id: {"status": audit.REVIEW_REQUIRED, "word": "truth", "sense": 0,
                    "legacy_key": legacy_stem},
        dead_key: {"status": audit.REJECTED_SEMANTIC, "word": "underline", "sense": 0},
    }), encoding="utf-8")
    (media / "_audit" / "slots.json").write_text("{}", encoding="utf-8")

    summary = build.reconcile_slots()

    assert summary["queue_pruned"] == 2
    assert summary["queue_pruned_by_status"] == {"REJECTED_SEMANTIC": 1, "orphan": 1}
    assert (queue / f"{live_stem}.jpg").exists()
    assert (queue / f"{legacy_stem}.jpg").exists()
    assert not (queue / f"{dead_stem}.jpg").exists()
    assert not (queue / f"{dead_stem}.json").exists(), "sidecar follows its picture"
    assert not (queue / f"{orphan_stem}.jpg").exists()
    assert (queue / "aabbccddeeff0011.json").exists(), "licence provenance sidecar stays"
    assert len(list((media / "_quarantine").glob(f"queue-dead-*/{dead_stem}.*"))) == 2


