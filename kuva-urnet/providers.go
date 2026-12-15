package main

// providersWatch emits live provider events for the app's dot row:
//   [ur] ev {"prov":N,"total":M}
// N = providers currently connected (routing-eligible), M = the window's
// target size (providers the device is trying to reach). Both move live —
// a provider leaving reverses its dot, per the app's four-state dots.

import (
	"github.com/urnetwork/sdk/v2026"
)

type providersWatcher struct {
	device *sdk.DeviceLocal
}

func (w *providersWatcher) ConnectedProviderLocationsChanged() {
	n := 0
	list := w.device.GetConnectedProviderLocations()
	if list != nil {
		n = list.Len()
	}
	total := n
	eval := 0
	if ws := w.device.GetWindowStatus(); ws != nil {
		if ws.TargetSize > total {
			total = ws.TargetSize
		}
		// patch 393: providers mid-quality-check — the stage line reads
		// «N در حال بررسی · M وصل» from this
		eval = ws.ProviderStateInEvaluation
	}
	event("prov", map[string]any{"prov": n, "total": total, "eval": eval})
}

func watchProviders(device *sdk.DeviceLocal) {
	w := &providersWatcher{device: device}
	device.AddConnectedProviderLocationChangeListener(w)
	// initial state, so the row is never empty during connect
	w.ConnectedProviderLocationsChanged()
}
