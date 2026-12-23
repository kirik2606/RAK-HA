#!/usr/bin/env bash
# Debug CI only: generated local CA, never included in the release build.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && -n "${RUNNER_TEMP:-}" ]]
dir="$RUNNER_TEMP/rak-route"
mkdir -p "$dir"
umask 077
openssl req -x509 -newkey rsa:2048 -nodes -days 1 -sha256 -subj '/CN=Disposable RAK Android CI CA' -addext 'basicConstraints=critical,CA:TRUE' -addext 'keyUsage=critical,keyCertSign,cRLSign' -keyout "$dir/ca.key" -out "$dir/ca.pem" >/dev/null 2>&1
openssl req -new -newkey rsa:2048 -nodes -subj '/CN=127.0.0.1' -keyout "$dir/leaf.key" -out "$dir/leaf.csr" >/dev/null 2>&1
printf 'basicConstraints=critical,CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\nsubjectAltName=IP:127.0.0.1,IP:10.0.2.2\n' > "$dir/leaf.ext"
openssl x509 -req -in "$dir/leaf.csr" -CA "$dir/ca.pem" -CAkey "$dir/ca.key" -CAcreateserial -days 1 -sha256 -extfile "$dir/leaf.ext" -out "$dir/leaf.pem" >/dev/null 2>&1
rm -f "$dir/ca.key" "$dir/leaf.csr"
test ! -e app/src/debug/AndroidManifest.xml
mkdir -p app/src/debug/res/raw app/src/debug/res/xml
cp "$dir/ca.pem" app/src/debug/res/raw/rak_ci_ca.pem
cat > app/src/debug/AndroidManifest.xml <<'XML'
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
  <application android:networkSecurityConfig="@xml/rak_ci_network"/>
</manifest>
XML
# Preserve full-only components in the normal test build without adding them to the SE debug variant.
mkdir -p app/src/fullFixture
sed 's#<application>#<application android:networkSecurityConfig="@xml/rak_ci_network">#' app/src/full/AndroidManifest.xml > app/src/fullFixture/AndroidManifest.xml
cat > app/src/debug/res/xml/rak_ci_network.xml <<'XML'
<network-security-config>
  <base-config cleartextTrafficPermitted="false">
    <trust-anchors><certificates src="system"/><certificates src="@raw/rak_ci_ca"/></trust-anchors>
  </base-config>
</network-security-config>
XML
