package main

// Account jobs: -create opens an instant anonymous account (no email, no
// password — only a recovery phrase), -restore signs back in with a phrase.
// Both write the account's network token to the -account file. The app runs
// -create only after the user accepted URnetwork's terms on screen.

import (
	"bufio"
	"encoding/json"
	"fmt"
	gojwt "github.com/golang-jwt/jwt/v5"
	"os"
	"strings"
	"time"

	"github.com/urnetwork/sdk/v2026"
)

// tokenClaims is what we read out of the network token, for the expiry
// bookkeeping: the token is renewed at half life, like the SDK's own clients.
type tokenClaims struct {
	network string
	name    string
	issued  time.Time
	expires time.Time
}

func claimsOf(token string) tokenClaims {
	m := gojwt.MapClaims{}
	if _, _, err := gojwt.NewParser().ParseUnverified(token, m); err != nil {
		return tokenClaims{}
	}
	c := tokenClaims{}
	if v, ok := m["network_id"].(string); ok {
		c.network = v
	}
	if v, ok := m["network_name"].(string); ok {
		c.name = v
	}
	if e, err := m.GetExpirationTime(); err == nil && e != nil {
		c.expires = e.Time
	}
	if i, err := m.GetIssuedAt(); err == nil && i != nil {
		c.issued = i.Time
	}
	return c
}

func writeAccount(path string, byJwt string) error {
	if claims := claimsOf(byJwt); claims.network == "" {
		return fmt.Errorf("the token carries no network id")
	}
	return os.WriteFile(path, []byte(byJwt), 0o600)
}

// createAccount opens the instant account. Terms:true is the recorded
// acceptance; the app must have shown and gotten consent first.
func createAccount(state string, account string) {
	api := openSpace(state).GetApi()
	r := newSyncWait[*sdk.NetworkCreateResult]()
	api.NetworkCreate(&sdk.NetworkCreateArgs{Terms: true}, r)
	res, err := r.wait(90 * time.Second)
	if err != nil {
		bail(exitGeneric, "%v", err)
	}
	if res == nil {
		bail(exitGeneric, "empty answer")
	}
	if res.Error != nil {
		bail(exitGeneric, "%s", res.Error.Message)
	}
	if res.VerificationRequired != nil {
		bail(exitGeneric, "the server asked for a verification this account type cannot give")
	}
	if res.Network == nil || res.Network.ByJwt == "" {
		bail(exitGeneric, "no account in the answer")
	}
	seed := res.Seedphrase
	if seed == "" {
		// The phrase is the only way back to this account; generate one if
		// the create answer did not carry it.
		api.SetByJwt(res.Network.ByJwt)
		g := newSyncWait[*sdk.GenerateSeedphraseResult]()
		api.GenerateSeedphrase(&sdk.GenerateSeedphraseArgs{}, g)
		if gr, err := g.wait(60 * time.Second); err == nil && gr != nil {
			seed = gr.Seedphrase
		}
	}
	if err := writeAccount(account, res.Network.ByJwt); err != nil {
		bail(exitGeneric, "%v", err)
	}
	line("account %s", res.Network.NetworkName)
	if seed != "" {
		line("seed %s", seed)
	}
}

// restoreAccount signs in with a recovery phrase from a previous install.
func restoreAccount(state string, account string, phrase string) {
	if phrase == "" {
		bail(exitGeneric, "empty recovery phrase")
	}
	api := openSpace(state).GetApi()
	r := newSyncWait[*sdk.AuthLoginResult]()
	api.AuthLogin(&sdk.AuthLoginArgs{Seedphrase: phrase}, r)
	res, err := r.wait(90 * time.Second)
	if err != nil {
		bail(exitGeneric, "%v", err)
	}
	if res == nil {
		bail(exitGeneric, "empty answer")
	}
	if res.Error != nil {
		bail(exitRefused, "%s", res.Error.Message)
	}
	if res.Network == nil || res.Network.ByJwt == "" {
		bail(exitGeneric, "no account in the answer")
	}
	if err := writeAccount(account, res.Network.ByJwt); err != nil {
		bail(exitGeneric, "%v", err)
	}
	line("account %s", claimsOf(res.Network.ByJwt).name)
}

// tokenExpired tells whether the stored token is past the middle of its life,
// the point where the SDK's own clients renew it.
func tokenExpired(token string) bool {
	c := claimsOf(token)
	if c.issued.IsZero() || !c.issued.Before(c.expires) {
		return false
	}
	return time.Now().After(c.issued.Add(c.expires.Sub(c.issued) / 2))
}

func readStdinLine() string {
	s, _ := bufio.NewReader(os.Stdin).ReadString('\n')
	return strings.TrimSpace(s)
}

// marshalQuiet is event()'s encoder; errors are swallowed on purpose — a
// malformed event must never stop the device.
func marshalQuiet(v any) ([]byte, error) { return json.Marshal(v) }
