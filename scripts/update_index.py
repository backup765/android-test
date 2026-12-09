import argparse
import json
from datetime import date
from pathlib import Path


def update_index(
    index_path: Path,
    code: str,
    zip_url: str,
    name: str | None = None,
    version: int = 1,
) -> None:
    code_upper = code.upper()
    if index_path.exists():
        data = json.loads(index_path.read_text(encoding="utf-8"))
    else:
        data = {"updated_at": "", "sets": []}

    sets = [entry for entry in data.get("sets", []) if entry.get("code") != code_upper]
    sets.append(
        {
            "code": code_upper,
            "name": name or f"{code_upper} Set",
            "version": version,
            "zip_url": zip_url,
        }
    )
    sets.sort(key=lambda item: item["code"])

    data["updated_at"] = date.today().isoformat()
    data["sets"] = sets
    index_path.parent.mkdir(parents=True, exist_ok=True)
    index_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    print(f"Updated {index_path} with {code_upper}")


def main() -> None:
    parser = argparse.ArgumentParser(description="Add or update a set entry in sets-index.json")
    parser.add_argument("code", help="3-letter set code, e.g. TRK")
    parser.add_argument("zip_url", help="GitHub Release asset download URL for <CODE>-set.zip")
    parser.add_argument("--name", default=None, help="Optional display name")
    parser.add_argument("--version", type=int, default=1, help="Set version integer")
    parser.add_argument("--file", default="sets-index.json", help="Path to index JSON file")
    args = parser.parse_args()

    update_index(
        index_path=Path(args.file),
        code=args.code,
        zip_url=args.zip_url,
        name=args.name,
        version=args.version,
    )


if __name__ == "__main__":
    main()