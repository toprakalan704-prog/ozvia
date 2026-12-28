package main

import (
	"net/http/httptest"
	"slices"
	"strings"
	"testing"

	"ozvia/engine"
)

func testApp() *app {
	return &app{dir: "", token: "secret", status: "off", quit: make(chan struct{}), dns: engine.NewResolver()}
}

func TestOnlyTheWindowCanPressButtons(t *testing.T) {
	a := testApp()
	h := a.routes("127.0.0.1:5000")
	for _, tc := range []struct {
		host, key, path string
		want            int
	}{
		{"127.0.0.1:5000", "", "/api/quit", 403},
		{"127.0.0.1:5000", "wrong", "/api/quit", 403},
		{"evil.example", "secret", "/api/quit", 403},
		{"127.0.0.1:5000", "secret", "/api/quit", 200},
	} {
		r := httptest.NewRequest("POST", tc.path, nil)
		r.Host = tc.host
		r.Header.Set("X-Ozvia", tc.key)
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if w.Code != tc.want {
			t.Errorf("%+v got %d", tc, w.Code)
		}
	}
	select {
	case <-a.quit:
	default:
		t.Error("quit did not work")
	}
	r := httptest.NewRequest("GET", "/", nil)
	r.Host = "127.0.0.1:5000"
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	if w.Code != 200 || strings.Contains(w.Body.String(), "secret") || !strings.Contains(w.Header().Get("Content-Security-Policy"), "default-src 'none'") {
		t.Error("page", w.Code)
	}
}

func TestStudioEnvironment(t *testing.T) {
	e := studioEnv([]string{"PATH=x", "https_proxy=http://other", "No_Proxy=*"}, "127.0.0.1:18890")
	if !slices.Contains(e, "HTTPS_PROXY=http://127.0.0.1:18890") || slices.Contains(e, "https_proxy=http://other") || slices.Contains(e, "No_Proxy=*") || !slices.Contains(e, "PATH=x") {
		t.Error(e)
	}
}

func TestProxyListIsDirectWhenOff(t *testing.T) {
	if p := testApp().pac(); strings.Contains(p, "PROXY") {
		t.Error(p)
	}
}
