package main

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"syscall"
	"testing"
	"time"

	"ozvia/engine"
)

func script() string { return readRegString(syscall.HKEY_CURRENT_USER, inetKey, "AutoConfigURL") }

// The test binary copies itself as Studio: started with this variable it writes down its settings.
func TestMain(m *testing.M) {
	if f := os.Getenv("FAKE_STUDIO"); f != "" {
		os.WriteFile(f, []byte(os.Getenv("HTTPS_PROXY")+"|"+os.Getenv("NO_PROXY")), 0o600)
		time.Sleep(3 * time.Second)
		return
	}
	os.Exit(m.Run())
}

func TestWholeRun(t *testing.T) {
	base := t.TempDir()
	t.Setenv("LOCALAPPDATA", base)
	a, err := newApp()
	if err != nil {
		t.Fatal(err)
	}
	a.url = "http://127.0.0.1:5000"
	a.look = func(context.Context, engine.Method, func(string)) engine.Finding {
		return engine.Finding{Method: engine.Disorder, All: true, Sites: []engine.SiteResult{{Host: "www.roblox.com", OK: true}}}
	}
	a.openStudio()
	if !strings.Contains(a.note, "isn't installed") || a.status != "on" {
		t.Error("missing studio:", a.note, a.status)
	}
	if !strings.HasPrefix(script(), a.url+"/proxy.pac") || !strings.Contains(a.pac(), "PROXY 127.0.0.1:") {
		t.Error("browsers:", script())
	}
	dir := filepath.Join(base, "Roblox", "Versions", "version-1")
	os.MkdirAll(dir, 0o700)
	self, _ := os.Executable()
	b, _ := os.ReadFile(self)
	os.WriteFile(filepath.Join(dir, "RobloxStudioBeta.exe"), b, 0o700)
	out := filepath.Join(base, "env.txt")
	t.Setenv("FAKE_STUDIO", out)
	a.openStudio()
	time.Sleep(1500 * time.Millisecond)
	got, _ := os.ReadFile(out)
	if want := "http://" + a.relay.Addr() + "|localhost,127.0.0.1"; !strings.HasPrefix(string(got), want) {
		t.Errorf("studio got %q, want %q", got, want)
	}
	if !studioRunning() {
		t.Error("did not notice Studio")
	}
	a.openStudio()
	if !strings.Contains(a.note, "already open") {
		t.Error(a.note)
	}
	a.disconnect()
	if script() != "" {
		t.Error("setting left behind:", script())
	}
	if b, _ := newApp(); b.set.Method != engine.Disorder {
		t.Error("did not remember the method")
	}
	time.Sleep(2 * time.Second)
}

func TestCrashIsCleanedUp(t *testing.T) {
	d := t.TempDir()
	if err := setProxy(d, "http://127.0.0.1:1/proxy.pac?1"); err != nil {
		t.Fatal(err)
	}
	restoreProxy(d) // what the next start does
	if script() != "" {
		t.Error(script())
	}
}

func TestOtherProgramsProxyIsLeftAlone(t *testing.T) {
	d := t.TempDir()
	const other = "http://school.example/proxy.pac"
	writeRegString("AutoConfigURL", other)
	defer writeRegString("AutoConfigURL", "")
	if setProxy(d, "http://127.0.0.1:1/proxy.pac") == nil {
		t.Error("overwrote another program's setting")
	}
	restoreProxy(d)
	if script() != other {
		t.Error("changed to", script())
	}
}
