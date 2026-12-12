#!/usr/bin/env bash
# Builds the source deliverable ZIP. Excludes secrets, build output and signing keys.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p dist
python3 - <<'PY'
import os, zipfile
EXCLUDE_DIRS = {".git", ".gradle", "build", "dist", ".idea", "__pycache__", "node_modules"}
EXCLUDE_FILES = {"local.properties", "keystore.properties", ".freecode-source-ready"}
EXCLUDE_EXT = {".jks", ".keystore", ".log", ".apk", ".iml"}
out = "dist/ForgeLab-AI-source.zip"
count = 0
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
    for root, dirs, files in os.walk("."):
        dirs[:] = [d for d in dirs if d not in EXCLUDE_DIRS]
        for name in files:
            path = os.path.join(root, name)
            rel = os.path.relpath(path, ".")
            if name in EXCLUDE_FILES or os.path.splitext(name)[1] in EXCLUDE_EXT:
                continue
            if "/app/build/" in path or path.startswith("app/build/"):
                continue
            info = zipfile.ZipInfo.from_file(path, rel)
            info.compress_type = zipfile.ZIP_DEFLATED
            mode = 0o755 if (name in {"gradlew", "build.sh", "package.sh"} or rel.endswith(".sh")) else 0o644
            info.external_attr = (mode & 0xFFFF) << 16
            with open(path, "rb") as fh:
                zf.writestr(info, fh.read())
            count += 1
print(f"files={count} size={os.path.getsize(out)}")
PY
echo "Wrote dist/ForgeLab-AI-source.zip"
[ -f docs/TEST-REPORT.md ] && echo "Included test report: docs/TEST-REPORT.md"
