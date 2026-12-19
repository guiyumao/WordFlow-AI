"""Can Openverse be used without a key? List request, then the original file URL it hands back."""
import json

import httpx

HEADERS = {"User-Agent": "WordFlow/2.0 (vocabulary learning; contact: dev@wordflow.local)"}

with httpx.Client(timeout=40, follow_redirects=True, headers=HEADERS) as client:
    listing = client.get("https://api.openverse.org/v1/images/",
                         params={"q": "courage", "page_size": 5, "license_type": "all-cc"})
    print("list:", listing.status_code, listing.headers.get("content-type"))
    if listing.status_code == 200:
        data = listing.json()
        print("count:", data.get("result_count"))
        for item in data.get("results", [])[:3]:
            print(" -", item.get("title"), "|", item.get("license"), "|", item.get("width"), "x", item.get("height"))
            original = item.get("url")
            thumb = item.get("thumbnail")
            print("   url:", original)
            try:
                got = client.get(original, headers={**HEADERS, "Accept": "image/*"})
                print("   fetch:", got.status_code, got.headers.get("content-type"), len(got.content))
            except Exception as error:  # noqa: BLE001
                print("   fetch ERROR", type(error).__name__, error)
            if thumb:
                try:
                    got = client.get(thumb)
                    print("   thumb:", got.status_code, got.headers.get("content-type"), len(got.content))
                except Exception as error:  # noqa: BLE001
                    print("   thumb ERROR", type(error).__name__)
