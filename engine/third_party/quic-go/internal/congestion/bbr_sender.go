package congestion

import (
	"fmt"
		"time"

	"github.com/quic-go/quic-go/internal/monotime"
	"github.com/quic-go/quic-go/internal/protocol"
	"github.com/quic-go/quic-go/internal/utils"
	"github.com/quic-go/quic-go/qlog"
	"github.com/quic-go/quic-go/qlogwriter"
)

/*
BBRv1-style sender (streamlined implementation).

Why it is needed: quic-go only ships Cubic. Cubic treats every packet loss as congestion,
repeatedly shrinking the window on 200ms RTT international links with 1-3% random loss and capping
throughput at a fraction of the bandwidth; BBR sizes the window from bottleneck bandwidth and min RTT,
so loss no longer solely dictates the window and it usually runs much faster on the same links.

Simplifications versus full BBR (all with conservative bounds downstream):
  - Bandwidth sampling uses ACK arrival rate (bytes/delta) instead of a fine-grained
    delivery-rate sliding window; decay the estimate by 25% after 2 seconds without a new peak.
  - No 10-second probeRTT cycle; only return to startup after an RTO.
  - No ECN feedback.
These make it more conservative than kernel BBR but still clearly better than loss-reactive Cubic.
*/

type bbrState int

const (
	bbrStartup bbrState = iota
	bbrDrain
	bbrProbeBW
)

const (
	bbrStartupGain   = 2.885
	bbrDrainGain     = 0.75
	bbrCwndGain      = 2.0
	bbrMinCwndPackets = 4
	bbrBwDecayWindow = 2 * time.Second
	bbrFullBwRounds  = 3
	bbrFullBwGrowth  = 1.25
)

var bbrPacingCycle = []float64{1.25, 0.75, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0}

type bbrSender struct {
	clock     Clock
	rttStats  *utils.RTTStats
	connStats *utils.ConnectionStats
	pacer     *pacer
	qlogger   qlogwriter.Recorder

	maxDatagramSize protocol.ByteCount
	congestionWindow protocol.ByteCount
	initialCwnd      protocol.ByteCount

	state         bbrState
	pacingGain    float64
	cwndGain      float64
	pacingCycle   int

	btlBw          Bandwidth
	lastAckTime    monotime.Time
	lastAckedBytes protocol.ByteCount
	lastBwSample   monotime.Time
	lastBw         Bandwidth

	roundCount     int
	roundStartDelivered protocol.ByteCount
	delivered      protocol.ByteCount
	fullBw         Bandwidth

	lastState qlog.CongestionState
	startedAt monotime.Time
}

var (
	_ SendAlgorithm               = &bbrSender{}
	_ SendAlgorithmWithDebugInfos = &bbrSender{}
)

func NewBBRSender(
	clock Clock,
	rttStats *utils.RTTStats,
	connStats *utils.ConnectionStats,
	initialMaxDatagramSize protocol.ByteCount,
	qlogger qlogwriter.Recorder,
) *bbrSender {
	initial := protocol.ByteCount(bbrMinCwndPackets) * initialMaxDatagramSize
	if initial > 32*initialMaxDatagramSize {
		initial = 32 * initialMaxDatagramSize
	}
	b := &bbrSender{
		clock:            clock,
		rttStats:         rttStats,
		connStats:        connStats,
		qlogger:          qlogger,
		maxDatagramSize:  initialMaxDatagramSize,
		congestionWindow: initial,
		initialCwnd:      initial,
		state:            bbrStartup,
		pacingGain:       bbrStartupGain,
		cwndGain:         bbrStartupGain,
	}
	b.pacer = newPacer(b.pacingBandwidth)
	return b
}

func (b *bbrSender) minRTT() time.Duration {
	if rtt := b.rttStats.MinRTT(); rtt > 0 {
		return rtt
	}
	if rtt := b.rttStats.SmoothedRTT(); rtt > 0 {
		return rtt
	}
	return 100 * time.Millisecond
}

// pacingBandwidth returns bandwidth estimate x current pacing gain in the same unit as Bandwidth (bit/s).
func (b *bbrSender) pacingBandwidth() Bandwidth {
	bw := b.btlBw
	if bw == 0 {
		// Use a conservative initial value before any sample so the pacer does not compute 0 and stall.
		bw = BandwidthFromDelta(b.initialCwnd, b.minRTT())
	}
	gain := b.pacingGain
	if gain <= 0 {
		gain = 1
	}
	return Bandwidth(float64(bw) * gain)
}

func (b *bbrSender) targetCwnd() protocol.ByteCount {
	minRTT := b.minRTT()
	bwBytesPerSec := float64(b.pacingBandwidth()) / float64(BytesPerSecond)
	cwnd := protocol.ByteCount(bwBytesPerSec * minRTT.Seconds() * b.cwndGain)
	minCwnd := protocol.ByteCount(bbrMinCwndPackets) * b.maxDatagramSize
	if cwnd < minCwnd {
		cwnd = minCwnd
	}
	if maxCwnd := b.maxDatagramSize * protocol.MaxCongestionWindowPackets; cwnd > maxCwnd {
		cwnd = maxCwnd
	}
	return cwnd
}

func (b *bbrSender) TimeUntilSend(_ protocol.ByteCount) monotime.Time { return b.pacer.TimeUntilSend() }

func (b *bbrSender) HasPacingBudget(now monotime.Time) bool {
	return b.pacer.Budget(now) >= b.maxDatagramSize
}

func (b *bbrSender) OnPacketSent(sentTime monotime.Time, _ protocol.ByteCount, _ protocol.PacketNumber, bytes protocol.ByteCount, isRetransmittable bool) {
	b.pacer.SentPacket(sentTime, bytes)
	if b.startedAt.IsZero() {
		b.startedAt = sentTime
	}
}

func (b *bbrSender) CanSend(bytesInFlight protocol.ByteCount) bool {
	return bytesInFlight < b.congestionWindow
}

func (b *bbrSender) InRecovery() bool { return false }

func (b *bbrSender) InSlowStart() bool { return b.state == bbrStartup }

func (b *bbrSender) GetCongestionWindow() protocol.ByteCount { return b.congestionWindow }

func (b *bbrSender) MaybeExitSlowStart() {
	if b.state != bbrStartup {
		return
	}
	// After bbrFullBwRounds rounds without 25% bandwidth growth the bottleneck is reached.
	if b.roundCount >= bbrFullBwRounds && float64(b.btlBw) < float64(b.fullBw)*bbrFullBwGrowth {
		b.enterProbeBW()
	}
}

func (b *bbrSender) enterProbeBW() {
	b.state = bbrProbeBW
	b.pacingCycle = 0
	b.pacingGain = bbrPacingCycle[0]
	b.cwndGain = bbrCwndGain
	b.qlogState(qlog.CongestionStateCongestionAvoidance)
}

func (b *bbrSender) OnPacketAcked(_ protocol.PacketNumber, ackedBytes protocol.ByteCount, priorInFlight protocol.ByteCount, eventTime monotime.Time) {
	b.delivered += ackedBytes
	b.updateBandwidth(ackedBytes, eventTime)
	b.updateRound(priorInFlight)
	b.congestionWindow = b.targetCwnd()
}

func (b *bbrSender) updateBandwidth(ackedBytes protocol.ByteCount, eventTime monotime.Time) {
	dt := eventTime.Sub(b.lastAckTime)
	b.lastAckTime = eventTime
	if b.lastAckedBytes == 0 {
		b.lastAckedBytes = ackedBytes
		return
	}
	if dt < time.Millisecond {
		b.lastAckedBytes += ackedBytes
		return
	}
	sample := BandwidthFromDelta(b.lastAckedBytes, dt)
	b.lastAckedBytes = ackedBytes

	if sample > b.btlBw {
		if b.btlBw == 0 || sample > b.lastBw {
			b.lastBw = sample
			b.lastBwSample = eventTime
		}
		b.btlBw = sample
		b.fullBw = maxBandwidth(b.fullBw, sample)
	} else if !b.lastBwSample.IsZero() && eventTime.Sub(b.lastBwSample) > bbrBwDecayWindow {
		// No new peak for a long time: allow the estimate to decay slowly so a worse path is not sent at old bandwidth.
		b.btlBw = Bandwidth(float64(b.btlBw) * 0.75)
		b.lastBwSample = eventTime
	}
}

func maxBandwidth(a, b Bandwidth) Bandwidth {
	if a > b {
		return a
	}
	return b
}

func (b *bbrSender) updateRound(priorInFlight protocol.ByteCount) {
	// Detect round end by bytes in flight: sent bytes exceeding one window ends the round, no exact packet numbers needed.
	if priorInFlight == 0 {
		return
	}
	if b.delivered-b.roundStartDelivered < priorInFlight {
		return
	}
	b.roundStartDelivered = b.delivered
	b.roundCount++
	if b.state == bbrStartup {
		b.congestionWindow = b.targetCwnd()
		return
	}
	b.pacingCycle = (b.pacingCycle + 1) % len(bbrPacingCycle)
	b.pacingGain = bbrPacingCycle[b.pacingCycle]
}

func (b *bbrSender) OnCongestionEvent(_ protocol.PacketNumber, lostBytes, _ protocol.ByteCount) {
	b.connStats.PacketsLost.Add(1)
	b.connStats.BytesLost.Add(uint64(lostBytes))
	// BBR does not shrink the window on random loss: the window is bandwidth x RTT and losses are repaired by retransmission.
}

func (b *bbrSender) OnRetransmissionTimeout(packetsRetransmitted bool) {
	if !packetsRetransmitted {
		return
	}
	b.state = bbrStartup
	b.pacingGain = bbrStartupGain
	b.cwndGain = bbrStartupGain
	b.roundCount = 0
	b.fullBw = 0
	b.btlBw = Bandwidth(float64(b.btlBw) / 2)
	b.congestionWindow = b.initialCwnd
}

func (b *bbrSender) SetMaxDatagramSize(s protocol.ByteCount) {
	if s < b.maxDatagramSize {
		panic(fmt.Sprintf("congestion BUG: decreased max datagram size from %d to %d", b.maxDatagramSize, s))
	}
	minCwndBefore := protocol.ByteCount(bbrMinCwndPackets) * b.maxDatagramSize
	atMin := b.congestionWindow <= minCwndBefore
	b.maxDatagramSize = s
	if atMin {
		b.congestionWindow = protocol.ByteCount(bbrMinCwndPackets) * s
	}
	b.pacer.SetMaxDatagramSize(s)
}

func (b *bbrSender) qlogState(s qlog.CongestionState) {
	if b.qlogger == nil || s == b.lastState {
		return
	}
	b.lastState = s
	b.qlogger.RecordEvent(qlog.CongestionStateUpdated{State: s})
}


