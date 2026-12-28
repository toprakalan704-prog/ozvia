//go:build !windows

package main

// Stand-ins so the window and its rules can be tested on other systems.

import (
	"errors"
	"fmt"
	"os"
)

func alert(s string)                   { fmt.Fprintln(os.Stderr, s) }
func setProxy(_, _ string) error       { return nil }
func restoreProxy(string)              {}
func studioRunning() bool              { return false }
func launchStudio(_, _ []string) error { return errors.New("Roblox Studio isn't installed.") }
func vpnName() string                  { return os.Getenv("OZVIA_FAKE_VPN") }
func openWindow(url, _ string)         { fmt.Println(url) }
