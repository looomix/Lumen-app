package engine

import (
	"fmt"
	"net"
	"strings"
)

// Validate checks a settings payload before it is persisted or applied.
func (s Settings) Validate() error {
	if !containsString(Protocols, s.Protocol) {
		return fmt.Errorf("unsupported protocol %q", s.Protocol)
	}
	if s.Mode != ModeSystemProxy && s.Mode != ModeTUN {
		return fmt.Errorf("unsupported mode %q", s.Mode)
	}
	if strings.TrimSpace(s.DNS) == "" || net.ParseIP(strings.TrimSpace(s.DNS)) == nil {
		return fmt.Errorf("dns must be a valid IP address")
	}
	if s.MTU < 1200 || s.MTU > 1500 {
		return fmt.Errorf("mtu must be between 1200 and 1500")
	}
	if s.MixedPort < 1024 || s.MixedPort > 65535 {
		return fmt.Errorf("mixed_port must be between 1024 and 65535")
	}
	if s.APIPort < 1024 || s.APIPort > 65535 {
		return fmt.Errorf("api_port must be between 1024 and 65535")
	}
	if s.MixedPort == s.APIPort {
		return fmt.Errorf("mixed_port and api_port must differ")
	}
	if s.SamplePerSubnet < 1 || s.SamplePerSubnet > 16 {
		return fmt.Errorf("sample_per_subnet must be between 1 and 16")
	}
	return nil
}

func containsString(list []string, v string) bool {
	for _, item := range list {
		if item == v {
			return true
		}
	}
	return false
}

func pendingFields(active, current Settings) []string {
	if active.SchemaVersion == 0 {
		return nil
	}
	var fields []string
	if active.Mode != current.Mode {
		fields = append(fields, "mode")
	}
	if active.Protocol != current.Protocol {
		fields = append(fields, "protocol")
	}
	if active.DNS != current.DNS {
		fields = append(fields, "dns")
	}
	if active.MTU != current.MTU {
		fields = append(fields, "mtu")
	}
	if active.MixedPort != current.MixedPort {
		fields = append(fields, "mixed_port")
	}
	if active.APIPort != current.APIPort {
		fields = append(fields, "api_port")
	}
	if active.IPv6 != current.IPv6 {
		fields = append(fields, "ipv6")
	}
	if active.SamplePerSubnet != current.SamplePerSubnet {
		fields = append(fields, "sample_per_subnet")
	}
	return fields
}

