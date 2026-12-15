package main

// listCountries prints the provider countries the UR network currently
// offers, as one "[ur] locs {json}" line the app parses and caches.
// The list is live from URnetwork itself — no table of ours; a country
// is offered exactly while at least one provider there is up.

import (
	"encoding/json"
	"fmt"
	"os"
	"sort"
	"strings"
	"time"

	"github.com/urnetwork/sdk/v2026"
)

type urCountry struct {
	Cc   string `json:"cc"`
	Name string `json:"name"`
	Loc  string `json:"loc"` // ConnectLocation JSON for the -run -location flag
	N    int    `json:"n"`   // provider count
}

type urCountryList struct {
	Countries []urCountry `json:"countries"`
}

func listCountries(state string, account string) {
	token, err := os.ReadFile(account)
	if err != nil || len(token) == 0 {
		bail(exitNoAccount, "no account token")
	}
	space := openSpace(state)
	api := space.GetApi()
	api.SetByJwt(string(token))
	r := newSyncWait[*sdk.FindLocationsResult]()
	api.GetProviderLocations(r)
	res, err := r.wait(60 * time.Second)
	if err != nil {
		bail(exitGeneric, "%v", err)
	}
	if res == nil || res.Locations == nil {
		bail(exitGeneric, "no locations in the answer")
	}

	type agg struct {
		name string
		loc  string
		n    int
	}
	byCc := map[string]*agg{}
	for i := 0; i < res.Locations.Len(); i++ {
		e := res.Locations.Get(i)
		if e == nil || e.CountryCode == "" || e.CountryLocationId == nil {
			continue
		}
		cc := strings.ToLower(e.CountryCode)
		a := byCc[cc]
		if a == nil {
			a = &agg{
				name: e.Country,
				loc:  fmt.Sprintf(`{"connect_location_id":{"location_id":"%s"}}`, e.CountryLocationId.IdStr),
			}
			byCc[cc] = a
		}
		a.n += e.ProviderCount
	}
	out := urCountryList{}
	for cc, a := range byCc {
		if a.name == "" {
			a.name = strings.ToUpper(cc)
		}
		out.Countries = append(out.Countries, urCountry{Cc: cc, Name: a.name, Loc: a.loc, N: a.n})
	}
	sort.Slice(out.Countries, func(i, j int) bool { return out.Countries[i].N > out.Countries[j].N })
	b, err := json.Marshal(out)
	if err != nil {
		bail(exitGeneric, "%v", err)
	}
	line("locs %s", string(b))
}
