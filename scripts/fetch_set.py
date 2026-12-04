import argparse
import json
import re
import time
from pathlib import Path
import requests

# Scryfall requires a descriptive User-Agent header and polite request pacing.
HEADERS = {
    "User-Agent": "HelloAppCardFetcher/1.0 (github.com/android-test)",
    "Accept": "application/json",
}

# Ordered list matching the 8 card-type checkboxes in the Android UI.
CARD_TYPES = [
    "Creature",
    "Land",
    "Instant",
    "Sorcery",
    "Enchantment",
    "Artifact",
    "Planeswalker",
    "Battle",
]


def log(msg: str) -> None:
    """Print immediately so Codespaces/Actions logs do not buffer silently."""
    print(msg, flush=True)


def safe_filename(name: str, collector_number: str) -> str:
    """Build a filesystem-safe JPEG filename from collector number and card name."""
    cleaned = name.replace("//", "and").replace("/", "-").replace(":", "").strip()
    cleaned = re.sub(r"[^A-Za-z0-9._-]+", "_", cleaned).strip("_")
    num = re.sub(r"[^A-Za-z0-9_-]+", "_", collector_number).strip("_")
    return f"{num}_{cleaned}.jpg"


def extract_image_url(card: dict) -> str | None:
    """Return the 'normal' image URL for single-faced or double-faced cards."""
    if "image_uris" in card and "normal" in card["image_uris"]:
        return card["image_uris"]["normal"]
    if "card_faces" in card:
        for face in card["card_faces"]:
            if "image_uris" in face and "normal" in face["image_uris"]:
                return face["image_uris"]["normal"]
    return None


def extract_colors(card: dict) -> list[str]:
    """Return WUBRGC color codes for the card, defaulting to ['C'] if colorless."""
    colors = card.get("colors")
    # Double-faced cards often store per-face colors under card_faces instead of top-level colors.
    if colors is None and "card_faces" in card:
        merged = []
        for face in card["card_faces"]:
            for c in face.get("colors", []):
                if c not in merged:
                    merged.append(c)
        colors = merged
    if not colors:
        return ["C"]
    return [c for c in ["W", "U", "B", "R", "G", "C"] if c in colors]


def extract_types(type_line: str) -> list[str]:
    """Match card type_line words against the 8 supported card types."""
    found = []
    for t in CARD_TYPES:
        if re.search(rf"\b{re.escape(t)}\b", type_line):
            found.append(t)
    return found


def fetch_all_cards(code_lower: str) -> list[dict]:
    """Fetch every matching card page from Scryfall's search endpoint."""
    url: str | None = f"https://api.scryfall.com/cards/search?q=e:{code_lower}"
    cards: list[dict] = []
    page = 1

    while url:
        log(f"[API] Fetching page {page}: {url}")
        resp = requests.get(url, headers=HEADERS, timeout=20)
        # Raise on 4xx/5xx HTTP errors (e.g. invalid set code returns 404).
        resp.raise_for_status()
        payload = resp.json()

        if payload.get("object") == "error":
            raise RuntimeError(f"Scryfall API error: {payload.get('details')}")

        page_cards = payload.get("data", [])
        cards.extend(page_cards)
        log(f"[API] Page {page} returned {len(page_cards)} cards (total so far: {len(cards)})")

        url = payload.get("next_page") if payload.get("has_more") else None
        page += 1
        time.sleep(0.1)

    return cards


def fetch_set(set_code: str, output_root: Path, max_cards: int | None = None) -> None:
    """Download set images into <out>/<CODE>/images and write manifest.json."""
    code_upper = set_code.upper()
    code_lower = set_code.lower()
    set_dir = output_root / code_upper
    images_dir = set_dir / "images"
    images_dir.mkdir(parents=True, exist_ok=True)

    cards = fetch_all_cards(code_lower)
    if max_cards is not None:
        cards = cards[:max_cards]
        log(f"[INFO] Limiting download to first {len(cards)} cards")

    manifest_entries = []
    seen_files: set[str] = set()
    total = len(cards)

    for idx, card in enumerate(cards, start=1):
        image_url = extract_image_url(card)
        if not image_url:
            log(f"[SKIP {idx}/{total}] No image URL for {card.get('name', 'unknown')}")
            continue

        collector_number = str(card.get("collector_number", ""))
        filename = safe_filename(card.get("name", "card"), collector_number)
        # Prevent collisions when a set has multiple versions with the same name/number.
        if filename in seen_files:
            filename = f"{collector_number}_{len(seen_files)}_{filename}"
        seen_files.add(filename)

        dest_file = images_dir / filename
        if not dest_file.exists():
            log(f"[DL {idx}/{total}] {filename}")
            img_resp = requests.get(image_url, headers=HEADERS, timeout=20)
            img_resp.raise_for_status()
            dest_file.write_bytes(img_resp.content)
            # Small delay to respect Scryfall rate limits.
            time.sleep(0.1)
        else:
            log(f"[CACHED {idx}/{total}] {filename}")

        mv = int(float(card.get("cmc", 0)))
        type_line = card.get("type_line", "")

        manifest_entries.append(
            {
                "id": card.get("id", ""),
                "name": card.get("name", ""),
                "collector_number": collector_number,
                "file": f"images/{filename}",
                "colors": extract_colors(card),
                "mv": mv,
                "types": extract_types(type_line),
            }
        )

    manifest = {
        "set_code": code_upper,
        "count": len(manifest_entries),
        "cards": manifest_entries,
    }
    manifest_path = set_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    log(f"[DONE] Saved {len(manifest_entries)} cards and manifest to {set_dir}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Download set images and build manifest.json")
    parser.add_argument("set_code", help="3-letter set code, e.g. TRK or FRA")
    parser.add_argument("--out", default="dist-sets", help="Output directory")
    parser.add_argument(
        "--max-cards",
        type=int,
        default=None,
        help="Optional cap on number of cards to download (useful for quick testing)",
    )
    args = parser.parse_args()
    fetch_set(args.set_code, Path(args.out), max_cards=args.max_cards)


if __name__ == "__main__":
    main()