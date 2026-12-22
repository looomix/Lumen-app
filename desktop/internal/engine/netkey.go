package engine

import (
	"crypto/sha256"
	"encoding/hex"
	"net"
	"strings"
)

// networkKey identifies the physical/default network without exposing raw
// interface addresses. It is used to keep scan caches per network.
func networkKey() string {
	ifaces, err := net.Interfaces()
	if err != nil {
		return "default"
	}
	for _, iface := range ifaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		name := strings.ToLower(iface.Name)
		if isVirtualInterface(name) {
			continue
		}
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		for _, addr := range addrs {
			ipNet, ok := addr.(*net.IPNet)
			if !ok || ipNet.IP.IsLoopback() || ipNet.IP.IsLinkLocalUnicast() {
				continue
			}
			sum := sha256.Sum256([]byte(name + "|" + ipNet.String()))
			return hex.EncodeToString(sum[:8])
		}
	}
	return "default"
}

func isVirtualInterface(name string) bool {
	for _, marker := range []string{"loopback", "lumen", "tun", "utun", "wintun", "wireguard", "warp", "masque", "sing-box", "clash", "mihomo", "docker", "veth", "tailscale", "zerotier"} {
		if strings.Contains(name, marker) {
			return true
		}
	}
	return false
}
