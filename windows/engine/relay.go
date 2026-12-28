package engine

import (
	"bufio"
	"context"
	"errors"
	"io"
	"net"
	"net/http"
	"net/netip"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

// Relay is a small proxy that only programs on this PC can reach.
type Relay struct {
	DNS    *Resolver
	Log    func(string)
	ln     net.Listener
	method atomic.Value
	slots  chan struct{}
	mu     sync.Mutex
	open   map[net.Conn]struct{}
	learnt map[string]Method

	Up, Down, Active, Adjusted atomic.Int64
	port                       string // tests send every connection to this port instead
	firstReply                 time.Duration
}

func NewRelay(dns *Resolver, log func(string)) *Relay {
	r := &Relay{DNS: dns, Log: log, slots: make(chan struct{}, 768), open: map[net.Conn]struct{}{}, learnt: map[string]Method{}, firstReply: 6 * time.Second}
	r.method.Store(RecordSplit)
	return r
}

func (r *Relay) Method() Method { return r.method.Load().(Method) }
func (r *Relay) SetMethod(m Method) {
	r.method.Store(m)
	r.mu.Lock()
	clear(r.learnt)
	r.mu.Unlock()
}
func (r *Relay) Addr() string { return r.ln.Addr().String() }

// Start listens on the preferred port, or any free one if it is taken.
func (r *Relay) Start(preferred string) (err error) {
	if r.ln, err = net.Listen("tcp4", "127.0.0.1:"+preferred); err != nil {
		if r.ln, err = net.Listen("tcp4", "127.0.0.1:0"); err != nil {
			return err
		}
	}
	go func() {
		for {
			c, err := r.ln.Accept()
			if errors.Is(err, net.ErrClosed) {
				return
			}
			if err != nil {
				time.Sleep(50 * time.Millisecond)
				continue
			}
			select {
			case r.slots <- struct{}{}:
				go func() {
					defer func() { <-r.slots }()
					r.serve(c)
				}()
			default:
				c.Close()
			}
		}
	}()
	return nil
}

func (r *Relay) Stop() {
	r.ln.Close()
	r.mu.Lock()
	defer r.mu.Unlock()
	for c := range r.open {
		c.Close()
	}
}

func (r *Relay) track(c net.Conn) func() {
	r.mu.Lock()
	r.open[c] = struct{}{}
	r.mu.Unlock()
	return func() {
		c.Close()
		r.mu.Lock()
		delete(r.open, c)
		r.mu.Unlock()
	}
}

func (r *Relay) serve(c net.Conn) {
	defer r.track(c)()
	br := bufio.NewReaderSize(c, 32<<10)
	c.SetReadDeadline(time.Now().Add(20 * time.Second))
	req, err := http.ReadRequest(br)
	if err != nil {
		return
	}
	c.SetReadDeadline(time.Time{})
	if req.Method == "CONNECT" {
		r.tunnel(c, br, req.Host)
		return
	}
	// A normal web request to this port did not come from a proxy client. Refuse it.
	if req.URL.Scheme != "http" || req.URL.Host == "" {
		io.WriteString(c, "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
		return
	}
	r.plain(c, req)
}

func fail(c net.Conn) {
	io.WriteString(c, "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
}

func (r *Relay) tunnel(c net.Conn, br *bufio.Reader, target string) {
	host, port, err := net.SplitHostPort(target)
	if err != nil {
		fail(c)
		return
	}
	up, err := r.dial(host, port)
	if err != nil {
		r.Log(host + ": " + Explain(err))
		fail(c)
		return
	}
	r.Active.Add(1)
	defer r.Active.Add(-1)
	if _, err := io.WriteString(c, "HTTP/1.1 200 Connection Established\r\n\r\n"); err != nil {
		up.Close()
		return
	}
	first, hello := readFirst(c, br)
	if len(first) == 0 {
		up.Close()
		return
	}
	if !hello {
		defer r.track(up)()
		if _, err := up.Write(first); err == nil {
			r.Up.Add(int64(len(first)))
			r.pipe(c, br, up)
		}
		return
	}
	// The program has only sent its greeting. Until the server answers, the greeting can be
	// sent again with another method without the program noticing.
	r.mu.Lock()
	m, known := r.learnt[host]
	r.mu.Unlock()
	if !known {
		m = r.Method()
	}
	reply := make([]byte, 16<<10)
	for try, m := range retryOrder(m) {
		if try > 0 {
			if up, err = r.dial(host, port); err != nil {
				break
			}
		}
		done := r.track(up)
		parts, changed := plan(first, m)
		var n int
		if err = send(up, parts); err == nil {
			up.SetReadDeadline(time.Now().Add(r.firstReply))
			n, err = up.Read(reply)
			up.SetReadDeadline(time.Time{})
		}
		if n > 0 {
			if changed {
				r.Adjusted.Add(1)
			}
			if try > 0 {
				r.Log(host + ": opened with " + m.Label())
				r.mu.Lock()
				if len(r.learnt) > 1000 {
					clear(r.learnt)
				}
				r.learnt[host] = m
				r.mu.Unlock()
			}
			r.Up.Add(int64(len(first)))
			r.Down.Add(int64(n))
			if _, err := c.Write(reply[:n]); err == nil {
				r.pipe(c, br, up)
			}
			done()
			return
		}
		done()
	}
	r.Log(host + ": " + Explain(err))
}

func retryOrder(m Method) []Method {
	out := []Method{m}
	for _, k := range Methods {
		if k != m && len(out) < 3 && (k == RecordSplit || k == Disorder || k == Split) {
			out = append(out, k)
		}
	}
	return out
}

// readFirst returns the first bytes from the program and, for TLS, the whole greeting:
// browsers now send ones that do not fit in a single packet.
func readFirst(c net.Conn, br *bufio.Reader) (b []byte, hello bool) {
	c.SetReadDeadline(time.Now().Add(60 * time.Second))
	defer c.SetReadDeadline(time.Time{})
	buf := make([]byte, 16<<10)
	n, _ := br.Read(buf)
	b = append(b, buf[:n]...)
	for n > 0 && len(b) < 6 && b[0] == 0x16 {
		n, _ = br.Read(buf)
		b = append(b, buf[:n]...)
	}
	if !isHello(b) {
		return b, false
	}
	size := recordSize(b)
	c.SetReadDeadline(time.Now().Add(5 * time.Second))
	for len(b) < size && n > 0 {
		n, _ = br.Read(buf)
		b = append(b, buf[:n]...)
	}
	return b, true
}

func (r *Relay) pipe(c net.Conn, br io.Reader, up net.Conn) {
	done := make(chan struct{})
	go func() {
		io.Copy(up, &counter{br, &r.Up})
		halfClose(up)
		close(done)
	}()
	io.Copy(c, &counter{up, &r.Down})
	halfClose(c)
	// The server is finished; give the program a moment to say goodbye.
	c.SetReadDeadline(time.Now().Add(15 * time.Second))
	<-done
}

func halfClose(c net.Conn) {
	if t, ok := c.(*net.TCPConn); ok {
		t.CloseWrite()
	}
}

type counter struct {
	io.Reader
	n *atomic.Int64
}

func (c *counter) Read(b []byte) (int, error) {
	n, err := c.Reader.Read(b)
	c.n.Add(int64(n))
	return n, err
}

func (r *Relay) plain(c net.Conn, req *http.Request) {
	host, port := req.URL.Hostname(), req.URL.Port()
	if port == "" {
		port = "80"
	}
	up, err := r.dial(host, port)
	if err != nil {
		r.Log(host + ": " + Explain(err))
		fail(c)
		return
	}
	defer r.track(up)()
	r.Active.Add(1)
	defer r.Active.Add(-1)
	for _, h := range strings.Split(req.Header.Get("Connection"), ",") {
		req.Header.Del(strings.TrimSpace(h))
	}
	for _, h := range []string{"Connection", "Proxy-Connection", "Proxy-Authorization", "Keep-Alive", "Te", "Upgrade"} {
		req.Header.Del(h)
	}
	req.Close = true
	w := bufio.NewWriterSize(&firstWrite{Conn: up, m: r.Method()}, 32<<10)
	go func() {
		if req.Write(w) == nil {
			w.Flush()
		} else {
			up.Close()
		}
	}()
	n, _ := io.Copy(c, up)
	r.Down.Add(n)
}

func (r *Relay) dial(host, port string) (net.Conn, error) {
	if r.port != "" {
		port = r.port
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	if _, err := netip.ParseAddr(host); err == nil || !strings.Contains(host, ".") || strings.HasSuffix(host, ".local") {
		return (&net.Dialer{Timeout: 8 * time.Second}).DialContext(ctx, "tcp", net.JoinHostPort(host, port))
	}
	ips, err := r.DNS.Lookup(ctx, host)
	if err != nil {
		return nil, err
	}
	return dialAny(ctx, ips, port)
}

// dialAny starts with the first address and adds the next ones if it is slow.
func dialAny(ctx context.Context, ips []netip.Addr, port string) (net.Conn, error) {
	ips = ips[:min(len(ips), 4)]
	type res struct {
		c   net.Conn
		err error
	}
	ctx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	out := make(chan res, len(ips))
	for i, ip := range ips {
		go func() {
			select {
			case <-time.After(time.Duration(i) * 400 * time.Millisecond):
			case <-ctx.Done():
				out <- res{nil, ctx.Err()}
				return
			}
			c, err := (&net.Dialer{}).DialContext(ctx, "tcp", net.JoinHostPort(ip.String(), port))
			out <- res{c, err}
		}()
	}
	var first error
	for i := range ips {
		a := <-out
		if a.err == nil {
			cancel()
			go func() { // close any slower winner
				for range len(ips) - i - 1 {
					if b := <-out; b.c != nil {
						b.c.Close()
					}
				}
			}()
			return a.c, nil
		}
		if first == nil {
			first = a.err
		}
	}
	return nil, connectError{first}
}

type connectError struct{ error }

func (e connectError) Unwrap() error { return e.error }
