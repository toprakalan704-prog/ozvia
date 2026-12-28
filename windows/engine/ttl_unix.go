//go:build !windows

package engine

import (
	"errors"
	"net"
	"syscall"
)

// lowerTTL makes the next packets expire after one hop and returns how to undo it.
func lowerTTL(c net.Conn) (func() error, error) {
	t, ok := c.(*net.TCPConn)
	if !ok {
		return nil, errors.New("not tcp")
	}
	raw, err := t.SyscallConn()
	if err != nil {
		return nil, err
	}
	level, opt := syscall.IPPROTO_IP, syscall.IP_TTL
	if a, ok := t.RemoteAddr().(*net.TCPAddr); ok && a.IP.To4() == nil {
		level, opt = syscall.IPPROTO_IPV6, syscall.IPV6_UNICAST_HOPS
	}
	set := func(v int) error {
		var e error
		if err := raw.Control(func(fd uintptr) { e = syscall.SetsockoptInt(int(fd), level, opt, v) }); err != nil {
			return err
		}
		return e
	}
	if err := set(1); err != nil {
		return nil, err
	}
	return func() error { return set(DefaultTTL) }, nil
}

// DefaultTTL is what Linux and macOS use for new connections.
const DefaultTTL = 64
