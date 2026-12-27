#!/usr/bin/env bash
# Builds Turtle's unsigned IPA (dist/Turtle.ipa) for sideloading. Needs a Mac with Xcode.
# With --simulator it builds dist/Turtle.app for the iOS simulator instead (a debug build for an
# Apple Silicon Mac), which turtle/scripts/ios-smoke.sh installs and starts.
#
# The app is upstream's Xcode project. Editing it would cost hook lines (turtle/HOOKS.md) and would
# conflict at every upstream merge, so this script copies iosApp/ into build/turtle-ios/ and changes
# the copy: the framework comes from :turtle-ui (which carries Shell and exports :shared), the
# Compose entry is Turtle's, and the name, id and version are Turtle's. Each change names the exact
# text it expects, and the build stops when upstream has moved that text.
set -euo pipefail

mode="ipa"
case "${1:-}" in
  "") ;;
  --simulator) mode="simulator" ;;
  *) echo "build-ios: unknown option $1 (the only one is --simulator)" >&2; exit 1 ;;
esac

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$root/build/turtle-ios"
dist="$root/dist"
app_name="Turtle"
bundle_id="$(awk -F= '$1 == "androidApplicationId" { print $2; exit }' "$root/turtle/branding.properties")"
version="$(awk -F= '$1 == "version" { print $2; exit }' "$root/turtle/branding.properties")"
[[ -n "$bundle_id" && "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "build-ios: turtle/branding.properties has no id or version" >&2; exit 1; }
command -v xcodebuild >/dev/null || { echo "build-ios: xcodebuild is missing (this needs macOS)" >&2; exit 1; }

# replace FILE FROM TO: every FROM in FILE becomes TO, as plain text. FROM must be there.
replace() {
  local file="$1"
  grep -qF -- "$2" "$file" || { echo "build-ios: upstream changed ${file#"$work"/}; it no longer has: $2" >&2; exit 1; }
  FROM="$2" TO="$3" perl -0pi -e 's/\Q$ENV{FROM}\E/$ENV{TO}/g' "$file"
}

# Every bundle inside the app (the widget) must carry Turtle's id, name and version, never Metrolist's.
check_widget() {
  local plugin
  for plugin in "$1"/PlugIns/*.appex; do
    [[ -d "$plugin" ]] || continue
    [[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$plugin/Info.plist")" == "$bundle_id".* ]]
    [[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleDisplayName' "$plugin/Info.plist")" == "$app_name" ]]
    [[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$plugin/Info.plist")" == "$version" ]]
    echo "build-ios: $(basename "$plugin") is $(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$plugin/Info.plist")"
  done
}

# No name or sentence iOS shows may still say Metrolist, in the app or its widget. What stays is
# lowercase: the link schemes and the name devices find each other by.
check_names() {
  local plist
  for plist in "$1/Info.plist" "$1"/PlugIns/*.appex/Info.plist; do
    [[ -f "$plist" ]] || continue
    if plutil -convert xml1 -o - "$plist" | grep -E '<string>[^<]*Metrolist'; then
      echo "build-ios: ${plist#"$1"/} still says Metrolist (above)" >&2
      exit 1
    fi
  done
}

rm -rf "$work"
mkdir -p "$work" "$dist"
cp -R "$root/iosApp" "$work/iosApp"
project="$work/iosApp/iosApp.xcodeproj/project.pbxproj"

# The Gradle step runs from the real repository, and builds Turtle's framework.
replace "$project" 'cd \"$SRCROOT/..\"' "cd \\\"$root\\\""
replace "$project" ':shared:embedAndSignAppleFrameworkForXcode' ':turtle-ui:embedAndSignAppleFrameworkForXcode'
replace "$project" '$(SRCROOT)/../shared/build/xcode-frameworks' "$root/turtle/ui/build/xcode-frameworks"
# Turtle's entry: upstream's root view controller, with Turtle loaded first (TurtleIos.kt).
replace "$work/iosApp/iosApp.swift" 'MainViewControllerKt.MainViewController()' 'TurtleIosKt.TurtleMainViewController()'
# Links go through Turtle first, which keeps a TV's sign-in link and passes the rest on. The app
# answers to that link's scheme.
replace "$work/iosApp/iosApp.swift" 'MainViewControllerKt.handleOpenUrl(' 'TurtleIosKt.turtleOpenUrl('
replace "$work/iosApp/Configuration/Info.plist" '<string>metrolist-auth</string>' '<string>metrolist-auth</string>
                <string>turtle-tv</string>'
# What iOS shows when it asks for the local network and the microphone. Upstream's file has the first
# question twice, and the list of things to look for on the network twice too. iOS keeps one of each,
# so both are made one here.
replace "$work/iosApp/Configuration/Info.plist" '    <key>NSBonjourServices</key>
    <array>
        <string>_fcast._tcp</string>
        <string>_googlecast._tcp</string>
    </array>
    <key>NSLocalNetworkUsageDescription</key>
    <string>Metrolist uses the local network to find nearby cast devices.</string>
' ''
replace "$work/iosApp/Configuration/Info.plist" '        <string>_metrolist-connect._tcp.</string>
' '        <string>_metrolist-connect._tcp.</string>
        <string>_fcast._tcp</string>
        <string>_googlecast._tcp</string>
'
replace "$work/iosApp/Configuration/Info.plist" 'Metrolist uses the local network to find nearby devices for Device Connect.' 'Turtle uses your home network to find your other devices and cast devices, and to sign in Turtle on a TV whose code you scanned.'
replace "$work/iosApp/Configuration/Info.plist" 'Metrolist uses the microphone' 'Turtle uses the microphone'
# Turtle is not the app for Metrolist's web links. (Only a signed build carries this at all.)
replace "$work/iosApp/Configuration/iosApp.entitlements" '<string>applinks:metrolist.cc</string>' ''
# Name, id and version.
replace "$work/iosApp/Configuration/Config.xcconfig" 'PRODUCT_NAME = Metrolist' "PRODUCT_NAME = $app_name"
replace "$work/iosApp/Configuration/Config.xcconfig" 'PRODUCT_BUNDLE_IDENTIFIER = com.metrolist.MetrolistApp' "PRODUCT_BUNDLE_IDENTIFIER = $bundle_id"
replace "$work/iosApp/Configuration/Info.plist" '<string>Metrolist</string>' "<string>$app_name</string>"
replace "$work/iosApp/Configuration/Info.plist" '<string>METROLIST_VERSION</string>' "<string>$version</string>"
# Upstream's Now Playing widget (since the 5 Dec 2026 merge) is a second bundle inside the app. Xcode
# refuses it unless its id starts with the app's, and the app hands it the playing song through a
# shared group, which must be Turtle's own and not Metrolist's.
widget="$work/iosApp/MetrolistWidget"
replace "$widget/MetrolistWidget.xcconfig" 'PRODUCT_NAME = MetrolistWidget' "PRODUCT_NAME = ${app_name}Widget"
replace "$widget/MetrolistWidget.xcconfig" 'PRODUCT_BUNDLE_IDENTIFIER = com.metrolist.MetrolistApp.widget' "PRODUCT_BUNDLE_IDENTIFIER = $bundle_id.widget"
replace "$work/iosApp/Configuration/Config.xcconfig" 'METROLIST_APP_GROUP_ID = group.com.metrolist.MetrolistApp' "METROLIST_APP_GROUP_ID = group.$bundle_id"
replace "$widget/Info.plist" '<string>Metrolist</string>' "<string>$app_name</string>"
replace "$widget/Info.plist" '<string>METROLIST_VERSION</string>' "<string>$version</string>"

if [[ "$mode" == "simulator" ]]; then
  # Signed to run locally ("-"), which needs no account. Built without signing, the app has no
  # entitlements, the keychain refuses it (error -34018), and upstream's settings stop the app at
  # launch (seen on the first simulator run, 5 Dec 2026). The IPA below stays unsigned: the
  # sideloading tool signs it, with the person's own Apple ID.
  echo "build-ios: building $app_name $version ($bundle_id) for the simulator"
  xcodebuild build \
    -project "$work/iosApp/iosApp.xcodeproj" \
    -scheme iosApp \
    -configuration Debug \
    -destination 'generic/platform=iOS Simulator' \
    -derivedDataPath "$work/DerivedData" \
    CODE_SIGNING_ALLOWED=YES \
    CODE_SIGNING_REQUIRED=NO \
    CODE_SIGN_IDENTITY=- \
    ARCHS=arm64 \
    ONLY_ACTIVE_ARCH=NO \
    COMPILER_INDEX_STORE_ENABLE=NO
  app="$(find "$work/DerivedData/Build/Products/Debug-iphonesimulator" -maxdepth 1 -name "*.app" -type d | head -n 1)"
  [[ -n "$app" && -d "$app" ]] || { echo "build-ios: the build left no .app" >&2; exit 1; }
  [[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$app/Info.plist")" == "$bundle_id" ]]
  [[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$app/Info.plist")" == "$version" ]]
  check_widget "$app"
  check_names "$app"
  codesign -d --entitlements - "$app" 2>&1 | head -n 40 || true
  rm -rf "$dist/$app_name.app"
  cp -R "$app" "$dist/$app_name.app"
  echo "build-ios: $dist/$app_name.app"
  exit 0
fi

archive="$work/$app_name.xcarchive"
echo "build-ios: archiving $app_name $version ($bundle_id), unsigned"
xcodebuild archive \
  -project "$work/iosApp/iosApp.xcodeproj" \
  -scheme iosApp \
  -configuration Release \
  -destination 'generic/platform=iOS' \
  -archivePath "$archive" \
  CODE_SIGNING_ALLOWED=NO \
  CODE_SIGNING_REQUIRED=NO \
  CODE_SIGN_IDENTITY="" \
  AD_HOC_CODE_SIGNING_ALLOWED=YES \
  ENABLE_DEBUG_DYLIB=NO \
  ARCHS=arm64 \
  COMPILER_INDEX_STORE_ENABLE=NO

app="$(find "$archive/Products/Applications" -name "*.app" -type d | head -n 1)"
[[ -n "$app" && -d "$app" ]] || { echo "build-ios: the archive holds no .app" >&2; exit 1; }
info="$app/Info.plist"
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$info")" == "$bundle_id" ]]
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleShortVersionString' "$info")" == "$version" ]]
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleDisplayName' "$info")" == "$app_name" ]]
[[ "$(/usr/libexec/PlistBuddy -c 'Print :DTPlatformName' "$info")" == "iphoneos" ]]
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleURLTypes:0:CFBundleURLSchemes' "$info")" == *turtle-tv* ]]
[[ -n "$(/usr/libexec/PlistBuddy -c 'Print :NSLocalNetworkUsageDescription' "$info")" ]]
lipo "$app/$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$info")" -verify_arch arm64
check_widget "$app"
check_names "$app"

rm -rf "$work/Payload" "$dist/$app_name.ipa"
mkdir -p "$work/Payload"
cp -R "$app" "$work/Payload/"
(cd "$work" && zip -qr "$dist/$app_name.ipa" Payload)
unzip -tq "$dist/$app_name.ipa"
echo "build-ios: $dist/$app_name.ipa"
