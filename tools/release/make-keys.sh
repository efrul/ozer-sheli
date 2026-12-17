#!/usr/bin/env bash
# One-time creation of the release signing keys (docs/dev/release.md §4). Run it once, on a trusted machine.
#
#   tools/release/make-keys.sh <public-key-path> [--out-dir DIR] [--repo OWNER/REPO] [--alias NAME] [--dname DN]
#   tools/release/make-keys.sh android/app/src/main/assets/keys/packs.pub
#
# Creates, with keytool and openssl:
#   DIR/ozer-release.keystore   Android release keystore: PKCS12, RSA 4096, valid ~27 years, alias ozer-release
#   DIR/keystore-password.txt   its random password (in PKCS12 the key password is the same one)
#   DIR/ozer-packs.pem          Ed25519 private key that signs skill packs (PKCS#8 PEM)
#   <public-key-path>           the matching public key (PEM SubjectPublicKeyInfo). Commit this file.
#
# DIR defaults to ~/ozer-sheli-keys ($OZER_KEYS_DIR) and must be outside every git work tree, so secrets
# never enter a repository. Nothing is overwritten: if any target exists, the script stops before creating
# anything. At the end it prints the exact `gh secret set` commands; it never calls GitHub itself.
set -euo pipefail

die() {
  echo "make-keys.sh: $*" >&2
  exit 1
}

usage() {
  sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
}

pub=""
out_dir="${OZER_KEYS_DIR:-$HOME/ozer-sheli-keys}"
repo="${GITHUB_REPOSITORY:-efrul/ozer-sheli}"
alias_name="ozer-release"
dname="${OZER_KEY_DNAME:-CN=Ozer Sheli, O=Ozer Sheli}"

while [ $# -gt 0 ]; do
  case "$1" in
    --out-dir) out_dir="${2:?--out-dir needs a directory}"; shift 2 ;;
    --repo) repo="${2:?--repo needs OWNER/REPO}"; shift 2 ;;
    --alias) alias_name="${2:?--alias needs a name}"; shift 2 ;;
    --dname) dname="${2:?--dname needs a distinguished name}"; shift 2 ;;
    -h | --help) usage; exit 0 ;;
    -*) die "unknown option: $1 (see --help)" ;;
    *)
      [ -z "$pub" ] || die "give one public key path, not two"
      pub="$1"
      shift
      ;;
  esac
done
if [ -z "$pub" ]; then
  usage >&2
  exit 2
fi

for tool in keytool openssl; do
  command -v "$tool" >/dev/null 2>&1 || die "$tool is required (keytool comes with any JDK)"
done

absolute() {
  case "$1" in
    /*) printf '%s\n' "$1" ;;
    *) printf '%s/%s\n' "$PWD" "$1" ;;
  esac
}
out_dir="$(absolute "$out_dir")"
pub="$(absolute "$pub")"

# Secrets must never land in a repository (or a dotfiles repo in $HOME): refuse any git work tree.
probe="$out_dir"
while [ ! -d "$probe" ]; do probe="$(dirname "$probe")"; done
if command -v git >/dev/null 2>&1 && git -C "$probe" rev-parse --git-dir >/dev/null 2>&1; then
  die "$out_dir is inside a git repository ($(git -C "$probe" rev-parse --show-toplevel 2>/dev/null || echo "$probe")); pass --out-dir outside every repository"
fi

keystore="$out_dir/ozer-release.keystore"
password_file="$out_dir/keystore-password.txt"
pack_key="$out_dir/ozer-packs.pem"
for target in "$keystore" "$password_file" "$pack_key" "$pub"; do
  [ ! -e "$target" ] || die "$target already exists; refusing to overwrite (keys are created once, see docs/dev/release.md §4)"
done

umask 077
mkdir -p "$out_dir"
chmod 700 "$out_dir"

# Android release keystore. The password goes through the environment, never the command line.
OZER_STOREPASS="$(openssl rand -hex 24)"
export OZER_STOREPASS
printf '%s' "$OZER_STOREPASS" >"$password_file"
keytool -genkeypair -noprompt \
  -keystore "$keystore" -storetype PKCS12 -storepass:env OZER_STOREPASS \
  -alias "$alias_name" -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "$dname"
fingerprint="$(keytool -list -v -keystore "$keystore" -storepass:env OZER_STOREPASS -alias "$alias_name" |
  sed -n 's/^[[:space:]]*SHA256:[[:space:]]*//p' | head -n 1 | tr -d ':' | tr 'A-F' 'a-f')"
unset OZER_STOREPASS

# Ed25519 key for skill packs; only its public half goes into the app.
openssl genpkey -algorithm ed25519 -out "$pack_key"
(umask 022 && mkdir -p "$(dirname "$pub")" && openssl pkey -in "$pack_key" -pubout -out "$pub")
raw_public="$(openssl pkey -in "$pack_key" -pubout -outform DER | tail -c 32 | openssl base64 -A)"

q() { printf '%q' "$1"; }
cat <<EOF

Created. Keep these files secret, and back them up encrypted and offline (password manager + offline copy).
Without the keystore the app can never be updated again (docs/dev/release.md §4).
  $keystore    alias $alias_name
  $password_file
  $pack_key

Signing certificate SHA-256 (the "signer" in update.json; also needed for Google's developer verification):
  $fingerprint

Public pack key, to commit: $pub
  raw Ed25519 public key (base64, the last 32 bytes of its DER): $raw_public

Add the GitHub Actions secrets (gh must be logged in with admin rights on $repo):
  openssl base64 -A -in $(q "$keystore") | gh secret set ANDROID_KEYSTORE_BASE64 --repo $repo
  gh secret set ANDROID_KEYSTORE_PASSWORD --repo $repo < $(q "$password_file")
  gh secret set ANDROID_KEY_ALIAS --repo $repo --body $(q "$alias_name")
  gh secret set ANDROID_KEY_PASSWORD --repo $repo < $(q "$password_file")
  openssl base64 -A -in $(q "$pack_key") | gh secret set OZER_PACK_SIGNING_KEY --repo $repo

Then commit the public key in a PR:
  git add $(q "$pub")
EOF
