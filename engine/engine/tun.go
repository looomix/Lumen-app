package engine

import (
	"errors"
	"os"
	"sync"
	"syscall"

	"golang.org/x/sys/unix"
)

// errTunClosed means the engine closed the TUN itself; the caller loop should exit silently.
var errTunClosed = errors.New("tun closed")

// tunDevice holds a duplicated TUN fd.
//
// Key point: the TUN created by Android VpnService is owned by the system, while the tunnel layer
// reconnects repeatedly. Holding the original fd would tear down the whole TUN on Close,
// after which the system calls unbindService, removes the notification and destroys VpnService.
// So everything works on duplicated copies; tunnel failures never affect the TUN itself.
type tunDevice struct {
	f      *os.File
	fd     int
	mtu    int
	closer chan struct{}
	once   sync.Once
}

func openTunDevice(fd int, mtu int) (*tunDevice, error) {
	dupFd, err := unix.Dup(fd)
	if err != nil {
		return nil, errors.New("dup tun fd: " + err.Error())
	}
	if err := unix.SetNonblock(dupFd, true); err != nil {
		_ = unix.Close(dupFd)
		return nil, errors.New("set tun nonblock: " + err.Error())
	}
	return &tunDevice{
		f:      os.NewFile(uintptr(dupFd), "lumen-tun"),
		fd:     dupFd,
		mtu:    mtu,
		closer: make(chan struct{}),
	}, nil
}

// readPacket reads one IP packet. The fd is non-blocking and poll waits in 200ms slices,
// so stop() returns within 200ms and no goroutine gets stuck in read forever.
func (t *tunDevice) readPacket(dst []byte) (int, error) {
	for {
		if t.isClosed() {
			return 0, errTunClosed
		}
		n, err := t.f.Read(dst)
		if err == nil {
			return n, nil
		}
		if !retryable(err) {
			return 0, err
		}
		if perr := t.poll(unix.POLLIN, 200); perr != nil {
			return 0, perr
		}
	}
}

// writePacket writes one IP packet. TUN does not accept partial writes; retry briefly on EAGAIN.
func (t *tunDevice) writePacket(pkt []byte) error {
	for {
		if t.isClosed() {
			return errTunClosed
		}
		if _, err := t.f.Write(pkt); err == nil {
			return nil
		} else if !retryable(err) {
			return err
		}
		if perr := t.poll(unix.POLLOUT, 100); perr != nil {
			return perr
		}
	}
}

func (t *tunDevice) poll(events int16, timeoutMs int) error {
	fds := []unix.PollFd{{Fd: int32(t.fd), Events: events}}
	for {
		_, err := unix.Poll(fds, timeoutMs)
		switch {
		case err == nil:
			if fds[0].Revents&(unix.POLLERR|unix.POLLHUP|unix.POLLNVAL) != 0 {
				return errTunClosed
			}
			return nil
		case errors.Is(err, syscall.EINTR):
			continue
		default:
			return err
		}
	}
}

func (t *tunDevice) isClosed() bool {
	select {
	case <-t.closer:
		return true
	default:
		return false
	}
}

func (t *tunDevice) close() {
	t.once.Do(func() {
		close(t.closer)
		// Must use os.File.Close rather than unix.Close: os.File still owns this fd,
		// bypassing it would let the finalizer close the same (possibly reused) fd again.
		_ = t.f.Close()
	})
}

func retryable(err error) bool {
	return errors.Is(err, syscall.EAGAIN) ||
		errors.Is(err, syscall.EWOULDBLOCK) ||
		errors.Is(err, syscall.EINTR)
}
