package engine

import (
	"bytes"
	"context"
	"crypto/tls"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"strings"
	"sync"
	"time"
)

type provider struct {
	name, url string
	ips       []string
}

// Same services and addresses as the Android app. None of them filters sites.
var providers = []provider{
	{"Cloudflare", "https://cloudflare-dns.com/dns-query", []string{"1.1.1.1", "1.0.0.1"}},
	{"Google", "https://dns.google/dns-query", []string{"8.8.8.8", "8.8.4.4"}},
	{"Quad9", "https://dns.quad9.net/dns-query", []string{"9.9.9.9", "149.112.112.112"}},
}

type route struct {
	name, url string
	client    *http.Client
}

// Resolver looks names up over HTTPS. If one service is blocked it uses the next.
type Resolver struct {
	routes []*route
	mu     sync.Mutex
	cache  map[string]cached
	last   int
}

type cached struct {
	ips   []netip.Addr
	until time.Time
}

func NewResolver() *Resolver {
	r := &Resolver{cache: map[string]cached{}}
	for _, m := range []Method{RecordSplit, Disorder} {
		for _, p := range providers {
			r.routes = append(r.routes, newRoute(p, m, nil))
		}
	}
	return r
}

func newRoute(p provider, m Method, cfg *tls.Config) *route {
	ips := p.ips
	return &route{p.name, p.url, &http.Client{
		Timeout:       6 * time.Second,
		CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse },
		Transport: &http.Transport{
			Proxy: nil, TLSClientConfig: cfg, ForceAttemptHTTP2: true, IdleConnTimeout: 60 * time.Second, TLSHandshakeTimeout: 4 * time.Second,
			DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
				_, port, err := net.SplitHostPort(addr)
				if err != nil {
					return nil, err
				}
				for _, ip := range ips {
					d := net.Dialer{Timeout: 2 * time.Second}
					var c net.Conn
					if c, err = d.DialContext(ctx, "tcp", net.JoinHostPort(ip, port)); err == nil {
						return &firstWrite{Conn: c, m: m}, nil
					}
				}
				return nil, err
			}}}}
}

// Name is the service that answered last.
func (r *Resolver) Name() string {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.routes[r.last].name
}

func (r *Resolver) Lookup(ctx context.Context, host string) ([]netip.Addr, error) {
	host = strings.ToLower(strings.TrimSuffix(host, "."))
	r.mu.Lock()
	c, ok := r.cache[host]
	first := r.last
	r.mu.Unlock()
	if ok && time.Now().Before(c.until) {
		return c.ips, nil
	}
	type answer struct {
		i   int
		ips []netip.Addr
		ttl time.Duration
		err error
	}
	ctx, cancel := context.WithTimeout(ctx, 9*time.Second)
	defer cancel()
	out := make(chan answer, len(r.routes))
	ask := func(i int) {
		ips, ttl, err := r.routes[i].ask(ctx, host)
		out <- answer{i, ips, ttl, err}
	}
	order := []int{first}
	for i := range r.routes {
		if i != first {
			order = append(order, i)
		}
	}
	started, finished := 1, 0
	go ask(order[0])
	next := time.NewTicker(700 * time.Millisecond)
	defer next.Stop()
	var last error = errors.New("no answer")
	for finished < len(order) {
		select {
		case a := <-out:
			finished++
			if a.err == nil {
				r.mu.Lock()
				r.last = a.i
				if len(r.cache) > 2000 {
					clear(r.cache)
				}
				r.cache[host] = cached{a.ips, time.Now().Add(a.ttl)}
				r.mu.Unlock()
				return a.ips, nil
			}
			last = a.err
			var nx noName
			if errors.As(a.err, &nx) {
				return nil, a.err
			}
			if started < len(order) {
				go ask(order[started])
				started++
			}
		case <-next.C:
			if started < len(order) {
				go ask(order[started])
				started++
			}
		case <-ctx.Done():
			return nil, dnsError{last}
		}
	}
	return nil, dnsError{last}
}

type dnsError struct{ error }

func (e dnsError) Unwrap() error { return e.error }

type noName string

func (n noName) Error() string { return "no address for " + string(n) }

func (rt *route) ask(ctx context.Context, host string) ([]netip.Addr, time.Duration, error) {
	ips, ttl, err := rt.query(ctx, host, 1)
	if err == nil && len(ips) == 0 {
		ips, ttl, err = rt.query(ctx, host, 28)
	}
	if err == nil && len(ips) == 0 {
		err = noName(host)
	}
	return ips, ttl, err
}

func (rt *route) query(ctx context.Context, host string, typ uint16) ([]netip.Addr, time.Duration, error) {
	q, err := buildQuery(host, typ)
	if err != nil {
		return nil, 0, err
	}
	req, err := http.NewRequestWithContext(ctx, "POST", rt.url, bytes.NewReader(q))
	if err != nil {
		return nil, 0, err
	}
	req.Header.Set("Content-Type", "application/dns-message")
	req.Header.Set("Accept", "application/dns-message")
	res, err := rt.client.Do(req)
	if err != nil {
		return nil, 0, err
	}
	defer res.Body.Close()
	b, err := io.ReadAll(io.LimitReader(res.Body, 65536))
	if err != nil {
		return nil, 0, err
	}
	if res.StatusCode != 200 {
		return nil, 0, fmt.Errorf("dns service answered %d", res.StatusCode)
	}
	return parseAnswer(b, typ)
}

func buildQuery(host string, typ uint16) ([]byte, error) {
	if len(host) == 0 || len(host) > 253 {
		return nil, noName(host)
	}
	b := []byte{0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0}
	for _, l := range strings.Split(host, ".") {
		if len(l) == 0 || len(l) > 63 {
			return nil, noName(host)
		}
		b = append(b, byte(len(l)))
		b = append(b, l...)
	}
	b = append(b, 0)
	b = binary.BigEndian.AppendUint16(b, typ)
	return binary.BigEndian.AppendUint16(b, 1), nil
}

var errDNS = errors.New("broken dns answer")

func skipName(b []byte, p int) (int, bool) {
	for p < len(b) {
		n := int(b[p])
		switch {
		case n == 0:
			return p + 1, true
		case n >= 0xC0:
			return p + 2, p+2 <= len(b)
		case n > 63:
			return 0, false
		}
		p += 1 + n
	}
	return 0, false
}

func parseAnswer(b []byte, typ uint16) ([]netip.Addr, time.Duration, error) {
	if len(b) < 12 || b[2]&0x80 == 0 {
		return nil, 0, errDNS
	}
	if rc := b[3] & 15; rc == 3 {
		return nil, 0, nil
	} else if rc != 0 {
		return nil, 0, fmt.Errorf("dns error %d", rc)
	}
	qd, an, p := u16(b, 4), u16(b, 6), 12
	ok := true
	for ; qd > 0; qd-- {
		if p, ok = skipName(b, p); !ok {
			return nil, 0, errDNS
		}
		p += 4
	}
	var ips []netip.Addr
	ttl := uint32(600)
	for ; an > 0; an-- {
		if p, ok = skipName(b, p); !ok || p+10 > len(b) {
			return nil, 0, errDNS
		}
		t, life, n := uint16(u16(b, p)), binary.BigEndian.Uint32(b[p+4:]), u16(b, p+8)
		p += 10
		if p+n > len(b) {
			return nil, 0, errDNS
		}
		if t == typ {
			// A public name must not lead into the home network.
			if ip, ok := netip.AddrFromSlice(b[p : p+n]); ok && public(ip) {
				ips = append(ips, ip)
				ttl = min(ttl, life)
			}
		}
		p += n
	}
	return ips, time.Duration(max(ttl, 30)) * time.Second, nil
}

var allowPrivate bool // tests only

func public(ip netip.Addr) bool {
	ip = ip.Unmap()
	return allowPrivate || ip.IsGlobalUnicast() && !ip.IsPrivate()
}
