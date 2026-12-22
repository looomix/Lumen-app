package engine

import (
	"regexp"
	"strings"
)

var (
	reQuotedSecret = regexp.MustCompile(`(?i)("?(?:private[_-]?key|token|secret|password|authorization|psk|pre[_-]?shared[_-]?key|session)"?\s*[:=]\s*")([^"]+)(")`)
	rePlainSecret  = regexp.MustCompile(`(?i)\b(private[_-]?key|token|secret|password|authorization|psk|pre[_-]?shared[_-]?key)\s*[:=]\s*(?:Bearer\s+)?([^\s,;}"']+)`)
	reBearer       = regexp.MustCompile(`(?i)\bBearer\s+[A-Za-z0-9._~+/=-]{8,}`)
	rePEM          = regexp.MustCompile(`(?s)-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----`)
	reLongKey      = regexp.MustCompile(`\b[A-Za-z0-9+/]{40,}={0,2}\b`)
)

// Redact masks credentials, tokens and key material before anything enters a log.
func Redact(text string) string {
	if text == "" {
		return text
	}
	out := rePEM.ReplaceAllString(text, "[redacted private key]")
	out = reQuotedSecret.ReplaceAllString(out, `${1}••••${3}`)
	out = rePlainSecret.ReplaceAllString(out, `${1}=••••`)
	out = reBearer.ReplaceAllString(out, "Bearer ••••")
	out = reLongKey.ReplaceAllStringFunc(out, func(m string) string {
		// Keep ordinary long words readable; only mask base64/hex-looking keys.
		if strings.IndexAny(m, "+/=") >= 0 || (len(m) >= 44 && looksMixedCase(m)) {
			return "••••"
		}
		return m
	})
	return out
}

func looksMixedCase(s string) bool {
	var lower, upper, digit bool
	for _, r := range s {
		switch {
		case r >= 'a' && r <= 'z':
			lower = true
		case r >= 'A' && r <= 'Z':
			upper = true
		case r >= '0' && r <= '9':
			digit = true
		}
	}
	return lower && upper && digit
}
