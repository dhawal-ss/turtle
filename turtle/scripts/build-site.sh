#!/usr/bin/env bash
# Puts Turtle's web pages together in one folder, ready to copy to the site that serves
# dhawal.org/turtle/ (the folder becomes that site's public/turtle/).
# Usage: build-site.sh <output folder>
# The pages are turtle/site/, with their screenshots as WebP in turtle/site/images/ (made from
# turtle/docs/images/, the README's PNGs, at the size the page shows them). Fonts and the icon come
# from where the app keeps them, and the PNG hero is only the share image.
set -euo pipefail
out="${1:?usage: build-site.sh <output folder>}"
root="$(cd "$(dirname "$0")/../.." && pwd)"
rm -rf "$out"
mkdir -p "$out/privacy" "$out/fonts" "$out/images"
cp "$root/turtle/site/index.html" "$root/turtle/site/site.css" "$out/"
cp "$root/turtle/site/privacy/index.html" "$out/privacy/"
cp "$root"/turtle/ui/src/commonMain/composeResources/font/{inter,space_grotesk,jetbrains_mono}.ttf "$out/fonts/"
cp "$root"/turtle/site/images/*.webp "$out/images/"
cp "$root/turtle/docs/images/hero.png" "$out/images/"
cp "$root/assets/ic_launcher-playstore.png" "$out/icon.png"
# Every local file a page points at must be in the folder.
missing=0
for page in "$out/index.html" "$out/privacy/index.html"; do
  dir="$(dirname "$page")"
  for ref in $(grep -o '\(src\|href\)="[^"#:]*\.\(png\|webp\|css\|ttf\)"' "$page" | sed 's/^[a-z]*="//; s/"$//'); do
    [ -f "$dir/$ref" ] || { echo "missing: $ref (from ${page#$out/})" >&2; missing=1; }
  done
done
[ "$missing" -eq 0 ] || exit 1
echo "Site written to $out"
