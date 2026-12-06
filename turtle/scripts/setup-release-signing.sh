#!/usr/bin/env bash
# One-time Android release signing setup for Turtle (turtle/docs/release.md, "One-time setup").
#
#   bash turtle/scripts/setup-release-signing.sh [keystore path]
#
# 1. Makes the release key with keytool, outside the repository (default:
#    ~/turtle-release-keys/turtle-release.jks). If the file is already there, it is reused.
# 2. Writes its certificate's SHA-256 to turtle/release/signing-cert.sha256 (commit that file).
# 3. Sets the four repository secrets the release workflow reads, with the GitHub CLI.
#
# The password is typed here, twice, and goes straight to keytool and gh through environment
# variables and stdin: it is never written to disk, put on a command line or printed.
#
# TURTLE_SIGNING_DRY_RUN=1 makes the key and prints the pin but writes nothing in the repository and
# sets no secrets (for trying the script with a throwaway key).
set -euo pipefail

# pwd gives Git Bash's /d/... form on Windows, so it compares with realpath below.
repo_root=$(cd "$(git rev-parse --show-toplevel)" && pwd)
keystore=${1:-"$HOME/turtle-release-keys/turtle-release.jks"}
alias_name=turtle
repository=$(sed -n 's/.*const val REPOSITORY = "\(.*\)".*/\1/p' \
  "$repo_root/turtle/bridge/src/commonMain/kotlin/app/turtleplayer/bridge/TurtleRelease.kt")
dry_run=${TURTLE_SIGNING_DRY_RUN:-0}

die() { echo "error: $*" >&2; exit 1; }

keytool_bin=keytool
for candidate in "${JAVA_HOME:-}/bin/keytool" "${JAVA_HOME:-}/bin/keytool.exe"; do
  [[ -n "${JAVA_HOME:-}" && -x "$candidate" ]] && keytool_bin=$candidate
done
command -v "$keytool_bin" > /dev/null || die "keytool not found. Set JAVA_HOME to a JDK."
[[ -n "$repository" ]] || die "could not read TurtleRelease.REPOSITORY"

keystore_abs=$(realpath -m "$keystore")
case "$keystore_abs" in
  "$repo_root"/*) die "keep the key outside the repository (got $keystore_abs)" ;;
esac

if [[ "$dry_run" != 1 ]]; then
  command -v gh > /dev/null || die "the GitHub CLI (gh) is needed to set the secrets"
  gh auth status > /dev/null 2>&1 || die "run 'gh auth login' first"
fi

echo "Repository: $repository"
echo "Key file:   $keystore_abs"
[[ "$dry_run" == 1 ]] && echo "Dry run: nothing in the repository or its secrets will change."
echo

read -r -s -p "Key password (12 characters or more): " TURTLE_SIGNING_PASSWORD; echo
if [[ ! -f "$keystore" ]]; then
  read -r -s -p "Type it again: " again; echo
  [[ "$TURTLE_SIGNING_PASSWORD" == "$again" ]] || die "the passwords don't match"
fi
unset again
(( ${#TURTLE_SIGNING_PASSWORD} >= 12 )) || die "use 12 characters or more"
export TURTLE_SIGNING_PASSWORD

if [[ -f "$keystore" ]]; then
  echo "Using the existing key file."
else
  mkdir -p "$(dirname "$keystore")"
  # PKCS12 (keytool's default) keeps one password for the file and the key.
  "$keytool_bin" -genkeypair -keystore "$keystore" -alias "$alias_name" \
    -keyalg RSA -keysize 4096 -validity 36500 \
    -dname "CN=Turtle, O=Turtle" \
    -storepass:env TURTLE_SIGNING_PASSWORD -keypass:env TURTLE_SIGNING_PASSWORD > /dev/null 2>&1 \
    || die "keytool could not make the key"
  echo "Made the key."
fi

digest=$("$keytool_bin" -list -v -keystore "$keystore" -alias "$alias_name" \
  -storepass:env TURTLE_SIGNING_PASSWORD 2> /dev/null \
  | sed -n 's/^[[:space:]]*SHA256:[[:space:]]*//p' | head -n1 | tr -d ' :\r' | tr 'A-F' 'a-f') || digest=
[[ "$digest" =~ ^[0-9a-f]{64}$ ]] || die "couldn't read the certificate (wrong password?)"
echo "Certificate SHA-256: $digest"

if [[ "$dry_run" == 1 ]]; then
  unset TURTLE_SIGNING_PASSWORD
  echo "Dry run done."
  exit 0
fi

printf '%s\n' "$digest" > "$repo_root/turtle/release/signing-cert.sha256"
echo "Wrote turtle/release/signing-cert.sha256"

base64 -w0 "$keystore" | gh secret set TURTLE_KEYSTORE_BASE64 --repo "$repository"
printf '%s' "$TURTLE_SIGNING_PASSWORD" | gh secret set KEYSTORE_PASSWORD --repo "$repository"
printf '%s' "$TURTLE_SIGNING_PASSWORD" | gh secret set KEY_PASSWORD --repo "$repository"
printf '%s' "$alias_name" | gh secret set KEY_ALIAS --repo "$repository"
unset TURTLE_SIGNING_PASSWORD
echo "Set TURTLE_KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_PASSWORD and KEY_ALIAS on $repository."

cat <<EOF

Next:
  1. Copy $keystore_abs and its password to two safe places (for example an
     encrypted USB drive and a password manager). Lose them and no installed copy can update again.
  2. Commit the pin:
       git add turtle/release/signing-cert.sha256
       git commit -m "chore(turtle-release): pin the Android signing certificate"
EOF
