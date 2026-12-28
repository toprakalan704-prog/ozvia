package engine

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"io"
	"math/big"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync/atomic"
	"testing"
	"time"
)

type world struct {
	pool    *x509.CertPool
	port    string // where the filter listens
	dns     *Resolver
	dnsDown atomic.Bool
	cuts    atomic.Int64
}

// newWorld builds a web server that owns the Roblox names, a DNS-over-HTTPS server that points
// them to 127.0.0.1, and a filter in front that cuts connections the way ISPs do.
func newWorld(t *testing.T, blocked func(seen []byte, chunk []byte) bool) *world {
	allowPrivate = true
	w := &world{pool: x509.NewCertPool()}
	key, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	tpl := &x509.Certificate{SerialNumber: big.NewInt(1), Subject: pkix.Name{CommonName: "test"}, NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().Add(time.Hour),
		DNSNames: append([]string{"dns.test"}, Sites...), IsCA: true, BasicConstraintsValid: true, KeyUsage: x509.KeyUsageCertSign | x509.KeyUsageDigitalSignature}
	der, err := x509.CreateCertificate(rand.Reader, tpl, tpl, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	leaf, _ := x509.ParseCertificate(der)
	w.pool.AddCert(leaf)
	cfg := &tls.Config{Certificates: []tls.Certificate{{Certificate: [][]byte{der}, PrivateKey: key}}}

	big := bytes.Repeat([]byte("ozvia"), 200_000)
	web := httptest.NewUnstartedServer(http.HandlerFunc(func(rw http.ResponseWriter, r *http.Request) {
		b, _ := io.ReadAll(r.Body)
		if r.URL.Path == "/big" {
			rw.Write(big)
		} else {
			io.WriteString(rw, r.Host+" got "+string(b))
		}
	}))
	web.TLS = cfg
	web.StartTLS()
	t.Cleanup(web.Close)

	dns := httptest.NewUnstartedServer(http.HandlerFunc(func(rw http.ResponseWriter, r *http.Request) {
		if w.dnsDown.Load() {
			rw.WriteHeader(503)
			return
		}
		q, _ := io.ReadAll(r.Body)
		a := append([]byte{}, q...)
		a[2] |= 0x80
		if bytes.Contains(q, []byte("missing")) {
			a[3] |= 3
		} else if q[len(q)-3] == 1 {
			a[7] = 1
			a = append(a, 0xC0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 127, 0, 0, 1)
		}
		rw.Write(a)
	}))
	dns.TLS = cfg.Clone()
	dns.StartTLS()
	t.Cleanup(dns.Close)
	u, _ := url.Parse(dns.URL)
	w.dns = &Resolver{cache: map[string]cached{}, routes: []*route{newRoute(provider{"Test", "https://dns.test:" + u.Port() + "/dns-query", []string{"127.0.0.1"}}, RecordSplit, &tls.Config{RootCAs: w.pool})}}

	ln, _ := net.Listen("tcp", "127.0.0.1:0")
	t.Cleanup(func() { ln.Close() })
	_, w.port, _ = net.SplitHostPort(ln.Addr().String())
	go func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				return
			}
			go func() {
				defer c.Close()
				up, err := net.Dial("tcp", web.Listener.Addr().String())
				if err != nil {
					return
				}
				defer up.Close()
				go func() { io.Copy(c, up); c.(*net.TCPConn).CloseWrite() }()
				var seen []byte
				b := make([]byte, 1500)
				for {
					n, err := c.Read(b)
					if n > 0 {
						if len(seen) < 8000 {
							seen = append(seen, b[:n]...)
							if blocked(seen, b[:n]) {
								w.cuts.Add(1)
								c.(*net.TCPConn).SetLinger(0)
								return
							}
						}
						up.Write(b[:n])
					}
					if err != nil {
						up.(*net.TCPConn).CloseWrite()
						time.Sleep(time.Second)
						return
					}
				}
			}()
		}
	}()
	return w
}

func perPacket(_, chunk []byte) bool {
	return bytes.Contains(chunk, []byte("roblox.com")) || bytes.Contains(chunk, []byte("rbxcdn.com"))
}

// rebuild joins packets before looking, but reads only the first TLS record.
func rebuild(seen, _ []byte) bool {
	n := recordSize(seen)
	if n == 0 || len(seen) < n {
		return false
	}
	return perPacket(nil, seen[:n])
}

// strict joins every packet and searches all of it for the name.
func strict(seen, _ []byte) bool { return perPacket(nil, seen) }

func (w *world) checker() *Checker {
	return &Checker{DNS: w.dns, Roots: w.pool, port: w.port, system: func(ctx context.Context, _ string) (net.Conn, error) {
		return net.Dial("tcp", "127.0.0.1:"+w.port)
	}}
}

func (w *world) relay(t *testing.T, m Method) (*Relay, *http.Client) {
	r := NewRelay(w.dns, func(s string) { t.Log(s) })
	r.port, r.firstReply = w.port, 2*time.Second
	r.SetMethod(m)
	if err := r.Start("0"); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(r.Stop)
	pu, _ := url.Parse("http://" + r.Addr())
	return r, &http.Client{Timeout: 10 * time.Second, Transport: &http.Transport{Proxy: http.ProxyURL(pu), TLSClientConfig: &tls.Config{RootCAs: w.pool}}}
}

func hello(t *testing.T, host string) []byte {
	a, b := net.Pipe()
	go tls.Client(a, &tls.Config{ServerName: host}).Handshake()
	buf := make([]byte, 20000)
	n, err := io.ReadAtLeast(b, buf, 6)
	for err == nil && n < recordSize(buf[:n]) {
		var k int
		k, err = b.Read(buf[n:])
		n += k
	}
	a.Close()
	return buf[:n]
}

// unwrap joins the record bodies again, as a server does.
func unwrap(b []byte) (body []byte) {
	for len(b) >= 5 {
		n := u16(b, 3)
		body = append(body, b[5:5+n]...)
		b = b[5+n:]
	}
	return
}

func TestPlansKeepTheMessage(t *testing.T) {
	for _, name := range append([]string{"roblox.com", "a.b.c.roblox.com"}, Sites...) {
		testPlans(t, name)
	}
}

func TestMainLabel(t *testing.T) {
	for h, want := range map[string]string{"clientsettingscdn.roblox.com": "roblox", "roblox.com": "roblox", "www.ornek.com.tr": "ornek", "com.tr": "com", "x.com": "x", "localhost": "localhost", "": "", "a..b": ""} {
		if off, n := mainLabel(h); h[off:off+n] != want {
			t.Error(h, h[off:off+n])
		}
	}
}

func testPlans(t *testing.T, name string) {
	h := hello(t, name)
	if host, _ := sni(h); host != name {
		t.Fatal("sni", host)
	}
	for _, m := range Methods {
		parts, changed := plan(h, m)
		var all []byte
		for _, p := range parts {
			if m != Record && perPacket(nil, p.b) {
				t.Errorf("%s leaves the whole name in one packet", m)
			}
			if len(p.b) == 0 {
				t.Errorf("%s has an empty piece", m)
			}
			all = append(all, p.b...)
		}
		if !changed || !bytes.Equal(unwrap(all), h[5:]) {
			t.Errorf("%s changed what the server reads", m)
		}
		if bytes.Contains(all, []byte("roblox")) && (m == Record || m == RecordSplit) {
			t.Errorf("%s still shows the name", m)
		}
	}
	if p, c := plan(h, None); c || len(p) != 1 {
		t.Error("off must not change anything")
	}
}

func TestBrokenGreetingsDoNotCrash(t *testing.T) {
	h := hello(t, "www.roblox.com")
	for i := range h {
		for _, m := range Methods {
			plan(h[:i], m)
		}
		for _, v := range []byte{0, 1, 0x7f, 0xff} {
			x := bytes.Clone(h)
			x[i] = v
			sni(x)
			parts, _ := plan(x, RecordSplit)
			if len(parts) == 0 {
				t.Fatal("lost the message")
			}
		}
	}
}

func FuzzDNSAnswer(f *testing.F) {
	q, _ := buildQuery("www.roblox.com", 1)
	q[2] |= 0x80
	q[7] = 1
	f.Add(append(q, 0xC0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 1, 2, 3, 4))
	f.Fuzz(func(t *testing.T, b []byte) {
		parseAnswer(b, 1)
		parseAnswer(b, 28)
		sni(b)
		plan(b, Chunks)
		plan(b, RecordSplit)
	})
}

func TestFinder(t *testing.T) {
	for name, tc := range map[string]struct {
		f    func(a, b []byte) bool
		want func(Finding) bool
	}{
		"open network":   {func(_, _ []byte) bool { return false }, func(f Finding) bool { return f.All && f.Normal }},
		"packet filter":  {perPacket, func(f Finding) bool { return f.All && !f.Normal && f.Method == RecordSplit }},
		"rebuild filter": {rebuild, func(f Finding) bool { return f.All && f.Method == RecordSplit }},
		"strict filter":  {strict, func(f Finding) bool { return f.All && f.Method == RecordSplit }},
		"cuts all":       {func(_, _ []byte) bool { return true }, func(f Finding) bool { return !f.All && !f.Normal && !f.Address }},
	} {
		t.Run(name, func(t *testing.T) {
			w := newWorld(t, tc.f)
			f := w.checker().Find(context.Background(), "", func(s string) { t.Log(s) })
			if !tc.want(f) {
				t.Errorf("%+v", f)
			}
		})
	}
	t.Run("blocked by address", func(t *testing.T) {
		w := newWorld(t, perPacket)
		k := w.checker()
		l, _ := net.Listen("tcp", "127.0.0.1:0")
		_, k.port, _ = net.SplitHostPort(l.Addr().String())
		l.Close()
		k.system = nil
		if f := k.Find(context.Background(), "", func(string) {}); !f.Address {
			t.Errorf("%+v", f)
		}
	})
	t.Run("no dns", func(t *testing.T) {
		w := newWorld(t, perPacket)
		w.dnsDown.Store(true)
		if f := w.checker().Find(context.Background(), "", func(string) {}); !f.NoDNS {
			t.Errorf("%+v", f)
		}
	})
}

func TestCheckerRefusesFakeCertificate(t *testing.T) {
	w := newWorld(t, func(_, _ []byte) bool { return false })
	k := w.checker()
	k.Roots = x509.NewCertPool()
	s, all := k.Check(context.Background(), RecordSplit)
	if all || !strings.Contains(s[0].Reason, "certificate") {
		t.Errorf("%+v", s)
	}
}

func TestRelay(t *testing.T) {
	w := newWorld(t, rebuild)
	r, c := w.relay(t, RecordSplit)
	res, err := c.Post("https://apis.roblox.com/x", "text/plain", strings.NewReader("hi"))
	if err != nil {
		t.Fatal(err)
	}
	b, _ := io.ReadAll(res.Body)
	if string(b) != "apis.roblox.com got hi" {
		t.Error(string(b))
	}
	res, err = c.Get("https://assetdelivery.roblox.com/big")
	if err != nil {
		t.Fatal(err)
	}
	if b, _ = io.ReadAll(res.Body); len(b) != 1_000_000 {
		t.Error("big download", len(b))
	}
	if r.Adjusted.Load() != 2 || w.cuts.Load() != 0 || r.Down.Load() < 1_000_000 {
		t.Error(r.Adjusted.Load(), w.cuts.Load(), r.Down.Load())
	}
	if _, err := c.Get("https://missing.roblox.com/"); err == nil {
		t.Error("missing name opened")
	}
}

func TestRelayChangesMethodWhenCut(t *testing.T) {
	w := newWorld(t, rebuild)
	r, c := w.relay(t, Split) // Split fails against this filter
	for range 2 {
		res, err := c.Get("https://www.roblox.com/")
		if err != nil {
			t.Fatal(err)
		}
		res.Body.Close()
		c.CloseIdleConnections()
	}
	if w.cuts.Load() != 1 { // the second visit remembers what worked
		t.Error("cuts", w.cuts.Load())
	}
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.learnt["www.roblox.com"] != RecordSplit {
		t.Error(r.learnt)
	}
}

func TestRelayRefusesWebPages(t *testing.T) {
	w := newWorld(t, perPacket)
	r, _ := w.relay(t, RecordSplit)
	res, err := http.Get("http://" + r.Addr() + "/anything")
	if err != nil {
		t.Fatal(err)
	}
	if res.StatusCode != 400 {
		t.Error(res.Status)
	}
	if !strings.HasPrefix(r.Addr(), "127.0.0.1:") {
		t.Error("reachable from the network", r.Addr())
	}
}

func TestPrivateAnswersAreDropped(t *testing.T) {
	allowPrivate = false
	defer func() { allowPrivate = true }()
	q, _ := buildQuery("www.roblox.com", 1)
	q[2] |= 0x80
	q[7] = 1
	if ips, _, _ := parseAnswer(append(q, 0xC0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 192, 168, 1, 1), 1); len(ips) != 0 {
		t.Error(ips)
	}
}
