// Package engine is the part of Ozvia for Windows that does the work: it looks names up over
// encrypted DNS and changes only how the first message of a connection is cut into pieces.
// The methods match app/src/main/java/dev/ozvia/app/engine/Desync.kt.
package engine

import (
	"bytes"
	"net"
	"strings"
	"time"
)

type Method string

const (
	None        Method = "none"
	RecordSplit Method = "record_split"
	Record      Method = "record"
	Split       Method = "split"
	Disorder    Method = "disorder"
	Chunks      Method = "chunks"
)

// Methods is the order the finder tries, gentlest reliable one first.
var Methods = []Method{RecordSplit, Record, Split, Disorder, Chunks}

func (m Method) Label() string {
	switch m {
	case RecordSplit:
		return "Balanced"
	case Record:
		return "Two-part hello"
	case Split:
		return "Light"
	case Disorder:
		return "Strong"
	case Chunks:
		return "Tiny pieces"
	}
	return "DNS only"
}

func (m Method) Valid() bool {
	for _, k := range Methods {
		if k == m {
			return true
		}
	}
	return false
}

type part struct {
	b      []byte
	lowTTL bool
}

const maxHello = 5 + 16384 + 256

func u16(b []byte, i int) int { return int(b[i])<<8 | int(b[i+1]) }

func isHello(b []byte) bool { return len(b) >= 6 && b[0] == 0x16 && b[1] == 3 && b[5] == 1 }

// recordSize is the length of the first TLS record with its header, or 0 if this is not one.
func recordSize(b []byte) int {
	if len(b) < 5 || b[0] != 0x16 || b[1] != 3 {
		return 0
	}
	n := 5 + u16(b, 3)
	if n > maxHello {
		return 0
	}
	return n
}

// sni finds the server name inside a ClientHello. Offsets are from the start of b.
func sni(b []byte) (host string, off int) {
	if !isHello(b) {
		return "", -1
	}
	at := func(i, n int) bool { return i >= 0 && n >= 0 && i+n <= len(b) }
	p := 5 + 4 + 2 + 32
	if !at(p, 1) {
		return "", -1
	}
	p += 1 + int(b[p])
	if !at(p, 2) {
		return "", -1
	}
	p += 2 + u16(b, p)
	if !at(p, 1) {
		return "", -1
	}
	p += 1 + int(b[p])
	if !at(p, 2) {
		return "", -1
	}
	end := min(len(b), p+2+u16(b, p))
	p += 2
	for p+4 <= end {
		typ, n, body := u16(b, p), u16(b, p+2), p+4
		if typ == 0 && at(body, 5) {
			ln := u16(b, body+3)
			if ln > 0 && ln < 256 && at(body+5, ln) {
				return string(b[body+5 : body+5+ln]), body + 5
			}
		}
		p = body + n
	}
	return "", -1
}

// splitRecord turns the first TLS record into two at offset cut. This is ordinary, valid TLS.
func splitRecord(b []byte, cut int) []byte {
	size := recordSize(b)
	if size == 0 || size > len(b) || cut <= 5 || cut >= size {
		return nil
	}
	first, second := cut-5, size-cut
	out := make([]byte, 0, len(b)+5)
	out = append(out, b[0], b[1], b[2], byte(first>>8), byte(first))
	out = append(out, b[5:cut]...)
	out = append(out, b[0], b[1], b[2], byte(second>>8), byte(second))
	return append(out, b[cut:]...)
}

// plan cuts the first message. Joined back together the server reads exactly the same request.
func plan(b []byte, m Method) (parts []part, changed bool) {
	whole := []part{{b: b}}
	if m == None || len(b) < 8 {
		return whole, false
	}
	if !isHello(b) {
		if off, n := httpHost(b); n > 1 {
			at, k := mainLabel(string(b[off : off+n]))
			cut := off + at + (k+1)/2
			return []part{{b: b[:cut]}, {b: b[cut:]}}, true
		}
		return whole, false
	}
	host, off := sni(b)
	cut, name := 8, 0
	if off > 0 {
		at, n := mainLabel(host)
		cut, name = off+at+(n+1)/2, n
	}
	if cut >= len(b) {
		return whole, false
	}
	two := []part{{b: b[:cut]}, {b: b[cut:]}}
	switch m {
	case Split:
		return two, true
	case Disorder:
		two[0].lowTTL = true
		return two, true
	case Record, RecordSplit:
		re := splitRecord(b, cut)
		if re == nil {
			return two, true
		}
		if m == Record {
			return []part{{b: re}}, true
		}
		// The second TCP cut lands inside the other half of the name.
		c := min(cut+5+max(1, name/4), len(re)-1)
		return []part{{b: re[:c]}, {b: re[c:]}}, true
	case Chunks:
		// Small pieces around the name; the rest goes in one go.
		start := max(1, cut-24)
		parts = append(parts, part{b: b[:start]})
		i := start
		for n := 0; i < len(b) && n < 16; n++ {
			e := min(len(b), i+4)
			parts = append(parts, part{b: b[i:e]})
			i = e
		}
		if i < len(b) {
			parts = append(parts, part{b: b[i:]})
		}
		return parts, true
	}
	return whole, false
}

// mainLabel finds the part filters look for: "roblox" in clientsettingscdn.roblox.com.
// Cutting the middle of the full address would leave roblox.com in one piece.
func mainLabel(host string) (off, n int) {
	l := strings.Split(host, ".")
	i := max(0, len(l)-2)
	if i > 0 && len(l[len(l)-1]) == 2 {
		switch l[i] { // example.com.tr, example.co.uk
		case "com", "co", "net", "org", "gov", "edu", "gen", "web", "k12", "ac":
			i--
		}
	}
	for _, v := range l[:i] {
		off += len(v) + 1
	}
	return off, len(l[i])
}

func httpHost(b []byte) (off, n int) {
	head := b[:min(len(b), 8)]
	ok := false
	for _, v := range []string{"GET ", "POST ", "HEAD ", "PUT ", "OPTIONS ", "DELETE ", "PATCH "} {
		ok = ok || strings.HasPrefix(string(head), v)
	}
	if !ok {
		return 0, 0
	}
	i := bytes.Index(bytes.ToLower(b), []byte("\r\nhost:"))
	if i < 0 {
		return 0, 0
	}
	i += 7
	for i < len(b) && b[i] == ' ' {
		i++
	}
	e := bytes.IndexByte(b[i:], '\r')
	if e < 0 {
		return 0, 0
	}
	return i, e
}

// send writes the pieces as separate packets (Go turns Nagle off by default).
func send(c net.Conn, parts []part) error {
	for i, p := range parts {
		if i > 0 {
			time.Sleep(time.Millisecond)
		}
		if p.lowTTL {
			// The first copy dies on the way, so the second half arrives first and Windows
			// then resends the first half by itself.
			restore, err := lowerTTL(c)
			if err == nil {
				_, err = c.Write(p.b)
				time.Sleep(3 * time.Millisecond)
				if e := restore(); err == nil {
					err = e
				}
				if err != nil {
					return err
				}
				continue
			}
		}
		if _, err := c.Write(p.b); err != nil {
			return err
		}
	}
	return nil
}

// firstWrite reshapes only the first write. Used for connections Ozvia opens itself.
type firstWrite struct {
	net.Conn
	m    Method
	done bool
}

func (f *firstWrite) Write(b []byte) (int, error) {
	if f.done {
		return f.Conn.Write(b)
	}
	f.done = true
	p, _ := plan(b, f.m)
	if err := send(f.Conn, p); err != nil {
		return 0, err
	}
	return len(b), nil
}
