package main

import (
	"encoding/json"
	"errors"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"time"
	"unsafe"
)

var (
	advapi  = syscall.NewLazyDLL("advapi32.dll")
	regSet  = advapi.NewProc("RegSetValueExW")
	regDel  = advapi.NewProc("RegDeleteValueW")
	netOpt  = syscall.NewLazyDLL("wininet.dll").NewProc("InternetSetOptionW")
	msgBox  = syscall.NewLazyDLL("user32.dll").NewProc("MessageBoxW")
	inetKey = `Software\Microsoft\Windows\CurrentVersion\Internet Settings`
)

func alert(s string) {
	t, _ := syscall.UTF16PtrFromString(s)
	c, _ := syscall.UTF16PtrFromString("Ozvia")
	msgBox.Call(0, uintptr(unsafe.Pointer(t)), uintptr(unsafe.Pointer(c)), 0x30)
}

func openKey(root syscall.Handle, path string, access uint32) (syscall.Handle, error) {
	p, err := syscall.UTF16PtrFromString(path)
	if err != nil {
		return 0, err
	}
	var h syscall.Handle
	return h, syscall.RegOpenKeyEx(root, p, 0, access, &h)
}

func readReg(root syscall.Handle, path, name string) (typ uint32, b []byte, err error) {
	h, err := openKey(root, path, syscall.KEY_READ)
	if err != nil {
		return 0, nil, err
	}
	defer syscall.RegCloseKey(h)
	n, _ := syscall.UTF16PtrFromString(name)
	b = make([]byte, 8192)
	size := uint32(len(b))
	if err = syscall.RegQueryValueEx(h, n, nil, &typ, &b[0], &size); err != nil {
		return 0, nil, err
	}
	return typ, b[:size], nil
}

func readRegString(root syscall.Handle, path, name string) string {
	typ, b, err := readReg(root, path, name)
	if err != nil || typ != syscall.REG_SZ && typ != syscall.REG_EXPAND_SZ {
		return ""
	}
	u := make([]uint16, len(b)/2)
	for i := range u {
		u[i] = uint16(b[2*i]) | uint16(b[2*i+1])<<8
	}
	return syscall.UTF16ToString(u)
}

func writeRegString(name, value string) error {
	h, err := openKey(syscall.HKEY_CURRENT_USER, inetKey, syscall.KEY_SET_VALUE)
	if err != nil {
		return err
	}
	defer syscall.RegCloseKey(h)
	n, _ := syscall.UTF16PtrFromString(name)
	var r uintptr
	if value == "" {
		r, _, _ = regDel.Call(uintptr(h), uintptr(unsafe.Pointer(n)))
		if syscall.Errno(r) == syscall.ERROR_FILE_NOT_FOUND {
			r = 0
		}
	} else {
		v, err := syscall.UTF16FromString(value)
		if err != nil {
			return err
		}
		r, _, _ = regSet.Call(uintptr(h), uintptr(unsafe.Pointer(n)), 0, syscall.REG_SZ, uintptr(unsafe.Pointer(&v[0])), uintptr(len(v)*2))
	}
	if r != 0 {
		return syscall.Errno(r)
	}
	netOpt.Call(0, 39, 0, 0) // settings changed
	netOpt.Call(0, 37, 0, 0) // refresh
	return nil
}

type saved struct{ Ours string }

// setProxy tells browsers to ask Ozvia's list which sites to send through it.
func setProxy(dir, pac string) error {
	cur := readRegString(syscall.HKEY_CURRENT_USER, inetKey, "AutoConfigURL")
	var s saved
	if b, err := os.ReadFile(filepath.Join(dir, "proxy.json")); err == nil {
		json.Unmarshal(b, &s)
	}
	if cur != "" && cur != s.Ours {
		return errors.New("another program already set a proxy script in Windows")
	}
	if t, b, err := readReg(syscall.HKEY_CURRENT_USER, inetKey, "ProxyEnable"); err == nil && t == syscall.REG_DWORD && len(b) > 0 && b[0] != 0 {
		return errors.New("another program already set a proxy in Windows")
	}
	// Written first, so a crash in between can still be undone.
	b, _ := json.Marshal(saved{pac})
	if err := os.WriteFile(filepath.Join(dir, "proxy.json"), b, 0o600); err != nil {
		return err
	}
	return writeRegString("AutoConfigURL", pac)
}

// restoreProxy removes only the value Ozvia wrote itself.
func restoreProxy(dir string) {
	f := filepath.Join(dir, "proxy.json")
	b, err := os.ReadFile(f)
	var s saved
	if err != nil || json.Unmarshal(b, &s) != nil || s.Ours == "" {
		return
	}
	if readRegString(syscall.HKEY_CURRENT_USER, inetKey, "AutoConfigURL") == s.Ours {
		if writeRegString("AutoConfigURL", "") != nil {
			return // keep the note and try again next time
		}
	}
	os.Remove(f)
}

func studioRunning() bool {
	h, err := syscall.CreateToolhelp32Snapshot(syscall.TH32CS_SNAPPROCESS, 0)
	if err != nil {
		return false
	}
	defer syscall.CloseHandle(h)
	var e syscall.ProcessEntry32
	e.Size = uint32(unsafe.Sizeof(e))
	for err = syscall.Process32First(h, &e); err == nil; err = syscall.Process32Next(h, &e) {
		if strings.EqualFold(syscall.UTF16ToString(e.ExeFile[:]), "RobloxStudioBeta.exe") {
			return true
		}
	}
	return false
}

func findStudio() string {
	best, when := "", time.Time{}
	for _, base := range []string{os.Getenv("LOCALAPPDATA"), os.Getenv("ProgramFiles(x86)"), os.Getenv("ProgramFiles")} {
		if base == "" {
			continue
		}
		m, _ := filepath.Glob(filepath.Join(base, "Roblox", "Versions", "*", "RobloxStudioBeta.exe"))
		for _, p := range m {
			if i, err := os.Stat(p); err == nil && i.ModTime().After(when) {
				best, when = p, i.ModTime()
			}
		}
	}
	return best
}

func launchStudio(env, args []string) error {
	p := findStudio()
	if p == "" {
		return errors.New("Roblox Studio isn't installed. Get it from create.roblox.com; the page opens while Ozvia is on.")
	}
	c := exec.Command(p, args...)
	c.Env, c.Dir = env, filepath.Dir(p)
	if err := c.Start(); err != nil {
		return errors.New("Studio did not start: " + err.Error())
	}
	return c.Process.Release()
}

// vpnName returns the VPN that is on, because then a test says nothing about the provider.
func vpnName() string {
	all, err := net.Interfaces()
	if err != nil {
		return ""
	}
	for _, i := range all {
		if i.Flags&net.FlagUp == 0 || i.Flags&net.FlagLoopback != 0 {
			continue
		}
		n := strings.ToLower(i.Name)
		for k, v := range map[string]string{"proton": "Proton VPN", "nordlynx": "NordVPN", "warp": "Cloudflare WARP", "mullvad": "Mullvad", "windscribe": "Windscribe", "surfshark": "Surfshark", "expressvpn": "ExpressVPN", "openvpn": "OpenVPN", "wireguard": "WireGuard"} {
			if strings.Contains(n, k) {
				return v
			}
		}
	}
	return ""
}

func openWindow(url, profile string) {
	edge := readRegString(syscall.HKEY_LOCAL_MACHINE, `SOFTWARE\Microsoft\Windows\CurrentVersion\App Paths\msedge.exe`, "")
	if edge == "" {
		for _, base := range []string{os.Getenv("ProgramFiles(x86)"), os.Getenv("ProgramFiles")} {
			if p := filepath.Join(base, "Microsoft", "Edge", "Application", "msedge.exe"); base != "" {
				if _, err := os.Stat(p); err == nil {
					edge = p
				}
			}
		}
	}
	if edge != "" {
		c := exec.Command(edge, "--app="+url, "--user-data-dir="+profile, "--window-size=460,800", "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-sync", "--disable-background-mode", "--disable-features=Translate,msEdgeTranslate")
		if c.Start() == nil {
			c.Process.Release()
			return
		}
	}
	c := exec.Command("rundll32.exe", "url.dll,FileProtocolHandler", url)
	if err := c.Start(); err != nil {
		alert("Open this address in a browser: " + url)
	}
}
