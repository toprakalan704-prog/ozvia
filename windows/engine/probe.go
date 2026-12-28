package engine

import (
	"context"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"io"
	"net"
	"strings"
	"sync"
	"time"
)

// Sites Studio needs: the site, sign-in, settings, models and pictures, and updates.
var Sites = []string{"www.roblox.com", "auth.roblox.com", "apis.roblox.com", "clientsettingscdn.roblox.com", "assetdelivery.roblox.com", "setup.rbxcdn.com"}

const Tries = 3

type SiteResult struct {
	Host   string `json:"host"`
	OK     bool   `json:"ok"`
	Reason string `json:"reason"`
	Millis int64  `json:"ms"`
	ip     bool
}

type Checker struct {
	DNS   *Resolver
	Roots *x509.CertPool // nil uses the Windows certificate store
	port  string
	// system looks names up the normal way, for the "without Ozvia" test
	system func(context.Context, string) (net.Conn, error)
}

// open makes one real connection: name lookup, encrypted greeting, certificate check, one answer.
func (k *Checker) open(ctx context.Context, host string, m Method) error {
	ctx, cancel := context.WithTimeout(ctx, 7*time.Second)
	defer cancel()
	port := k.port
	if port == "" {
		port = "443"
	}
	var c net.Conn
	var err error
	if m == None {
		if k.system != nil {
			c, err = k.system(ctx, host)
		} else {
			c, err = (&net.Dialer{}).DialContext(ctx, "tcp", net.JoinHostPort(host, port))
		}
	} else {
		ips, e := k.DNS.Lookup(ctx, host)
		if e != nil {
			return e
		}
		c, err = dialAny(ctx, ips, port)
	}
	if err != nil {
		return err
	}
	defer c.Close()
	stop := context.AfterFunc(ctx, func() { c.Close() })
	defer stop()
	t := tls.Client(&firstWrite{Conn: c, m: m}, &tls.Config{ServerName: host, RootCAs: k.Roots, NextProtos: []string{"http/1.1"}})
	if err := t.HandshakeContext(ctx); err != nil {
		return err
	}
	// Some filters only cut the connection after the greeting, so ask for an answer too.
	if _, err := io.WriteString(t, "HEAD / HTTP/1.1\r\nHost: "+host+"\r\nUser-Agent: Ozvia-check\r\nConnection: close\r\n\r\n"); err != nil {
		return err
	}
	b := make([]byte, 12)
	if _, err := io.ReadFull(t, b); err != nil {
		return err
	}
	if !strings.HasPrefix(string(b), "HTTP/1.") {
		return errors.New("unexpected answer")
	}
	return nil
}

// Check opens every site several times. One lucky try proves nothing.
func (k *Checker) Check(ctx context.Context, m Method) (out []SiteResult, all bool) {
	out = make([]SiteResult, len(Sites))
	var wg sync.WaitGroup
	for i, h := range Sites {
		wg.Go(func() {
			res := SiteResult{Host: h, OK: true}
			start := time.Now()
			for range Tries {
				if err := k.open(ctx, h, m); err != nil {
					res.OK, res.Reason = false, Explain(err)
					var ce connectError
					res.ip = errors.As(err, &ce)
					break
				}
			}
			res.Millis = time.Since(start).Milliseconds() / Tries
			out[i] = res
		})
	}
	wg.Wait()
	all = true
	for _, r := range out {
		all = all && r.OK
	}
	return out, all
}

type Finding struct {
	Method  Method       `json:"method"`
	Sites   []SiteResult `json:"sites"`
	All     bool         `json:"all"`
	Normal  bool         `json:"normal"`  // everything opens without help
	Address bool         `json:"address"` // blocked by address: only a VPN can help
	NoDNS   bool         `json:"noDns"`
}

// Find tests the normal way first, then each method until one opens every site every time.
func (k *Checker) Find(ctx context.Context, prefer Method, step func(string)) Finding {
	step("Checking without Ozvia")
	if s, all := k.Check(ctx, None); all {
		return Finding{Method: RecordSplit, Sites: s, All: true, Normal: true}
	}
	step("Looking up Roblox over encrypted DNS")
	if _, err := k.DNS.Lookup(ctx, Sites[0]); err != nil {
		return Finding{Method: RecordSplit, NoDNS: true}
	}
	order := []Method{}
	if prefer.Valid() {
		order = append(order, prefer)
	}
	for _, m := range Methods {
		if m != prefer {
			order = append(order, m)
		}
	}
	best, bestOK := Finding{Method: RecordSplit}, -1
	for _, m := range order {
		if ctx.Err() != nil {
			break
		}
		step("Trying " + m.Label())
		s, all := k.Check(ctx, m)
		if all {
			return Finding{Method: m, Sites: s, All: true}
		}
		ok, addr := 0, 0
		for _, r := range s {
			if r.OK {
				ok++
			}
			if r.ip {
				addr++
			}
		}
		if addr == len(s) { // no server even picks up; cutting messages differently can't fix that
			return Finding{Method: m, Sites: s, Address: true}
		}
		if ok > bestOK {
			best, bestOK = Finding{Method: m, Sites: s}, ok
		}
	}
	return best
}

// Explain turns an error into words a person can use.
func Explain(err error) string {
	if err == nil {
		return "No answer"
	}
	var de dnsError
	var nn noName
	var ce connectError
	var ne net.Error
	var sysDNS *net.DNSError
	var cert *tls.CertificateVerificationError
	switch {
	case errors.As(err, &de):
		return "Encrypted DNS did not answer"
	case errors.As(err, &nn), errors.As(err, &sysDNS):
		return "Name not found"
	case errors.As(err, &cert):
		return "Wrong certificate, someone is in the middle"
	case errors.As(err, &ce):
		return "Can't be reached"
	case errors.Is(err, context.DeadlineExceeded), errors.As(err, &ne) && ne.Timeout():
		return "No answer in time"
	}
	return "Connection was cut"
}
