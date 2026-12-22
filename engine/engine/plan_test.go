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

func TestBuildPlanGatewayPoolExpanded(t *testing.T) {
	plan := buildPlan("auto", "", "", "", nil)
	hosts := map[string]bool{}
	h3PortsSeen := map[int]bool{}
	h2PortsSeen := map[int]bool{}
	for _, a := range plan {
		hosts[a.ip] = true
		if a.useH2 {
			h2PortsSeen[a.port] = true
		} else {
			h3PortsSeen[a.port] = true
		}
	}
	wantHosts := len(ingressV4)
	if v6Available() {
		wantHosts += len(ingressV6)
	}
	if len(hosts) < wantHosts {
		t.Fatalf("gateway pool incomplete: got %d hosts, want %d", len(hosts), wantHosts)
	}
	if len(ingressV4) < 8 || len(ingressV6) < 4 {
		t.Fatalf("documented fallback gateways were removed: v4=%d v6=%d", len(ingressV4), len(ingressV6))
	}
	if len(h3PortsSeen) != len(h3Ports) {
		t.Fatalf("H3 port pool not fully expanded: got %v want %v", h3PortsSeen, h3Ports)
	}
	if len(h2PortsSeen) != len(h2Ports) {
		t.Fatalf("H2 port pool not fully expanded: got %v want %v", h2PortsSeen, h2Ports)
	}
	if len(plan) < 80 {
		t.Fatalf("expected an expanded matrix, got only %d candidates", len(plan))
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
