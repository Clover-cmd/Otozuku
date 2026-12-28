package bridge

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
)

// Fake Supabase RPC relay with the same secret/token-hash semantics as
// docs/supabase/warnetku-relay.sql.
func TestRelayEndToEndPublishFetchRevoke(t *testing.T) {
	var mu sync.Mutex
	secretHash := ""
	devices := map[string]bool{}
	var snapshot json.RawMessage
	mux := http.NewServeMux()
	handle := func(fn string, check func(map[string]any) (any, bool)) {
		mux.HandleFunc("/rest/v1/rpc/"+fn, func(w http.ResponseWriter, r *http.Request) {
			if r.Header.Get("apikey") != "anon-test" {
				http.Error(w, "apikey ditolak", http.StatusUnauthorized)
				return
			}
			var body map[string]any
			_ = json.NewDecoder(r.Body).Decode(&body)
			mu.Lock()
			defer mu.Unlock()
			out, ok := check(body)
			if !ok {
				http.Error(w, `{"message":"ditolak"}`, http.StatusBadRequest)
				return
			}
			_ = json.NewEncoder(w).Encode(out)
		})
	}
	handle("warnetku_relay_publish", func(b map[string]any) (any, bool) {
		h := hashToken(b["p_secret"].(string))
		if secretHash != "" && secretHash != h {
			return nil, false
		}
		secretHash = h
		raw, _ := json.Marshal(b["p_snapshot"])
		snapshot = raw
		return nil, true
	})
	handle("warnetku_relay_register_device", func(b map[string]any) (any, bool) {
		if hashToken(b["p_secret"].(string)) != secretHash {
			return nil, false
		}
		devices[b["p_token_hash"].(string)] = true
		return nil, true
	})
	handle("warnetku_relay_revoke_devices", func(b map[string]any) (any, bool) {
		if hashToken(b["p_secret"].(string)) != secretHash {
			return nil, false
		}
		devices = map[string]bool{}
		return nil, true
	})
	handle("warnetku_relay_fetch", func(b map[string]any) (any, bool) {
		if !devices[hashToken(b["p_token"].(string))] {
			return nil, false
		}
		return map[string]any{"snapshot": json.RawMessage(snapshot)}, true
	})
	server := httptest.NewServer(mux)
	defer server.Close()

	app, err := New(Options{Port: 18768, ConfigDir: t.TempDir(), Simulate: true})
	if err != nil {
		t.Fatal(err)
	}
	app.config.RelayURL = server.URL
	app.config.RelayAnonKey = "anon-test"
	app.startLocked(true)
	if err := app.relayPublish(context.Background()); err != nil {
		t.Fatalf("publish relay gagal: %v", err)
	}
	deviceToken := "device-token-rahasia"
	app.relayRegisterDevice(context.Background(), hashToken(deviceToken))

	client := newRelayClient(server.URL, "anon-test")
	fetch := func(token string) error {
		_, err := client.rpc(context.Background(), "warnetku_relay_fetch", map[string]any{
			"p_bridge_id": app.config.BridgeID, "p_token": token,
		})
		return err
	}
	if err := fetch(deviceToken); err != nil {
		t.Fatalf("fetch token benar gagal: %v", err)
	}
	if err := fetch("token-salah"); err == nil {
		t.Fatal("token salah harus ditolak relay")
	}
	// Wrong bridge secret cannot overwrite the snapshot.
	bad := newRelayClient(server.URL, "anon-test")
	if _, err := bad.rpc(context.Background(), "warnetku_relay_publish", map[string]any{
		"p_bridge_id": app.config.BridgeID, "p_secret": "bukan-secret", "p_snapshot": map[string]any{},
	}); err == nil {
		t.Fatal("secret bridge salah harus ditolak")
	}
	app.relayRevokeDevices(context.Background())
	if err := fetch(deviceToken); err == nil || !strings.Contains(err.Error(), "400") {
		t.Fatalf("revoke harus mencabut akses device: %v", err)
	}
}
