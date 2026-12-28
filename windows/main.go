// Ozvia for Windows: opens Roblox and Roblox Studio on networks that cut them off by name.
// No driver, no admin rights, no account. Nothing is sent to Ozvia.
package main

import (
	"context"
	"crypto/rand"
	"crypto/subtle"
	"embed"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io/fs"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"

	"ozvia/engine"
)

var version = "0.1.0"

//go:embed ui
var uiFiles embed.FS

// Only these addresses go through Ozvia in browsers. Everything else is left alone.
var domains = []string{"roblox.com", "rbxcdn.com", "rbx.com"}

type settings struct {
	Browsers bool          `json:"browsers"`
	Method   engine.Method `json:"method"`
}

type app struct {
	mu      sync.Mutex
	dir     string
	token   string
	url     string
	set     settings
	status  string // off, finding, on, partly, address, nodns
	step    string
	find    engine.Finding
	since   time.Time
	note    string
	log     []string
	cancel  context.CancelFunc
	relay   *engine.Relay
	dns     *engine.Resolver
	windows int
	seen    time.Time // last time a window was open
	quit    chan struct{}
	look    func(context.Context, engine.Method, func(string)) engine.Finding
	once    sync.Once
}

func main() {
	a, err := newApp()
	if err != nil {
		alert("Ozvia could not start: " + err.Error())
		os.Exit(1)
	}
	studio := len(os.Args) > 1 && os.Args[1] == "--studio"
	action := "show"
	if studio {
		action = "studio"
	}
	if a.handOver(action) {
		return
	}
	restoreProxy(a.dir) // in case the PC lost power last time
	if err := a.listen(); err != nil {
		alert("Ozvia could not start: " + err.Error())
		os.Exit(1)
	}
	if studio {
		go a.openStudio()
	}
	if os.Getenv("OZVIA_NO_WINDOW") == "" {
		openWindow(a.url+"/#"+a.token, filepath.Join(a.dir, "window"))
	}
	go a.watch()
	<-a.quit
	a.disconnect()
	os.Remove(filepath.Join(a.dir, "run.json"))
}

func newApp() (*app, error) {
	base, err := os.UserCacheDir() // %LocalAppData%
	if err != nil {
		return nil, err
	}
	dir := filepath.Join(base, "Ozvia")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, err
	}
	b := make([]byte, 24)
	rand.Read(b)
	a := &app{dir: dir, token: hex.EncodeToString(b), status: "off", set: settings{Browsers: true}, quit: make(chan struct{}), seen: time.Now().Add(20 * time.Second), dns: engine.NewResolver()}
	a.look = (&engine.Checker{DNS: a.dns}).Find
	if b, err := os.ReadFile(filepath.Join(dir, "settings.json")); err == nil {
		json.Unmarshal(b, &a.set)
	}
	return a, nil
}

func (a *app) save() {
	b, _ := json.Marshal(a.set)
	os.WriteFile(filepath.Join(a.dir, "settings.json"), b, 0o600)
}

type running struct{ URL, Token string }

// handOver passes the click to an Ozvia that is already open.
func (a *app) handOver(action string) bool {
	b, err := os.ReadFile(filepath.Join(a.dir, "run.json"))
	var r running
	if err != nil || json.Unmarshal(b, &r) != nil || !strings.HasPrefix(r.URL, "http://127.0.0.1:") {
		return false
	}
	req, err := http.NewRequest("POST", r.URL+"/api/"+action, nil)
	if err != nil {
		return false
	}
	req.Header.Set("X-Ozvia", r.Token)
	c := &http.Client{Timeout: 3 * time.Second, Transport: &http.Transport{Proxy: nil}}
	res, err := c.Do(req)
	if err != nil {
		return false
	}
	res.Body.Close()
	return res.StatusCode == 200
}

func (a *app) listen() error {
	ln, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		return err
	}
	a.url = "http://" + ln.Addr().String()
	s := &http.Server{Handler: a.routes(ln.Addr().String()), ReadHeaderTimeout: 10 * time.Second}
	go s.Serve(ln)
	b, _ := json.Marshal(running{a.url, a.token})
	return os.WriteFile(filepath.Join(a.dir, "run.json"), b, 0o600)
}

func (a *app) routes(host string) http.Handler {
	files, _ := fs.Sub(uiFiles, "ui")
	static := http.FileServerFS(files)
	mux := http.NewServeMux()
	mux.Handle("GET /", static)
	mux.HandleFunc("GET /proxy.pac", func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/x-ns-proxy-autoconfig")
		fmt.Fprint(w, a.pac())
	})
	api := func(path string, f func(w http.ResponseWriter, r *http.Request)) {
		mux.HandleFunc(path, func(w http.ResponseWriter, r *http.Request) {
			// The key is only known to Ozvia's own window, so websites can't press buttons here.
			if subtle.ConstantTimeCompare([]byte(r.Header.Get("X-Ozvia")), []byte(a.token)) != 1 {
				http.Error(w, "no", http.StatusForbidden)
				return
			}
			f(w, r)
		})
	}
	api("GET /api/events", a.events)
	api("POST /api/connect", func(http.ResponseWriter, *http.Request) { go a.connect() })
	api("POST /api/disconnect", func(http.ResponseWriter, *http.Request) { a.disconnect() })
	api("POST /api/studio", func(http.ResponseWriter, *http.Request) { go a.openStudio() })
	api("POST /api/show", func(http.ResponseWriter, *http.Request) {
		openWindow(a.url+"/#"+a.token, filepath.Join(a.dir, "window"))
	})
	api("POST /api/quit", func(http.ResponseWriter, *http.Request) { a.stop() })
	api("POST /api/browsers", func(_ http.ResponseWriter, r *http.Request) { a.setBrowsers(r.URL.Query().Get("on") == "1") })
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Host != host { // stops outside names that were pointed at this PC
			http.Error(w, "no", http.StatusForbidden)
			return
		}
		h := w.Header()
		h.Set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; font-src 'self'; img-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("Cache-Control", "no-store")
		mux.ServeHTTP(w, r)
	})
}

func (a *app) pac() string {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.relay == nil {
		return "function FindProxyForURL(url, host) { return 'DIRECT'; }\n"
	}
	d, _ := json.Marshal(domains)
	// DIRECT at the end: if Ozvia ever stops, browsers simply go on without it.
	return fmt.Sprintf(`function FindProxyForURL(url, host) {
  var d = %s;
  host = host.toLowerCase();
  for (var i = 0; i < d.length; i++)
    if (host === d[i] || host.slice(-d[i].length - 1) === '.' + d[i]) return 'PROXY %s; DIRECT';
  return 'DIRECT';
}
`, d, a.relay.Addr())
}

type view struct {
	Version  string              `json:"version"`
	Status   string              `json:"status"`
	Step     string              `json:"step"`
	Method   string              `json:"method"`
	DNS      string              `json:"dns"`
	Normal   bool                `json:"normal"`
	Sites    []engine.SiteResult `json:"sites"`
	Seconds  int64               `json:"seconds"`
	Up       int64               `json:"up"`
	Down     int64               `json:"down"`
	Active   int64               `json:"active"`
	Adjusted int64               `json:"adjusted"`
	VPN      string              `json:"vpn"`
	Studio   bool                `json:"studio"`
	Browsers bool                `json:"browsers"`
	Note     string              `json:"note"`
	Log      []string            `json:"log"`
}

func (a *app) view(vpn string, studio bool) view {
	a.mu.Lock()
	defer a.mu.Unlock()
	v := view{Version: version, Status: a.status, Step: a.step, Method: a.find.Method.Label(), DNS: a.dns.Name(), Normal: a.find.Normal, Sites: a.find.Sites,
		VPN: vpn, Studio: studio, Browsers: a.set.Browsers, Note: a.note, Log: slices.Clone(a.log)}
	if a.relay != nil {
		v.Seconds = int64(time.Since(a.since).Seconds())
		v.Up, v.Down, v.Active, v.Adjusted = a.relay.Up.Load(), a.relay.Down.Load(), a.relay.Active.Load(), a.relay.Adjusted.Load()
	}
	return v
}

func (a *app) events(w http.ResponseWriter, r *http.Request) {
	a.window(1)
	defer a.window(-1)
	fl, ok := w.(http.Flusher)
	if !ok {
		return
	}
	enc := json.NewEncoder(w)
	tick := time.NewTicker(500 * time.Millisecond)
	defer tick.Stop()
	var vpn string
	var studio bool
	for i := 0; ; i++ {
		if i%6 == 0 {
			vpn, studio = vpnName(), studioRunning()
		}
		if enc.Encode(a.view(vpn, studio)) != nil {
			return
		}
		fl.Flush()
		select {
		case <-r.Context().Done():
			return
		case <-a.quit:
			return
		case <-tick.C:
		}
	}
}

func (a *app) window(n int) {
	a.mu.Lock()
	a.windows += n
	a.seen = time.Now()
	a.mu.Unlock()
}

func (a *app) stop() { a.once.Do(func() { close(a.quit) }) }

// watch closes Ozvia once its window is gone, but never while Studio still needs it.
func (a *app) watch() {
	for {
		time.Sleep(2 * time.Second)
		a.mu.Lock()
		gone := a.windows == 0 && time.Since(a.seen) > 6*time.Second && a.status != "finding"
		a.mu.Unlock()
		if gone && !studioRunning() {
			a.stop()
			return
		}
	}
}

func (a *app) say(s string) {
	a.mu.Lock()
	defer a.mu.Unlock()
	a.log = append(a.log, time.Now().Format("15:04:05")+"  "+s)
	if len(a.log) > 120 {
		a.log = slices.Clone(a.log[len(a.log)-120:])
	}
}

func (a *app) setNote(s string) {
	a.mu.Lock()
	a.note = s
	a.mu.Unlock()
}

// connect finds what works and turns the bypass on. It reports if Roblox can be used.
func (a *app) connect() bool {
	a.mu.Lock()
	if a.status == "finding" {
		a.mu.Unlock()
		return false
	}
	if a.relay != nil {
		a.mu.Unlock()
		return true
	}
	ctx, cancel := context.WithCancel(context.Background())
	a.cancel, a.status, a.note, a.find = cancel, "finding", "", engine.Finding{}
	prefer := a.set.Method
	a.mu.Unlock()
	defer cancel()

	f := a.look(ctx, prefer, func(s string) {
		a.mu.Lock()
		a.step = s
		a.mu.Unlock()
		a.say(s)
	})
	if ctx.Err() != nil {
		return false
	}
	opened := 0
	for _, s := range f.Sites {
		if s.OK {
			opened++
		} else {
			a.say(s.Host + ": " + s.Reason)
		}
	}
	status := "on"
	switch {
	case f.NoDNS:
		status = "nodns"
	case f.Address || opened == 0:
		status = "address"
		if !f.Address {
			status = "failed"
		}
	case !f.All:
		status = "partly"
	}
	if status == "on" || status == "partly" {
		r := engine.NewRelay(a.dns, a.say)
		r.SetMethod(f.Method)
		if err := r.Start("18890"); err != nil {
			a.mu.Lock()
			a.status, a.step, a.note = "off", "", "Windows did not let Ozvia listen: "+err.Error()
			a.mu.Unlock()
			return false
		}
		a.mu.Lock()
		if ctx.Err() != nil {
			a.mu.Unlock()
			r.Stop()
			return false
		}
		a.relay, a.since = r, time.Now()
		if !f.Normal && f.All {
			a.set.Method = f.Method
			a.save()
		}
		browsers := a.set.Browsers
		a.mu.Unlock()
		if browsers {
			a.useBrowsers()
		}
		a.say("On, method: " + f.Method.Label())
	}
	a.mu.Lock()
	defer a.mu.Unlock()
	a.status, a.step, a.find = status, "", f
	return a.relay != nil
}

func (a *app) useBrowsers() {
	if err := setProxy(a.dir, a.url+"/proxy.pac?"+fmt.Sprint(time.Now().Unix())); err != nil {
		a.say("Browsers left alone: " + err.Error())
		a.setNote("Browsers are not covered: " + err.Error())
	}
}

func (a *app) setBrowsers(on bool) {
	a.mu.Lock()
	a.set.Browsers = on
	a.save()
	active := a.relay != nil
	a.mu.Unlock()
	if !on {
		restoreProxy(a.dir)
	} else if active {
		a.useBrowsers()
	}
}

func (a *app) disconnect() {
	restoreProxy(a.dir)
	a.mu.Lock()
	r := a.relay
	if a.cancel != nil {
		a.cancel()
	}
	if r != nil || a.status != "off" {
		a.log = append(a.log, time.Now().Format("15:04:05")+"  Off, Windows settings are back to normal")
	}
	a.relay, a.status, a.step, a.note, a.find = nil, "off", "", "", engine.Finding{}
	a.mu.Unlock()
	if r != nil {
		r.Stop()
	}
}

func (a *app) openStudio() {
	if studioRunning() {
		a.setNote("Studio is already open. Save your work and close it, then press the button again so it starts through Ozvia.")
		return
	}
	if !a.connect() {
		return
	}
	a.mu.Lock()
	addr := ""
	if a.relay != nil {
		addr = a.relay.Addr()
	}
	a.mu.Unlock()
	if addr == "" {
		return
	}
	var args []string
	if len(os.Args) > 2 && os.Args[1] == "--studio" {
		args = os.Args[2:]
	}
	if err := launchStudio(studioEnv(os.Environ(), addr), args); err != nil {
		a.say("Studio: " + err.Error())
		a.setNote(err.Error())
		return
	}
	a.say("Opened Roblox Studio through Ozvia")
	a.setNote("Studio is starting. You can close this window; Ozvia stays on until you close Studio.")
}

// studioEnv points only Studio at Ozvia. This PC and the home network stay direct,
// so local tools such as Rojo or a Studio plugin server keep working.
func studioEnv(env []string, addr string) []string {
	out := slices.DeleteFunc(slices.Clone(env), func(s string) bool {
		k, _, _ := strings.Cut(strings.ToUpper(s), "=")
		return k == "HTTPS_PROXY" || k == "HTTP_PROXY" || k == "ALL_PROXY" || k == "NO_PROXY"
	})
	p := "http://" + addr
	return append(out, "HTTPS_PROXY="+p, "HTTP_PROXY="+p, "NO_PROXY=localhost,127.0.0.1,::1,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16")
}
