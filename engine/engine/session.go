package engine

import (
	"context"
	"crypto/tls"
	"errors"
	"fmt"
	"io"
	"os"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	connectip "github.com/Diniboy1123/connect-ip-go"
)

const (
	defaultMTU     = 1280
	dialBudget     = 8 * time.Second         // total budget for the race (first H3 + first H2)
	perEPBudget    = 3500 * time.Millisecond // budget per gateway in serial fallback
	backoff        = 1500 * time.Millisecond
	maxSeqPerRound = 4
	maxSoftErrors  = 20 // consecutive soft-error limit: above this the tunnel is considered dead and reconnected
	headroom       = 1  // CONNECT-IP context ID 0 encodes as a one-byte varint; keep that room on egress
)

// session holds all state for one connection. Only one instance exists at a time.
type session struct {
	cancel context.CancelFunc
	done   chan struct{}
	tun    *tunDevice
	prof   *Profile
	tls    *tls.Config
	mode   string
	plan   []attempt
	udpFd   int
	tcpPool *tcpFdPool
	up      atomic.Int64
	down   atomic.Int64

	// strikes tracks consecutive failures per gateway in this session (>=2 goes last).
	strikes map[string]int
	// sniIdx is the SNI rotation cursor: advanced only on retry after failure; the first dial always uses the official SNI.
	sniIdx atomic.Int32
	// active points to the current tunnel so rotation can interrupt the pump immediately.
	active atomic.Pointer[masqueTunnel]
	// When rotate is set, the next loop skips the current gateway.
	rotate atomic.Bool
	// lastEP remembers the gateway just failed/used so rotation can blacklist it.
	lastEP atomic.Value // string
	// rankRaw is the ranking string from the pre-connect probe, reused when rebuilding the plan.
	rankRaw string
}

var (
	engMu   sync.Mutex
	current *session

	lastGood atomic.Value // string
)

func Start(fd, mtu int, mode, profileJSON, override string, udpFd int, tcpFds []int, rank string) error {
	switch mode {
	case "wg", "auto", "h3", "h2":
	default:
		return fmt.Errorf("unknown connection mode: %q", mode)
	}
	if mode == "wg" {
		return startWireGuard(fd, mtu, profileJSON, override)
	}
	prof, err := parseProfile(profileJSON)
	if err != nil {
		return err
	}
	if mtu <= 0 {
		mtu = defaultMTU
	}

	tun, err := openTunDevice(fd, mtu)
	if err != nil {
		return err
	}
	tlsCfg, err := prof.newTLSConfig()
	if err != nil {
		tun.close()
		return err
	}

	ctx, cancel := context.WithCancel(context.Background())
	e := &session{
		cancel:  cancel,
		done:    make(chan struct{}),
		tun:     tun,
		prof:    prof,
		tls:     tlsCfg,
		mode:    mode,
		plan:    buildPlan(mode, override, lastGoodOf(), rank, map[string]int{}),
		udpFd:   udpFd,
		tcpPool: newTCPFdPool(tcpFds),
		strikes: map[string]int{},
		rankRaw: rank,
	}

	engMu.Lock()
	prev := current
	current = e
	engMu.Unlock()
	if prev != nil {
		prev.stop()
	}

	setPhase(phaseConnecting, "starting "+mode)
	logln("engine start: mode=%s mtu=%d plan=%d", mode, mtu, len(e.plan))
	go e.run(ctx)
	return nil
}

func Stop() {
	stopWireGuard()
	engMu.Lock()
	e := current
	current = nil
	engMu.Unlock()
	if e != nil {
		e.stop()
	}
}

func lastGoodOf() string {
	if v, ok := lastGood.Load().(string); ok {
		return v
	}
	return ""
}

func (e *session) stop() {
	e.cancel()
	<-e.done
	e.tun.close()
	setPhase(phaseIdle, "")
}

// run's loop does one thing: obtain a working tunnel, pump data, and redial when it breaks.
//
// Dialing is delegated to dialBest: the top H3 and top H2 gateways race in parallel,
// and the first to deliver wins, so UDP-blocked networks need not wait for all H3 timeouts (was 30s worst case).
func (e *session) run(ctx context.Context) {
	defer close(e.done)

	var lastErr error
	for ctx.Err() == nil {
		started := time.Now()
		a, tun, dcancel, err := e.dialBest(ctx)
		if err != nil {
			lastErr = err
			break
		}
		// Cancel this ctx when the tunnel closes: the CONNECT-IP stream depends on it staying alive.
		tun.cleanup = append(tun.cleanup, dcancel)

		setPhase(phaseConnected, a.label())
		lastGood.Store(a.key())
		e.lastEP.Store(a.key())
		e.active.Store(tun)
		delete(e.strikes, a.cacheKey())
		logln("connected %s after %dms", a.label(), time.Since(started).Milliseconds())

		err = e.pump(ctx, tun)
		tun.close()
		if ctx.Err() != nil {
			return
		}
		lastErr = err
		e.active.Store(nil)
		logln("tunnel lost %s: %v", a.label(), err)

		// Self-healing on repeated failure: a gateway failing twice in this session loses first priority;
		// the rotate button takes the same path and just pushes the current gateway to the tail immediately.
		if e.rotate.Swap(false) {
			e.strikes[a.cacheKey()] += 3
		} else {
			e.strikes[a.cacheKey()]++
		}
		e.plan = buildPlan(e.mode, "", lastGoodOf(), e.rankRaw, e.strikes)
		setPhase(phaseConnecting, a.label())
		if sleep(ctx, backoff) != nil {
			return
		}
	}

	if ctx.Err() != nil {
		return
	}
	msg := "all gateways are unavailable"
	if lastErr != nil {
		msg = lastErr.Error()
	}
	setPhase(phaseError, msg)
	logln("session failed: %s", msg)
}

type dialResult struct {
	index  int
	tun    *masqueTunnel
	cancel context.CancelFunc
	err    error
}

// dialOnce performs one dial within a budget. The cancel returned on success must live until the tunnel ends:
// cancelling the dial ctx resets the established CONNECT-IP stream at the peer.
func (e *session) dialOnce(ctx context.Context, a attempt, budget time.Duration) (*masqueTunnel, context.CancelFunc, error) {
	dctx, dcancel := context.WithCancel(ctx)
	return e.dialOnceWith(dctx, dcancel, a, budget)
}

// race dials several candidates in parallel and returns the first success.
//
// Key point: create each candidate's cancel before starting its goroutine, otherwise the loser
// has no cancel handle while dialing and old handshakes keep running after the tunnel is up.
// The winner's cancel belongs to the tunnel lifetime; others are cancelled at once and cleaned up.
func (e *session) race(ctx context.Context, cands []attempt) (attempt, *masqueTunnel, context.CancelFunc, error) {
	ch := make(chan dialResult, len(cands))
	cancels := make([]context.CancelFunc, len(cands))

	for i, a := range cands {
		actx, acancel := context.WithCancel(ctx)
		cancels[i] = acancel
		go func(i int, a attempt, actx context.Context) {
			tun, _, err := e.dialOnceWith(actx, acancel, a, dialBudget)
			ch <- dialResult{index: i, tun: tun, cancel: acancel, err: err}
		}(i, a, actx)
	}

	var lastErr error
	for got := 0; got < len(cands); got++ {
		r := <-ch
		if r.err == nil {
			winner := cands[r.index]
			for j, c := range cancels {
				if j != r.index && c != nil {
					c()
				}
			}
			// After cancellation the other candidates return; a successful one must be closed or its socket leaks.
			go func(remaining int) {
				deadline := time.After(2 * time.Second)
				for i := 0; i < remaining; i++ {
					select {
					case r2 := <-ch:
						if r2.tun != nil {
							r2.tun.close()
						}
					case <-deadline:
						return
					}
				}
			}(len(cands) - got - 1)
			return winner, r.tun, r.cancel, nil
		}
		lastErr = r.err
		// Losers (and failures): the failure path already cancelled and cleaned them up in dialOnceWith.
	}
	return attempt{}, nil, nil, lastErr
}

// dialOnceWith is like dialOnce but hands cancel ownership to the caller (the race needs it upfront).
//
// SNI rotation happens only after a gateway has already failed: the first dial uses the official SNI,
// then each failure advances one slot. This keeps the most common working combination while bypassing
// rate limits/blocks against a single SNI without breaking a working combination upfront.
func (e *session) dialOnceWith(ctx context.Context, cancel context.CancelFunc, a attempt, budget time.Duration) (*masqueTunnel, context.CancelFunc, error) {
	if budget <= 0 {
		budget = perEPBudget
	}
	sni := a.sni
	if n := int(e.sniIdx.Load()); n > 0 {
		sni = sniCandidates[n%len(sniCandidates)]
	}
	timer := time.AfterFunc(budget, cancel)
	tcpFd := -1
	if a.useH2 {
		fd, ferr := e.tcpPool.take()
		if ferr != nil {
			timer.Stop()
			cancel()
			return nil, nil, ferr
		}
		tcpFd = fd
	}
	tun, err := dialMasque(ctx, e.tls, a, sni, e.udpFd, tcpFd)
	timer.Stop()
	if err != nil {
		e.sniIdx.Add(1)
		cancel()
		return nil, nil, err
	}
	// Budget expiry and handshake success can race: if ctx is cancelled this tunnel must not be used,
	// otherwise a dead-on-arrival connection would be handed to the pump.
	if ctx.Err() != nil {
		tun.close()
		cancel()
		return nil, nil, ctx.Err()
	}
	return tun, cancel, nil
}

// dialBest: race the top H3 and top H2 candidates first, then try the rest serially if both fail.
// The serial part keeps per-gateway retries (H2 gets one: reusing the socket only yields stale packets).
func (e *session) dialBest(ctx context.Context) (attempt, *masqueTunnel, context.CancelFunc, error) {
	var firstH3, firstH2 *attempt
	for i := range e.plan {
		a := e.plan[i]
		if a.useH2 {
			if firstH2 == nil {
				c := a
				firstH2 = &c
			}
		} else if firstH3 == nil {
			c := a
			firstH3 = &c
		}
	}

	var cands []attempt
	if firstH3 != nil {
		cands = append(cands, *firstH3)
	}
	if firstH2 != nil {
		cands = append(cands, *firstH2)
	}
	if len(cands) > 0 {
		setPhase(phaseConnecting, "racing "+cands[0].label())
		logln("race: %s", strings.Join(labelsOf(cands), " / "))
		a, tun, cancel, err := e.race(ctx, cands)
		if err == nil {
			return a, tun, cancel, nil
		}
		logln("race failed: %v", err)
		// After the race fails, try remaining gateways serially; keep the race failure reason
		// and report it if serial also fails (closer to what the network actually blocks).
		out, tun2, c2, err2 := e.dialSequential(ctx, cands)
		if err2 == nil {
			return out, tun2, c2, nil
		}
		return attempt{}, nil, nil, err
	}
	return attempt{}, nil, nil, errors.New("no usable gateway")
}

func labelsOf(cands []attempt) []string {
	out := make([]string, 0, len(cands))
	for _, c := range cands {
		out = append(out, c.label())
	}
	return out
}

// dialSequential tries gateways in plan order, skipping those already in the race.
//
// At most maxSeqPerRound per round: with dozens of gateways, trying them all
// would take too long. If this round fails, return to run's reconnect loop and let strikes
// push failed gateways to the tail so the next round tries a different batch.
func (e *session) dialSequential(ctx context.Context, raced []attempt) (attempt, *masqueTunnel, context.CancelFunc, error) {
	seen := map[string]bool{}
	for _, a := range raced {
		seen[a.cacheKey()] = true
	}

	var lastErr error
	tried := 0
	for _, a := range e.plan {
		if seen[a.cacheKey()] {
			continue
		}
		if tried >= maxSeqPerRound {
			break
		}
		tried++
		if ctx.Err() != nil {
			return attempt{}, nil, nil, ctx.Err()
		}
		setPhase(phaseConnecting, a.label())
		logln("dial %s", a.label())
		tun, cancel, err := e.dialOnce(ctx, a, perEPBudget)
		if err != nil {
			lastErr = err
			logln("dial failed %s: %v", a.label(), err)
			e.strikes[a.cacheKey()]++
			continue
		}
		return a, tun, cancel, nil
	}
	if lastErr == nil {
		lastErr = errors.New("all gateways are unavailable")
	}
	return attempt{}, nil, nil, lastErr
}

// pump moves packets in both directions; an error on either side ends the tunnel (the caller decides what next).
func (e *session) pump(ctx context.Context, m *masqueTunnel) error {
	pctx, cancel := context.WithCancel(ctx)
	defer cancel()

	errCh := make(chan error, 2)
	var wg sync.WaitGroup
	wg.Add(2)

	// Close the tunnel on cancel: reads block on the tunnel, and without closing, pump would never see errCh,
	// leaving stop() stuck on <-done (the easiest deadlock to overlook).
	go func() {
		<-pctx.Done()
		m.close()
	}()

	// TUN -> tunnel
	go func() {
		defer wg.Done()
		buf := make([]byte, e.tun.mtu+headroom)
		writeFails := 0
		for {
			if pctx.Err() != nil {
				return
			}
			n, err := e.tun.readPacket(buf[headroom:])
			if err != nil {
				errCh <- err
				return
			}
			e.up.Add(int64(n))
			icmp, err := m.ip.WritePacketBuffer(buf, headroom, n)
			if err != nil {
				if fatalTunnelErr(err) {
					errCh <- fmt.Errorf("tunnel closed: %v", err)
					return
				}
				if writeFails++; writeFails > maxSoftErrors {
					errCh <- fmt.Errorf("repeated send failures: %v", err)
					return
				}
				logln("send failed (continuing): %v", err)
				continue
			}
			writeFails = 0
			if len(icmp) > 0 {
				if err := e.tun.writePacket(icmp); err != nil {
					errCh <- fmt.Errorf("ICMP write-back failed: %v", err)
					return
				}
			}
		}
	}()

	// tunnel -> TUN
	go func() {
		defer wg.Done()
		readFails := 0
		for {
			pkt, err := m.ip.ReadPacketZeroCopy(true)
			if err != nil {
				if fatalTunnelErr(err) || pctx.Err() != nil {
					errCh <- fmt.Errorf("read failed: %v", err)
					return
				}
				if readFails++; readFails > maxSoftErrors {
					errCh <- fmt.Errorf("repeated read failures: %v", err)
					return
				}
				logln("read error (continuing): %v", err)
				continue
			}
			readFails = 0
			e.down.Add(int64(len(pkt)))
			if err := e.tun.writePacket(pkt); err != nil {
				errCh <- fmt.Errorf("TUN write failed: %v", err)
				return
			}
		}
	}()

	first := <-errCh
	cancel()

	// The other goroutine may still sit in the TUN 200ms poll; wait up to 2s and move on,
	// so reconnecting is not blocked just to reap a goroutine.
	done := make(chan struct{})
	go func() { wg.Wait(); close(done) }()
	select {
	case <-done:
	case <-time.After(2 * time.Second):
	}
	return first
}

// fatalTunnelErr reports whether an error means the tunnel is completely unusable.
// Such errors must exit the pump immediately: after connect-ip closes, Read/Write keep returning
// "closed pipe / context canceled"; treating them as recoverable makes both goroutines spin,
// flooding logs and burning CPU while the engine never reports the tunnel as down.
func fatalTunnelErr(err error) bool {
	if err == nil {
		return false
	}
	var ce *connectip.CloseError
	if errors.As(err, &ce) {
		return true
	}
	if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) ||
		errors.Is(err, io.ErrClosedPipe) || errors.Is(err, os.ErrClosed) {
		return true
	}
	msg := err.Error()
	return strings.Contains(msg, "closed pipe") ||
		strings.Contains(msg, "context canceled") ||
		strings.Contains(msg, "tunnel closed")
}

func sleep(ctx context.Context, d time.Duration) error {
	t := time.NewTimer(d)
	defer t.Stop()
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-t.C:
		return nil
	}
}

// LastGood returns the last connected gateway (IP:port) for Kotlin to persist and prefer next time.
func LastGood() string { return lastGoodOf() }

// Rotate immediately switches to the next candidate gateway.
//
// It does not ask the caller to reconnect; it closes the current tunnel so pump returns an error at once,
// the loop marks the gateway failed, rebuilds the plan and dials the next. For the UI
// it is just a brief blip; VpnService is not restarted and the TUN is kept.
func Rotate() bool {
	engMu.Lock()
	e := current
	engMu.Unlock()
	if e == nil {
		return false
	}
	e.rotate.Store(true)
	if t := e.active.Load(); t != nil {
		t.close()
	}
	return true
}

// Stats returns cumulative up/down bytes for this session for display.
func Stats() (int64, int64) {
	engMu.Lock()
	e := current
	engMu.Unlock()
	if e != nil {
		return e.up.Load(), e.down.Load()
	}
	if up, down, ok := wgStats(); ok {
		return up, down
	}
	return 0, 0
}
