#!/usr/bin/env bash
# The renaming itself, on an unpacked AppImage. Called by name-linux-app.sh; on its own it needs no
# Linux, so turtle/scripts/test-name-linux.sh can check it anywhere.
#
#   bash turtle/scripts/name-linux-appdir.sh <AppDir>
set -euo pipefail

dir="${1:?usage: name-linux-appdir.sh <AppDir>}"
for file in AppRun Metrolist.desktop Metrolist.png bin/Metrolist bin/Metrolist.bin lib/app/Metrolist.bin.cfg; do
  [[ -f "$dir/$file" ]] || { echo "error: the AppImage has no $file, so its layout changed. Read this script again before shipping." >&2; exit 1; }
done

rm -f "$dir/.DirIcon"
find "$dir/bin" "$dir/lib" "$dir" -maxdepth 2 -name 'Metrolist*' \( -type f -o -type l \) -not -name '*.jar' -not -path "$dir/lib/runtime/*" -print0 |
  sort -zu |
  while IFS= read -r -d '' file; do
    mv "$file" "$(dirname "$file")/Turtle${file##*/Metrolist}"
  done

# The menu entry: what it starts, its icon, and the window it belongs to.
sed -i -e 's/^Exec=Metrolist /Exec=Turtle /' -e 's/^Icon=Metrolist$/Icon=Turtle/' -e 's/^StartupWMClass=Metrolist$/StartupWMClass=Turtle/' "$dir/Turtle.desktop"

# The launcher script. Run from an unpacked AppImage, the app is told where this script is, because
# upstream's code looks for it under upstream's name.
sed -i -e 's/Metrolist\.bin/Turtle.bin/g' \
  -e 's|^exec "\$DIR/Turtle\.bin"|[ -n "${APPIMAGE:-}" ] \|\| export METROLIST_LAUNCHER="$DIR/Turtle"\n&|' "$dir/bin/Turtle"

# AppRun puts the menu entry and icon in the listener's home folder, under these names. Turtle up to
# 0.1.3 put them there as Metrolist, so that entry goes when it is Turtle's: by its name, or because
# it starts this same file. Upstream's own stays.
sed -i -e 's/Metrolist/Turtle/g' "$dir/AppRun"
awk '
  /^install_desktop_entry \|\|/ {
    print "remove_old_entry() {"
    print "    [ -n \"${target:-}\" ] && [ -f \"$target\" ] || return 0"
    print "    old=\"${target%/*}/Metrolist.desktop\""
    print "    grep -qx \"X-Metrolist-AppImage=true\" \"$old\" 2>/dev/null || return 0"
    print "    grep -qx \"Name=Turtle\" \"$old\" || grep -qxF \"Exec=env \\\"${launcher:-}\\\" %u\" \"$old\" || return 0"
    print "    rm -f \"$old\" \"$data_home/icons/hicolor/512x512/apps/Metrolist.png\""
    print "}"
    print ""
    print "if install_desktop_entry; then remove_old_entry; else printf \"%s\\n\" \"Turtle could not install its AppImage desktop entry\" >&2; fi"
    found = 1
    next
  }
  { print }
  END { exit !found }
' "$dir/AppRun" > "$dir/AppRun.new" || { echo "error: AppRun changed. Read this script again before shipping." >&2; exit 1; }
cat "$dir/AppRun.new" > "$dir/AppRun" # keeps it executable
rm "$dir/AppRun.new"

for line in 'Name=Turtle' 'Exec=Turtle %u' 'Icon=Turtle' 'StartupWMClass=Turtle'; do
  grep -qxF "$line" "$dir/Turtle.desktop" || { echo "error: the menu entry has no line $line" >&2; exit 1; }
done
grep -qF 'exec "$DIR/Turtle.bin"' "$dir/bin/Turtle" || { echo "error: the launcher script does not start Turtle.bin" >&2; exit 1; }
grep -qF 'exec "$APPDIR/bin/Turtle"' "$dir/AppRun" || { echo "error: AppRun does not start bin/Turtle" >&2; exit 1; }
if find "$dir" -name 'Metrolist*' -not -name '*.jar' -not -path "$dir/lib/runtime/*" -not -path "$dir/lib/app/resources/*" | grep .; then
  echo "error: these are still called Metrolist" >&2
  exit 1
fi
