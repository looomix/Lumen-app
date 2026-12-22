package engine

import (
	"encoding/json"
	"testing"
)

/*
plan_test.go contains pure logic tests: no network, no cgo, runs on any platform.
It guards four things that are easy to break:
  1. Dial order (user-selected / last good / probe results must come first, with no duplicates)
  2. mode enables only the matching protocol family
  3. Port and gateway pools are really expanded (not collapsed back to a single 443)
  4. Gateways with repeated failures move to the tail
*/

func labels(plan []attempt) []string {
	out := make([]string, 0, len(plan))
	for _, a := range plan {
		out = append(out, a.label())
	}
	return out
}

func TestBuildPlanPoolsExpanded(t *testing.T) {
	plan := buildPlan("auto", "", "", "", nil)
	if len(plan) < 10 {
		t.Fatalf("gateway pool not expanded, only %d candidates: %v", len(plan), labels(plan))
	}
	ports := map[int]bool{}
	for _, a := range plan {
		if a.useH2 {
			continue
		}
		ports[a.port] = true
	}
	if len(ports) < 3 {
		t.Fatalf("H3 port pool too narrow: %v", ports)
	}
	if plan[0].useH2 || plan[0].ip != "162.159.198.2" {
		t.Fatalf("first gateway should be H3 198.2, got %s", plan[0].label())
	}
}

func TestBuildPlanLastGoodFirst(t *testing.T) {
	plan := buildPlan("auto", "", "162.159.198.1:1701", "", nil)
	if l := plan[0].label(); l != "h3 162.159.198.1:1701" {
		t.Fatalf("last good gateway is not first: %s", l)
	}
	seen := map[string]int{}
	for _, l := range labels(plan) {
		seen[l]++
		if seen[l] > 1 {
			t.Fatalf("duplicate gateway in plan: %s", l)
		}
	}
}

func TestBuildPlanOverrideFirst(t *testing.T) {
	plan := buildPlan("auto", "162.159.199.2:8095", "162.159.198.2:443", "", nil)
	if l := plan[0].label(); l != "h3 162.159.199.2:8095" {
		t.Fatalf("override is not first: %s", l)
	}
}

func TestBuildPlanUsesRank(t *testing.T) {
	rank := "h2|162.159.199.2|8443|90\nh3|162.159.198.1|4500|120"
	plan := buildPlan("auto", "", "", rank, nil)
	// The first H2 entry must be the fastest from probing
	for _, a := range plan {
		if a.useH2 {
			if a.ip != "162.159.199.2" || a.port != 8443 {
				t.Fatalf("H2 is not ordered by probe results, first is %s", a.label())
			}
			break
		}
	}
	// H3 probe results must come before the default pool
	idxRanked, idxDefault := -1, -1
	for i, a := range plan {
		if !a.useH2 && a.ip == "162.159.198.1" && a.port == 4500 && idxRanked < 0 {
			idxRanked = i
		}
		if !a.useH2 && a.ip == "162.159.198.1" && a.port == 443 && idxDefault < 0 {
			idxDefault = i
		}
	}
	if idxRanked < 0 || idxDefault < 0 || idxRanked > idxDefault {
		t.Fatalf("probe results not before default pool: ranked=%d default=%d", idxRanked, idxDefault)
	}
}

func TestBuildPlanStrikesGoLast(t *testing.T) {
	strikes := map[string]int{"h3|162.159.198.2|443": 2}
	plan := buildPlan("auto", "", "", "", strikes)
	if plan[len(plan)-1].cacheKey() != "h3|162.159.198.2|443" {
		t.Fatalf("blacklisted gateway not moved to tail: %v", labels(plan))
	}
}

func TestCandidatePoolMatrix(t *testing.T) {
	dual := candidateAttemptsFor("auto", true)
	var h3, h2 []attempt
	for _, a := range dual {
		if a.useH2 {
			h2 = append(h2, a)
		} else {
			h3 = append(h3, a)
		}
	}
	if len(h3) != 56 {
		t.Fatalf("H3 default pool = %d candidates, want 8 gateways x 7 ports = 56", len(h3))
	}
	if len(h2) != 336 {
		t.Fatalf("H2 expanded pool = %d candidates, want 48 gateways x 7 ports = 336", len(h2))
	}
	if len(dual) != 392 {
		t.Fatalf("auto pool = %d candidates, want 56 H3 + 336 H2 = 392", len(dual))
	}

	h3Hosts, h2Hosts := map[string]bool{}, map[string]bool{}
	h3PortsSeen, h2PortsSeen := map[int]bool{}, map[int]bool{}
	seen := map[string]bool{}
	for _, a := range dual {
		if seen[a.cacheKey()] {
			t.Fatalf("duplicate candidate in pool: %s", a.cacheKey())
		}
		seen[a.cacheKey()] = true
		if a.useH2 {
			h2Hosts[a.ip] = true
			h2PortsSeen[a.port] = true
		} else {
			h3Hosts[a.ip] = true
			h3PortsSeen[a.port] = true
		}
	}
	if len(h3Hosts) != 8 {
		t.Fatalf("H3 gateway count = %d, want 8", len(h3Hosts))
	}
	if len(h2Hosts) != 48 {
		t.Fatalf("H2 gateway count = %d, want 48", len(h2Hosts))
	}
	if len(h3PortsSeen) != len(h3Ports) || len(h3Ports) != 7 {
		t.Fatalf("H3 port pool = %v, want all %d ports", h3PortsSeen, len(h3Ports))
	}
	if len(h2PortsSeen) != len(h2Ports) || len(h2Ports) != 7 {
		t.Fatalf("H2 port pool = %v, want all %d ports", h2PortsSeen, len(h2Ports))
	}

	v4Only := candidateAttemptsFor("auto", false)
	v4H3, v4H2 := 0, 0
	for _, a := range v4Only {
		if a.useH2 {
			v4H2++
		} else {
			v4H3++
		}
	}
	if v4H3 != 28 || v4H2 != 168 {
		t.Fatalf("IPv4-only matrix = %d H3 + %d H2, want 28 + 168", v4H3, v4H2)
	}
}

func TestCandidatePoolDefinitions(t *testing.T) {
	if len(ingressV4) != 4 || len(ingressV6) != 4 {
		t.Fatalf("H3 default pool must stay 4 IPv4 + 4 IPv6, got %d + %d", len(ingressV4), len(ingressV6))
	}
	if len(h2IngressV4) != 24 || len(h2IngressV6) != 24 {
		t.Fatalf("H2 expanded pool must be 24 IPv4 + 24 IPv6, got %d + %d", len(h2IngressV4), len(h2IngressV6))
	}
	all := map[string]bool{}
	for _, ip := range append(append([]string{}, h2IngressV4...), h2IngressV6...) {
		if all[ip] {
			t.Fatalf("duplicate H2 ingress host: %s", ip)
		}
		all[ip] = true
	}
	for _, ip := range append(append([]string{}, ingressV4...), ingressV6...) {
		if !all[ip] {
			t.Fatalf("H3 default gateway %s is missing from the H2 expanded pool", ip)
		}
	}
}

func TestBuildPlanH3Only(t *testing.T) {
	for _, a := range buildPlan("h3", "", "", "", nil) {
		if a.useH2 {
			t.Fatalf("mode=h3 contains H2 candidates")
		}
	}
}

func TestBuildPlanH2Only(t *testing.T) {
	plan := buildPlan("h2", "", "", "", nil)
	if len(plan) < 4 || !plan[0].useH2 {
		t.Fatalf("mode=h2 should have several H2 candidates, got: %v", labels(plan))
	}
	for _, a := range plan {
		if !a.useH2 {
			t.Fatalf("mode=h2 contains H3 candidate: %s", a.label())
		}
	}
}

func TestBuildPlanRejectsGarbage(t *testing.T) {
	plan := buildPlan("auto", "not-an-ip", "also-bad", "garbage-rank", nil)
	for _, a := range plan {
		if a.addr() == nil {
			t.Fatalf("invalid gateway was added to the plan")
		}
	}
	if len(plan) == 0 {
		t.Fatalf("invalid override should be ignored, not clear the plan")
	}
}

func TestParseEndpoint(t *testing.T) {
	cases := []struct {
		raw  string
		ip   string
		port int
		ok   bool
	}{
		{"162.159.198.1", "162.159.198.1", 443, true},
		{"162.159.199.2:8095", "162.159.199.2", 8095, true},
		{"2606:4700:103::1:443", "", 0, false},
		{"[2606:4700:103::1]:443", "2606:4700:103::1", 443, true},
		{"", "", 0, false},
	}
	for _, c := range cases {
		ip, port, ok := parseEndpoint(c.raw)
		if ok != c.ok || ip != c.ip || port != c.port {
			t.Fatalf("parseEndpoint(%q) = %q,%d,%v", c.raw, ip, port, ok)
		}
	}
}

func TestStatusJSONShape(t *testing.T) {
	setPhase(phaseConnected, "h3 162.159.198.1:443")
	var s struct {
		Phase string `json:"phase"`
		Code  int    `json:"code"`
		Info  string `json:"info"`
	}
	if err := json.Unmarshal([]byte(Status()), &s); err != nil {
		t.Fatalf("status is not valid JSON: %v (%s)", err, Status())
	}
	if s.Phase != "connected" || s.Code != int(phaseConnected) || s.Info != "h3 162.159.198.1:443" {
		t.Fatalf("unexpected status fields: %+v", s)
	}
	setPhase(phaseIdle, "")
}

func TestParseRankText(t *testing.T) {
	list := parseRank("h3|1.2.3.4|443|88\nh2|5.6.7.8|8443|120")
	if len(list) != 2 || list[0].Ms != 88 || list[1].Proto != "h2" {
		t.Fatalf("failed to parse rank text: %+v", list)
	}
	if got := parseRank("[{\"proto\":\"h3\",\"ip\":\"1.1.1.1\",\"port\":443,\"ms\":10}]"); len(got) != 1 {
		t.Fatalf("failed to parse rank JSON: %+v", got)
	}
}
