#!/usr/bin/env bash
# Generates the federated catalog's identity once: an RSA key and a self-signed certificate shaped like the
# ds-protocol agents' ones (Heimdall in Light trust mode accepts it), plus the files its Fafnir wallet reads.
# Idempotent: an existing identity is kept. Output in .run/identity (git-ignored).
set -euo pipefail
cd "$(dirname "$0")/.."
DIR=.run/identity
SECRETS=$DIR/secrets
mkdir -p "$SECRETS"

if [[ ! -f $DIR/private_key.pem ]]; then
    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$DIR/private_key.pem" 2>/dev/null
    openssl req -x509 -new -key "$DIR/private_key.pem" -days 365 -sha256 -out "$DIR/cert.pem" \
        -subj "/CN=EunomiaFederatedCatalog.com/O=EunomiaFederatedCatalog/C=ES/organizationIdentifier=VATES-987654321" \
        -addext "basicConstraints=critical,CA:TRUE" 2>/dev/null
    echo "FC identity created in $DIR"
else
    echo "FC identity already in $DIR"
fi

# the Fafnir wallet signs OID4VCI proofs with the holder key and reads it from /app/vault/secrets
jq -n --rawfile pem "$DIR/private_key.pem" '{pem:$pem, crv:null, kty:"RSA"}' > "$SECRETS/private_key.json.example"
jq -n '{user:"fc_wallet", password:"fc_wallet", name:"fc_wallet"}' > "$SECRETS/db.json.example"

# did:jwk of the key, as the Fafnir wallet builds it ({"e","kty","n"} in that order, base64url without padding)
python3 -I - "$(openssl rsa -in "$DIR/private_key.pem" -noout -modulus | cut -d= -f2)" "$(openssl rsa -in "$DIR/private_key.pem" -noout -text 2>/dev/null | sed -n 's/^publicExponent: \([0-9]*\).*/\1/p')" > "$DIR/did" <<'PY'
import base64, sys
b64 = lambda raw: base64.urlsafe_b64encode(raw).rstrip(b"=").decode()
n = bytes.fromhex(sys.argv[1])
e = int(sys.argv[2]).to_bytes((int(sys.argv[2]).bit_length() + 7) // 8, "big")
print("did:jwk:" + b64(('{"e":"%s","kty":"RSA","n":"%s"}' % (b64(e), b64(n))).encode()))
PY
echo "FC DID: $(cut -c1-60 "$DIR/did")..."
