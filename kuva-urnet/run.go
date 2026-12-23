package main

// runDevice starts a URnetwork device and serves traffic over a local SOCKS5
// server whose connections dial through the device's providers. This is the
// job the VPN engine runs while the user is connected.

import (
	"context"
	"encoding/json"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/urnetwork/sdk/v2026"
)

type runOptions struct {
	state    string
	account  string
	socks    string
	tunSock  string
	location string
	desc     string
	blocker  bool
}

// prepareState resets the space folder when the account changed, so a token
// from another account never meets the old folder's cached clients.
func prepareState(state string, token string) {
	marker := filepath.Join(state, "layout")
	want := claimsOf(token).network
	if b, err := os.ReadFile(marker); err == nil && strings.TrimSpace(string(b)) == want {
		return
	}
	os.RemoveAll(filepath.Join(state, "spaces"))
	os.WriteFile(marker, []byte(want), 0600)
}

// clientFor returns this job's own client in the account — made once, kept in
// the state folder. The network token only SIGNS the registration; the device
// needs the client token, whose claims carry client_id (the raw network token
// fails NewDeviceLocal with "byJwt does not contain claim client_id").
func clientFor(space *sdk.NetworkSpace, token string, desc string) (string, *sdk.Id) {
	localState := space.GetAsyncLocalState().GetLocalState()
	clientJwt := localState.GetByClientJwt()
	instanceId := localState.GetInstanceId()
	if clientJwt != "" && instanceId != nil {
		return clientJwt, instanceId
	}
	event("stage", map[string]any{"s": "register"})
	api := space.GetApi()
	api.SetByJwt(token)
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	res, err := api.AuthNetworkClientSyncWithContext(ctx, &sdk.AuthNetworkClientArgs{
		DeviceDescription: desc,
		DeviceSpec:        "kuva-android",
	})
	cancel()
	if err != nil {
		bail(exitSignedOut, "register: %v", err)
	}
	if res == nil {
		bail(exitGeneric, "register: empty answer")
	}
	if res.Error != nil {
		bail(exitRefused, "register: %s", res.Error.Message)
	}
	if res.ByClientJwt == "" {
		bail(exitGeneric, "register: no client in the answer")
	}
	if err := localState.SetByClientJwt(res.ByClientJwt); err != nil {
		bail(exitGeneric, "register: %v", err)
	}
	instanceId = localState.GetInstanceId()
	if instanceId == nil {
		bail(exitGeneric, "register: no instance for the new client")
	}
	event("stage", map[string]any{"s": "registered"})
	return res.ByClientJwt, instanceId
}

func runDevice(o runOptions) {
	token, err := os.ReadFile(o.account)
	if err != nil || len(token) == 0 {
		bail(exitNoAccount, "no account token; run -create first")
	}
	byJwt := string(token)

	prepareState(o.state, byJwt)
	space := openSpace(o.state)

	clientJwt, instanceId := clientFor(space, byJwt, o.desc)

	// patch 391: the process-wide budget the SDK sizes its pools and Go's
	// soft limit by — 2x the per-device target, the balance the SDK expects
	sdk.SetMemoryLimit(int64(256) * 1024 * 1024)
	settings := sdk.DefaultDeviceLocalSettings()
	// patch 390: 128MB — video streaming (YouTube/Instagram) needs deeper
	// transfer queues than the 64MB first guess; SDK default is only 20MB
	settings.MemoryTargetByteCount = sdk.ByteCount(128) * 1024 * 1024
	settings.ProvideExtenderEnabled = false
	settings.DefaultProvideExtender = false
	settings.DefaultRouteLocal = false
	settings.DefaultBlockerEnabled = o.blocker

	device, err := sdk.NewDeviceLocal(
		space,
		clientJwt,
		o.desc,
		"kuva-android",
		appVersion,
		instanceId,
		settings,
	)
	if err != nil {
		bail(exitGeneric, "device: %v", err)
	}
	defer device.Close()

	// no provider path while nothing is connected: traffic waits for the
	// providers instead of leaking on the phone's own connection
	device.SetRouteLocal(false)
	device.SetProvideMode(sdk.ProvideModeNone)
	device.SetBlockerEnabled(o.blocker)
	device.SetConnectLocation(parseLocation(o.location))
	event("stage", map[string]any{"s": "connect", "location": describeLocation(device.GetConnectLocation())})
	// patch 382: live provider dots — every connect/disconnect of a
	// provider in the window emits [ur] ev {"prov":N,"total":M}
	watchProviders(device)

	// patch 395: 1Hz traffic counters for the app's speed cards — the SDK
	// keeps cumulative remote send/receive byte counts on its own packet
	// path; the app diffs them into a per-second speed
	go func() {
		tick := time.NewTicker(time.Second)
		defer tick.Stop()
		for {
			select {
			case <-device.Ctx().Done():
				return
			case <-tick.C:
				st := device.GetStats()
				if st == nil {
					continue
				}
				event("stats", map[string]any{
					"up":   int64(st.GetNetRemoteSendByteCount()),
					"down": int64(st.GetNetRemoteReceiveByteCount()),
				})
			}
		}
	}()

	// patch 391: the TUN socket — the app hands its VPN descriptor here and
	// the packet loop rides sdk.NewIoLoop, the official apps' own path
	if o.tunSock != "" {
		if err := serveTun(device, o.tunSock); err != nil {
			bail(exitGeneric, "tun socket: %v", err)
		}
		event("tunaddr", map[string]any{
			"v4":   device.TunnelLocalAddress(),
			"v6":   device.TunnelLocalAddressIpv6(),
			"p6":   sdk.GetTunnelLocalPrefixLengthIpv6(),
			"dns4": strings.Join(stringList(device.TunnelDnsAddressesIpv4()), ","),
			"dns6": strings.Join(stringList(device.TunnelDnsAddressesIpv6()), ","),
			"mtu":  sdk.GetDefaultTunnelMtu(),
		})
	}

	if o.socks != "" {
		ln, err := net.Listen("tcp", o.socks)
		if err != nil {
			bail(exitGeneric, "socks listen: %v", err)
		}
		line("listening %s", o.socks)
		go acceptLoop(ln, device)
	}

	// keep the process alive; the app ends the job by stopping the process
	<-device.Ctx().Done()
	event("stage", map[string]any{"s": "stopped"})
}

func acceptLoop(ln net.Listener, device *sdk.DeviceLocal) {
	for {
		conn, err := ln.Accept()
		if err != nil {
			return
		}
		go handleSocks(conn, device)
	}
}

func parseLocation(arg string) *sdk.ConnectLocation {
	if arg != "" {
		loc := &sdk.ConnectLocation{}
		if err := json.Unmarshal([]byte(arg), loc); err == nil && loc.ConnectLocationId != nil {
			return loc
		}
	}
	return &sdk.ConnectLocation{ConnectLocationId: &sdk.ConnectLocationId{BestAvailable: true}}
}

func describeLocation(loc *sdk.ConnectLocation) map[string]any {
	if loc == nil || loc.ConnectLocationId == nil || loc.ConnectLocationId.BestAvailable {
		return map[string]any{"best": true}
	}
	return map[string]any{"client": fmt.Sprintf("%v", loc.ConnectLocationId.ClientId), "location": fmt.Sprintf("%v", loc.ConnectLocationId.LocationId)}
}

// stringList flattens the SDK's gomobile string list for the event JSON.
func stringList(l *sdk.StringList) []string {
	out := []string{}
	if l == nil {
		return out
	}
	for i := 0; i < l.Len(); i++ {
		out = append(out, l.Get(i))
	}
	return out
}
