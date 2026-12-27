#!/bin/bash
# TEST ONLY. Compatibility matrix: every golden license file (../resources/com/crosswalkdata/license/golden) read by
# every published PDI license jar, by the license code of the PDI branches and by this library. Prints a table; with
# --check, compares it with expected-matrix.md and exits 1 when they differ.
#
#   ./run-matrix.sh            print the table (and the full outcomes to matrix-details.tsv in the work folder)
#   ./run-matrix.sh --check    the same, then compare with expected-matrix.md
#
# Needs: java 17+, python3, git, gh (signed in, read access to crosswalk-data/pdi-build), curl.
# Published jars are copied out of the pdi-build release zips (only the jar is downloaded) into $COMPAT_CACHE
# (default ~/.cache/pdi-license-compat). Jars that were never a release asset can be added by hand:
#   COMPAT_EXTRA_JARS="1.0.0-rc.2=/path/kettle-license-1.0.0-rc.2.jar 2.0.0-rc.2=/path/kettle-license-2.0.0-rc.2.jar"
# Branch columns are built from a PDI checkout: COMPAT_PDI_REPO=<path> (required), COMPAT_REFS="label=ref ..."
# (default below; fetch the refs there first). The last column, "library", is this checkout.
#
# Published jars and PDI branches use the package the license module had in PDI; this library uses
# com.crosswalkdata.license. The format does not depend on the package, so the harness is compiled twice: once as it
# is, and once moved to the PDI package for the PDI jars.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
MODULE="$(cd "$HERE/../../.." && pwd)"
PDI_REPO="${COMPAT_PDI_REPO:?set COMPAT_PDI_REPO to a PDI checkout with the refs of COMPAT_REFS fetched}"
PDI_PACKAGE="org.pentaho.di.license"
CACHE="${COMPAT_CACHE:-$HOME/.cache/pdi-license-compat}"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/license-matrix.XXXXXX")"
RELEASE_REPO="crosswalk-data/pdi-build"
# column label = release tag : asset name
RELEASES="9.4.0.0-349=pdi-9.4.0.0-349:pdi-ce-9.4.0.0-349.zip
1.0.0=pdi-1.0.0:pdi-ce-1.0.0.zip
1.1.0=pdi-1.1.0:pdi-ce-1.1.0.zip
2.0.0=pdi-2.0.0:pdi-ce-2.0.0.zip
2.1.0=pdi-2.1.0:pdi-ce-2.1.0.zip
staging-trial-qa=staging-trial-20261118:pdi-ce-2.1.0-trial-qa.zip"
REFS="${COMPAT_REFS:-9.4-branch=origin/9.4-jdk21-cve 10.1-branch=origin/10.1-jdk21-cve PR-153=origin/feat/plugin-entitlements v4-final=origin/feat/license-v4-final}"
CHECK=false
[ "${1:-}" = "--check" ] && CHECK=true

mkdir -p "$CACHE" "$WORK/jars" "$WORK/harness"
echo "work folder: $WORK" >&2

# --- the jars under test -------------------------------------------------------------------------------------------
COLUMNS=()
while IFS= read -r line; do
  [ -z "$line" ] && continue
  label="${line%%=*}"; rest="${line#*=}"; tag="${rest%%:*}"; asset="${rest#*:}"
  jar="$CACHE/$tag-$asset.license.jar"
  if [ ! -s "$jar" ]; then
    id="$(gh api "repos/$RELEASE_REPO/releases/tags/$tag" -q ".assets[] | select(.name == \"$asset\") | .id")"
    url="$(curl -s -o /dev/null -D - -H "Authorization: Bearer $(gh auth token)" -H "Accept: application/octet-stream" \
      "https://api.github.com/repos/$RELEASE_REPO/releases/assets/$id" | awk 'tolower($1) == "location:" { print $2 }' | tr -d '\r')"
    python3 -I "$HERE/extract-jar.py" "$url" 'data-integration/lib/kettle-license-[^/]*\.jar$' "$jar"
  fi
  cp "$jar" "$WORK/jars/$label.jar"; COLUMNS+=("$label")
done <<< "$RELEASES"

for extra in ${COMPAT_EXTRA_JARS:-}; do
  label="${extra%%=*}"; cp "${extra#*=}" "$WORK/jars/$label.jar"; COLUMNS+=("$label")
done

build_jar() {   # build_jar <folder holding license/src/main> <jar to write>
  local src="$1" out="$2"
  mkdir -p "$out.classes"
  javac --release 17 -nowarn -d "$out.classes" $(find "$src/license/src/main/java" -name '*.java') 2> /dev/null
  cp -R "$src/license/src/main/resources/." "$out.classes/"
  (cd "$out.classes" && jar cf "$out" .)
}

for r in $REFS; do
  label="${r%%=*}"; ref="${r#*=}"
  mkdir -p "$WORK/src-$label"
  git -C "$PDI_REPO" archive "$ref" license/src/main | tar -x -C "$WORK/src-$label"
  build_jar "$WORK/src-$label" "$WORK/jars/$label.jar"; COLUMNS+=("$label")
done

# --- the harness: compiled against this checkout's license code, run against each jar alone ------------------------
mkdir -p "$WORK/src-here/license/src"
cp -R "$MODULE/src/main" "$WORK/src-here/license/src/"
build_jar "$WORK/src-here" "$WORK/here.jar"
cp "$WORK/here.jar" "$WORK/jars/library.jar"; COLUMNS+=("library")
T="$MODULE/src/test/java/com/crosswalkdata/license"
HARNESS="CompatMatrixColumn.java GoldenLicenses.java GoldenObservation.java"
javac --release 17 -nowarn -cp "$WORK/here.jar" -d "$WORK/harness" $(for f in $HARNESS; do echo "$T/$f"; done)
cp -R "$MODULE/src/test/resources/." "$WORK/harness/"

# the same harness and code in the PDI package, for the PDI jars
move_package() {   # move_package <source folder> <target folder>: rewrites package names and resource paths
  local from="$1" to="$2"
  mkdir -p "$to"
  (cd "$from" && find . -type f -name '*.java') | while IFS= read -r f; do
    mkdir -p "$to/$(dirname "$f")"
    sed -e "s|com\.crosswalkdata\.license|$PDI_PACKAGE|g" -e "s|com/crosswalkdata/license|${PDI_PACKAGE//.//}|g" \
      "$from/$f" > "$to/$f"
  done
}
move_package "$MODULE/src/main/java" "$WORK/pdi-src/main"
mkdir -p "$WORK/pdi-classes" "$WORK/pdi-harness/${PDI_PACKAGE//.//}" "$WORK/pdi-test"
javac --release 17 -nowarn -d "$WORK/pdi-classes" $(find "$WORK/pdi-src/main" -name '*.java')
for f in $HARNESS; do
  sed -e "s|com\.crosswalkdata\.license|$PDI_PACKAGE|g" -e "s|com/crosswalkdata/license|${PDI_PACKAGE//.//}|g" \
    "$T/$f" > "$WORK/pdi-test/$f"
done
javac --release 17 -nowarn -cp "$WORK/pdi-classes" -d "$WORK/pdi-harness" "$WORK"/pdi-test/*.java
cp -R "$MODULE/src/test/resources/com/crosswalkdata/license/." "$WORK/pdi-harness/${PDI_PACKAGE//.//}/"

for c in "${COLUMNS[@]}"; do
  if unzip -l "$WORK/jars/$c.jar" | grep -q 'com/crosswalkdata/license/LicenseVerifier.class'; then
    java -cp "$WORK/jars/$c.jar:$WORK/harness" com.crosswalkdata.license.CompatMatrixColumn > "$WORK/$c.tsv"
  else
    java -cp "$WORK/jars/$c.jar:$WORK/pdi-harness" "$PDI_PACKAGE.CompatMatrixColumn" > "$WORK/$c.tsv"
  fi
done

# --- the table -------------------------------------------------------------------------------------------------------
python3 -I - "$WORK" "${COLUMNS[@]}" > "$WORK/matrix.md" <<'EOF'
import sys
work, cols = sys.argv[1], sys.argv[2:]
data = {c: [l.rstrip("\n").split("\t") for l in open(f"{work}/{c}.tsv", encoding="utf-8")] for c in cols}
rows = [r[:4] for r in data[cols[0]]]
head = ["golden file", "check", "clock", "machine"] + cols
print("| " + " | ".join(head) + " |")
print("|" + "|".join("---" for _ in head) + "|")
with open(f"{work}/matrix-details.tsv", "w", encoding="utf-8") as details:
    for i, r in enumerate(rows):
        print("| " + " | ".join(r + [data[c][i][4] for c in cols]) + " |")
        for c in cols:
            details.write("\t".join([c] + data[c][i][:4] + [data[c][i][5]]) + "\n")
EOF
cat "$WORK/matrix.md"

if $CHECK; then
  if diff -u "$HERE/expected-matrix.md" "$WORK/matrix.md" >&2; then
    echo "matrix unchanged" >&2
  else
    echo "MATRIX CHANGED: a published or branch license jar reads a golden file differently than recorded" >&2
    exit 1
  fi
fi
