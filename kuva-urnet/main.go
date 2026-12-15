// kuva-urnet-core: KUVAVpn's own core around URnetwork's Go SDK
// (github.com/urnetwork/sdk, MPL-2.0). Built as a standalone Android binary
// and run by the app as a child process, so a Go panic ends this process,
// never the app, and it cannot clash with the gomobile Xray AAR.
//
// One binary, three jobs, chosen by flags:
//
//	-create   open an instant anonymous account (terms accepted in-app first),
//	          write the account token, print the recovery phrase, exit
//	-restore  sign in with an existing recovery phrase, write the token, exit
//	-run      start a device and serve traffic (the VPN job)
//
// Every job takes -state (this job's private folder) and -account (the shared
// account token file). The app talks to this process only through lines that
// start with "[ur] ": "account ...", "seed ...", "ev {json}", "error ...".
package main

import (
	"encoding/json"
	"flag"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/urnetwork/sdk/v2026"
)

const appVersion = "kuva-android"

var outMu sync.Mutex

// line prints one contract line; a single write per line keeps it intact
// next to the SDK's own stderr chatter on the shared pipe.
func line(format string, a ...any) {
	outMu.Lock()
	os.Stdout.WriteString("[ur] " + fmt.Sprintf(format, a...) + "\n")
	outMu.Unlock()
}

// event prints one JSON event the app parses: "[ur] ev {"t": kind, ...}".
func event(kind string, fields map[string]any) {
	if fields == nil {
		fields = map[string]any{}
	}
	fields["t"] = kind
	b, err := json.Marshal(fields)
	if err != nil {
		return
	}
	line("ev %s", b)
}

func bail(code int, format string, a ...any) {
	line("error "+format, a...)
	os.Exit(code)
}

// Exit codes the app distinguishes.
const (
	exitGeneric   = 1
	exitNoAccount = 2
	exitRefused   = 3
	exitSignedOut = 4
)

// spaceTuning carries the official apps' space settings: without
// NetExposeServerIps/HostNames the provider transport never dials the
// platform directly and no provider window opens (documented in the SDK).
type spaceTuning struct{}

func (spaceTuning) Update(v *sdk.NetworkSpaceValues) {
	v.MigrationHostName = "bringyour.com"
	v.NetExposeServerIps = true
	v.NetExposeServerHostNames = true
	v.LinkHostName = "ur.io"
}

func openSpace(state string) *sdk.NetworkSpace {
	mgr := sdk.NewNetworkSpaceManager(filepath.Join(state, "spaces"))
	return mgr.UpdateNetworkSpace(sdk.NewNetworkSpaceKey("ur.network", "main"), spaceTuning{})
}

func main() {
	state := flag.String("state", "", "this job's private folder")
	account := flag.String("account", "", "shared account token file")
	create := flag.Bool("create", false, "open an instant anonymous account")
	restore := flag.Bool("restore", false, "sign in with a recovery phrase from stdin")
	runJob := flag.Bool("run", false, "start a device and serve traffic")
	locations := flag.Bool("locations", false, "print the provider countries as JSON (patch 377)")
	socks := flag.String("socks", "", "SOCKS5 listen address (host:port)")
	tunSock := flag.String("tun-sock", "", "unix socket path to receive the VPN's TUN descriptor (patch 391)")
	location := flag.String("location", "", "connect location JSON; empty = best available")
	desc := flag.String("desc", "KUVAVpn", "device name shown in the account")
	blocker := flag.Bool("blocker", false, "enable URnetwork's ad/tracker blocker")
	country := flag.String("country", "", "mobile network country code, when on data")
	flag.Parse()

	if *state == "" || *account == "" {
		bail(exitGeneric, "-state and -account are required")
	}
	if err := os.MkdirAll(*state, 0o700); err != nil {
		bail(exitGeneric, "state folder: %v", err)
	}
	sdk.SetLogDir(filepath.Join(*state, "logs"))
	sdk.SetNetworkCountryCode(strings.ToLower(strings.TrimSpace(*country)))

	switch {
	case *create:
		createAccount(*state, *account)
	case *restore:
		restoreAccount(*state, *account, readStdinLine())
	case *runJob:
		runDevice(runOptions{
			state:    *state,
			account:  *account,
			socks:    *socks,
			tunSock:  *tunSock,
			location: *location,
			desc:     *desc,
			blocker:  *blocker,
		})
	case *locations:
		listCountries(*state, *account)
	default:
		bail(exitGeneric, "pick one job: -create, -restore or -run")
	}
}

// syncWait turns the SDK's callback-style API calls into blocking ones.
type syncWait[T any] struct {
	done chan struct{}
	val  T
	err  error
	once sync.Once
}

func newSyncWait[T any]() *syncWait[T] { return &syncWait[T]{done: make(chan struct{})} }

func (w *syncWait[T]) Result(v T, err error) {
	w.once.Do(func() {
		w.val, w.err = v, err
		close(w.done)
	})
}

func (w *syncWait[T]) wait(timeout time.Duration) (T, error) {
	select {
	case <-w.done:
		return w.val, w.err
	case <-time.After(timeout):
		var zero T
		return zero, fmt.Errorf("no answer from URnetwork within %s", timeout)
	}
}
