package engine

import (
	"bytes"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"math/big"
	"net/http"
	"strings"
	"time"
)

// Cloudflare WARP private API constants, matching the official Android client (a-6.35-4471).
const (
	apiURL      = "https://api.cloudflareclient.com"
	apiVersion  = "v0a4471"
	connectSNI  = "consumer-masque.cloudflareclient.com"
	connectURI  = "https://cloudflareaccess.com"
	registerMod = "PC"
	registerLoc = "en_US"

	keyTypeWG     = "curve25519"
	tunTypeWG     = "wireguard"
	keyTypeMasque = "secp256r1"
	tunTypeMasque = "masque"
)

var apiHeaders = map[string]string{
	"User-Agent":        "WARP for Android",
	"CF-Client-Version": "a-6.35-4471",
	"Content-Type":      "application/json; charset=UTF-8",
	"Connection":        "Keep-Alive",
}

// Profile holds all credentials needed for the MASQUE channel. Kotlin persists it after first registration
// and reuses it on every connect instead of re-registering (repeated registration is rate limited).
//
// Note: MASQUE requires a secp256r1 account key, incompatible with WireGuard's curve25519,
// so MASQUE registers a separate device while WireGuard keeps its own; they do not interfere.
type Profile struct {
	DeviceID string `json:"deviceId"`
	Token    string `json:"token"`
	KeySEC1  string `json:"keySec1"` // base64(SEC1 DER), ECDSA P-256 private key
	PeerKey  string `json:"peerKey"` // base64(PKIX DER), MASQUE gateway certificate public key for pinning
	AddrV4   string `json:"addrV4"`
	AddrV6   string `json:"addrV6"`
	LastGood string `json:"lastGood"` // last successful gateway, tried first next time
}

func (p *Profile) complete() bool {
	return p.DeviceID != "" && p.Token != "" && p.KeySEC1 != "" && p.PeerKey != ""
}

// parseProfile parses the JSON sent by Kotlin; an empty string means no profile yet.
func parseProfile(raw string) (*Profile, error) {
	if strings.TrimSpace(raw) == "" {
		return nil, errors.New("missing MASQUE profile; registration is required")
	}
	var p Profile
	if err := json.Unmarshal([]byte(raw), &p); err != nil {
		return nil, fmt.Errorf("failed to parse profile: %v", err)
	}
	if !p.complete() {
		return nil, errors.New("incomplete MASQUE profile; register again")
	}
	return &p, nil
}

func (p *Profile) marshal() string {
	b, _ := json.Marshal(p)
	return string(b)
}

type apiPeer struct {
	PublicKey string `json:"public_key"`
}

type apiAccount struct {
	ID     string `json:"id"`
	Token  string `json:"token"`
	Config struct {
		ClientID  string `json:"client_id"`
		Peers     []apiPeer
		Interface struct {
			Addresses struct {
				V4 string `json:"v4"`
				V6 string `json:"v6"`
			} `json:"addresses"`
		} `json:"interface"`
	} `json:"config"`
}

// newTLSConfig builds the MASQUE mTLS configuration:
//   - the client certificate is self-signed by the local ECDSA key (Cloudflare only checks the enrolled public key)
//   - the server certificate is pinned with public_key from the registration response, bypassing hostname checks (the SNI is not the gateway hostname)
func (p *Profile) newTLSConfig() (*tls.Config, error) {
	priv, err := parseECPrivate(p.KeySEC1)
	if err != nil {
		return nil, err
	}
	peer, err := parseECPublic(p.PeerKey)
	if err != nil {
		return nil, err
	}
	certDER, err := selfSignedCert(priv)
	if err != nil {
		return nil, err
	}

	cfg := &tls.Config{
		Certificates:       []tls.Certificate{{Certificate: [][]byte{certDER}, PrivateKey: priv}},
		ServerName:         connectSNI,
		NextProtos:         []string{"h3"},
		InsecureSkipVerify: true,
		VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
			if len(raw) == 0 {
				return errors.New("gateway presented no certificate; refusing to connect")
			}
			c, err := x509.ParseCertificate(raw[0])
			if err != nil {
				return err
			}
			got, ok := c.PublicKey.(*ecdsa.PublicKey)
			if !ok {
				return errors.New("gateway certificate is not ECDSA; refusing to connect")
			}
			if !got.Equal(peer) {
				return errors.New("gateway certificate public key does not match registration; possible man-in-the-middle")
			}
			return nil
		},
	}
	return cfg, nil
}

func selfSignedCert(priv *ecdsa.PrivateKey) ([]byte, error) {
	// Same as the official client: key binding only, no key usage extension, valid for one day (rebuilt per connect)
	return x509.CreateCertificate(rand.Reader, &x509.Certificate{
		SerialNumber: big.NewInt(0),
		NotBefore:    time.Now().Add(-time.Hour),
		NotAfter:     time.Now().Add(24 * time.Hour),
	}, &x509.Certificate{}, &priv.PublicKey, priv)
}

func parseECPrivate(b64 string) (*ecdsa.PrivateKey, error) {
	der, err := base64.StdEncoding.DecodeString(strings.TrimSpace(b64))
	if err != nil {
		return nil, fmt.Errorf("failed to base64-decode private key: %v", err)
	}
	if k, err := x509.ParseECPrivateKey(der); err == nil {
		return k, nil
	}
	if k, err := x509.ParsePKCS8PrivateKey(der); err == nil {
		if ec, ok := k.(*ecdsa.PrivateKey); ok {
			return ec, nil
		}
	}
	return nil, errors.New("unsupported private key format")
}

// parseECPublic accepts three forms: PEM text (raw API response), base64(PKIX DER) and an uncompressed point.
func parseECPublic(raw string) (*ecdsa.PublicKey, error) {
	s := strings.TrimSpace(raw)
	if blk, _ := pem.Decode([]byte(s)); blk != nil {
		s = base64.StdEncoding.EncodeToString(blk.Bytes)
	}
	der, err := base64.StdEncoding.DecodeString(s)
	if err != nil {
		return nil, fmt.Errorf("failed to base64-decode gateway public key: %v", err)
	}
	if k, err := x509.ParsePKIXPublicKey(der); err == nil {
		if ec, ok := k.(*ecdsa.PublicKey); ok {
			return ec, nil
		}
		return nil, errors.New("gateway public key is not ECDSA")
	}
	if len(der) == 65 && der[0] == 4 {
		curve := elliptic.P256()
		return &ecdsa.PublicKey{
			Curve: curve,
			X:     new(big.Int).SetBytes(der[1:33]),
			Y:     new(big.Int).SetBytes(der[33:]),
		}, nil
	}
	return nil, errors.New("unsupported gateway public key format")
}

// register has two steps: first register a device as WireGuard (get id/token), then swap that device's key
// to secp256r1 + masque (exactly what the official client does when MASQUE is enabled).
func register() (*Profile, error) {
	apiClient := &http.Client{Timeout: 20 * time.Second}

	wgPub := make([]byte, 32)
	serial := make([]byte, 8)
	if _, err := rand.Read(wgPub); err != nil {
		return nil, err
	}
	if _, err := rand.Read(serial); err != nil {
		return nil, err
	}

	var acct apiAccount
	body := map[string]string{
		"key":           base64.StdEncoding.EncodeToString(wgPub),
		"install_id":    "",
		"fcm_token":     "",
		"tos":           time.Now().Format("2006-01-02T15:04:05.000-07:00"),
		"model":         registerMod,
		"serial_number": hex.EncodeToString(serial),
		"os_version":    "",
		"key_type":      keyTypeWG,
		"tunnel_type":   tunTypeWG,
		"locale":        registerLoc,
	}
	if err := apiCall(apiClient, http.MethodPost, apiURL+"/"+apiVersion+"/reg", body, "", &acct); err != nil {
		return nil, fmt.Errorf("registration failed: %v", err)
	}
	if acct.ID == "" || acct.Token == "" {
		return nil, errors.New("registration response has no device id")
	}

	priv, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return nil, err
	}
	privDER, err := x509.MarshalECPrivateKey(priv)
	if err != nil {
		return nil, err
	}
	pubDER, err := x509.MarshalPKIXPublicKey(&priv.PublicKey)
	if err != nil {
		return nil, err
	}

	var enrolled apiAccount
	upd := map[string]string{
		"key":         base64.StdEncoding.EncodeToString(pubDER),
		"key_type":    keyTypeMasque,
		"tunnel_type": tunTypeMasque,
		"name":        "Lumen",
	}
	url := apiURL + "/" + apiVersion + "/reg/" + acct.ID
	if err := apiCall(apiClient, http.MethodPatch, url, upd, acct.Token, &enrolled); err != nil {
		return nil, fmt.Errorf("MASQUE key enrollment failed: %v", err)
	}

	if len(enrolled.Config.Peers) == 0 || enrolled.Config.Peers[0].PublicKey == "" {
		return nil, errors.New("enrollment response has no gateway public key")
	}

	p := &Profile{
		DeviceID: acct.ID,
		Token:    acct.Token,
		KeySEC1:  base64.StdEncoding.EncodeToString(privDER),
		PeerKey:  base64.StdEncoding.EncodeToString(mustPKIX(enrolled.Config.Peers[0].PublicKey)),
		AddrV4:   enrolled.Config.Interface.Addresses.V4,
		AddrV6:   enrolled.Config.Interface.Addresses.V6,
	}
	if p.AddrV4 == "" && p.AddrV6 == "" {
		return nil, errors.New("enrollment response has no device address")
	}
	logln("register ok: v4=%s v6=%s", p.AddrV4, p.AddrV6)
	return p, nil
}

// mustPKIX normalises the API public key (PEM or base64 DER) to PKIX DER.
func mustPKIX(raw string) []byte {
	if blk, _ := pem.Decode([]byte(strings.TrimSpace(raw))); blk != nil {
		return blk.Bytes
	}
	if der, err := base64.StdEncoding.DecodeString(strings.TrimSpace(raw)); err == nil {
		return der
	}
	return nil
}

func apiCall(client *http.Client, method, url string, payload any, token string, out any) error {
	raw, err := json.Marshal(payload)
	if err != nil {
		return err
	}
	req, err := http.NewRequest(method, url, bytes.NewReader(raw))
	if err != nil {
		return err
	}
	for k, v := range apiHeaders {
		req.Header.Set(k, v)
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}

	resp, err := client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()

	data, err := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
	if err != nil {
		return err
	}
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("HTTP %d: %s", resp.StatusCode, apiErrors(data))
	}
	return json.Unmarshal(data, out)
}

// apiErrors extracts messages from Cloudflare error responses for diagnosis (e.g. 1001 invalid key).
func apiErrors(body []byte) string {
	var e struct {
		Errors []struct {
			Code    int    `json:"code"`
			Message string `json:"message"`
		} `json:"errors"`
	}
	if err := json.Unmarshal(body, &e); err == nil && len(e.Errors) > 0 {
		parts := make([]string, 0, len(e.Errors))
		for _, item := range e.Errors {
			parts = append(parts, fmt.Sprintf("%d %s", item.Code, item.Message))
		}
		return strings.Join(parts, "; ")
	}
	if len(body) > 200 {
		body = body[:200]
	}
	return string(body)
}

// Register registers a new MASQUE device and returns the profile JSON to persist.
func Register() (string, error) {
	p, err := register()
	if err != nil {
		return "", err
	}
	return p.marshal(), nil
}
