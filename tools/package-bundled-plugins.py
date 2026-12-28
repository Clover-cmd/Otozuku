#!/usr/bin/env python3
"""Package bundled plugins and build the official Library index.

Usage: package-bundled-plugins.py <tag> <output-dir>
The index hashes are computed from the exact ZIP bytes uploaded to the
GitHub Release, so the app can verify downloads before installation.
"""
import hashlib, json, sys, zipfile
from pathlib import Path

root = Path(__file__).resolve().parents[1]
tag = sys.argv[1] if len(sys.argv) > 1 else "v2.0.0"
out = Path(sys.argv[2] if len(sys.argv) > 2 else "dist/plugins")
out.mkdir(parents=True, exist_ok=True)
plugins = []
for plugin_dir in sorted((root / "app/src/main/assets/plugins").iterdir()):
    if not plugin_dir.is_dir():
        continue
    manifest = json.loads((plugin_dir / "manifest.json").read_text())
    zip_path = out / f"{manifest['id']}-{manifest['version']}.zip"
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        for file in sorted(plugin_dir.rglob("*")):
            if file.is_file():
                info = zipfile.ZipInfo(file.relative_to(plugin_dir).as_posix(),
                                       date_time=(2026, 12, 28, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o644 << 16
                z.writestr(info, file.read_bytes())
    digest = hashlib.sha256(zip_path.read_bytes()).hexdigest()
    plugins.append({
        "id": manifest["id"], "name": manifest["name"], "version": manifest["version"],
        "author": manifest["author"], "description": manifest["description"],
        "downloadUrl": f"https://github.com/Clover-cmd/Otozuku/releases/download/{tag}/{zip_path.name}",
        "sha256": digest, "permissions": manifest.get("permissions", []),
        "category": manifest.get("category", "Utilitas"),
        "features": manifest.get("features", []),
    })
index = {"schema": 1, "name": "Library Resmi Otozuku", "plugins": plugins}
(out / "library-index.json").write_text(json.dumps(index, ensure_ascii=False, indent=2) + "\n")
print(f"Packaged {len(plugins)} plugins for {tag}")
