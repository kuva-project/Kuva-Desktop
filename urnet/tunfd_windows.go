package main

// Windows stub of the Android fd-passing TUN path (patch 391). On the
// desktop xray owns the adapter and the core serves plain SOCKS, so the
// unix-socket hand-off never runs here; the stub only satisfies the build
// (the real implementation lives in tunfd.go behind the linux tag).

import (
	"errors"

	"github.com/urnetwork/sdk/v2026"
)

func serveTun(device *sdk.DeviceLocal, sockPath string) error {
	return errors.New("tun hand-off is android-only; desktop serves SOCKS instead")
}
