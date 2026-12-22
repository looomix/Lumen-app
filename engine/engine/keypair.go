package engine

import (
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"errors"
)

// KeyPairBase64 generates an X25519 key pair (the curve WireGuard uses)
// and returns "privateBase64|publicBase64".
//
// Why this lives in the engine: Kotlin previously used wireguard-android's KeyPair class,
// which was removed together with libwg-go (two Go runtimes cannot coexist),
// and Android's built-in JCE lacks X25519 before API 33.
func KeyPairBase64() (string, error) {
	priv, err := ecdh.X25519().GenerateKey(rand.Reader)
	if err != nil {
		return "", errors.New("failed to generate X25519 key pair: " + err.Error())
	}
	pub := priv.PublicKey().Bytes()
	return base64.StdEncoding.EncodeToString(priv.Bytes()) + "|" +
		base64.StdEncoding.EncodeToString(pub), nil
}
