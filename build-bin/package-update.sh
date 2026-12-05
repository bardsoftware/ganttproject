#!/bin/bash
set -o errexit

REPO_ROOT=$(pwd)
echo "Work dir: $REPO_ROOT"
mkdir -p build/distributions
ls -l $REPO_ROOT/build/distributions
VERSION=$(cat ganttproject-builder/BUILD-HISTORY-MINOR | tail -n 1 | awk '{print $2}')
[[ -z "$VERSION" ]] && exit 1
echo "Building version $VERSION"
MODULES=$(cat ganttproject-builder/BUILD-HISTORY-MINOR | tail -n 1 | awk '{print $3}')
[[ -z "$MODULES" ]] && exit 1
echo "Will pick these modules: $MODULES"
echo "3.4.$VERSION" > ganttproject-builder/VERSION
./gradlew clean distbin
cd ganttproject-builder/dist-bin/plugins/
mkdir update-$VERSION
IFS=','
for m in $MODULES; do cp -R base/$m update-$VERSION/ ; done
echo "3.4.$VERSION" > update-$VERSION/VERSION
UPDATE_ZIP="update-$VERSION.zip"
zip -r "$UPDATE_ZIP" "update-$VERSION"
if [[ -z "${GPG_KEY_ID:-}" ]]; then
    echo "GPG_KEY_ID is required to sign the update" >&2
    exit 1
fi
if [[ -n "${GPG_PASSPHRASE:-}" ]]; then
    gpg --batch --yes --pinentry-mode loopback --passphrase "$GPG_PASSPHRASE" -a -b --default-key "$GPG_KEY_ID" "$UPDATE_ZIP"
else
    gpg --batch --yes -a -b --default-key "$GPG_KEY_ID" "$UPDATE_ZIP"
fi
SIGNATURE_FILE="$UPDATE_ZIP.asc"
METADATA_FILE="update-$VERSION.json"
UPDATE_URL="https://dl.ganttproject.biz/updates/$UPDATE_ZIP"
UPDATE_SIZE=$(stat -c '%s' "$UPDATE_ZIP")
UPDATE_DATE=$(date -u +%F)
SIGNATURE=$(base64 -w0 "$SIGNATURE_FILE")
python3 - "$METADATA_FILE" "3.4.$VERSION" "$UPDATE_URL" "$UPDATE_SIZE" "$UPDATE_DATE" "$SIGNATURE" <<'PY'
import json
import sys

metadata = [{
    "version": sys.argv[2],
    "url": sys.argv[3],
    "description": "",
    "size": int(sys.argv[4]),
    "date": sys.argv[5],
    "signature": sys.argv[6],
}]
with open(sys.argv[1], "w", encoding="utf-8") as metadata_file:
    json.dump(metadata, metadata_file, indent=2)
    metadata_file.write("\n")
PY

for file in "$UPDATE_ZIP" "$SIGNATURE_FILE" "$METADATA_FILE"; do
    gsutil cp "$file" gs://dl.ganttproject.biz/updates/
    gsutil acl ch -u AllUsers:R "gs://dl.ganttproject.biz/updates/$file"
done
