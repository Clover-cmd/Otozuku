package bridge

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"
)

// Cloud relay (Supabase RPC): bridge is outbound-only over HTTPS. It publishes
// the read-only snapshot with a per-bridge secret; phones fetch with their
// per-device token. SQL credentials and customer data never leave the counter
// PC beyond the same snapshot already served on LAN.
type relayClient struct {
	baseURL string
	anonKey string
	http    *http.Client
}

func newRelayClient(baseURL, anonKey string) *relayClient {
	return &relayClient{
		baseURL: strings.TrimRight(strings.TrimSpace(baseURL), "/"),
		anonKey: strings.TrimSpace(anonKey),
		http:    &http.Client{Timeout: 8 * time.Second},
	}
}

func (c *relayClient) rpc(ctx context.Context, fn string, payload any) (json.RawMessage, error) {
	if c.baseURL == "" || c.anonKey == "" {
		return nil, fmt.Errorf("relay belum dikonfigurasi")
	}
	body, _ := json.Marshal(payload)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.baseURL+"/rest/v1/rpc/"+fn, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("apikey", c.anonKey)
	req.Header.Set("Authorization", "Bearer "+c.anonKey)
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	data, _ := io.ReadAll(io.LimitReader(resp.Body, 1<<20))
	if resp.StatusCode < 200 || resp.StatusCode > 299 {
		return nil, fmt.Errorf("relay HTTP %d: %s", resp.StatusCode, strings.TrimSpace(string(data)))
	}
	return data, nil
}

func (a *App) relaySecret() string {
	if a.config.RelaySecretEnc == "" {
		return ""
	}
	plain, err := decryptSecret(a.config.RelaySecretEnc)
	if err != nil {
		return ""
	}
	return plain
}

func (a *App) ensureRelaySecret() string {
	if secret := a.relaySecret(); secret != "" {
		return secret
	}
	secret := randomHex(32)
	enc, err := encryptSecret(secret)
	if err != nil {
		return ""
	}
	a.mu.Lock()
	a.config.RelaySecretEnc = enc
	_ = a.saveConfigLocked()
	a.mu.Unlock()
	return secret
}

func (a *App) relayConfigured() bool {
	return strings.TrimSpace(a.config.RelayURL) != "" && strings.TrimSpace(a.config.RelayAnonKey) != ""
}

func (a *App) relayPublish(ctx context.Context) error {
	if !a.relayConfigured() {
		return fmt.Errorf("relay belum dikonfigurasi")
	}
	secret := a.ensureRelaySecret()
	if secret == "" {
		return fmt.Errorf("secret relay tidak dapat dibuat")
	}
	snap := a.snapshot(ctx)
	_, err := newRelayClient(a.config.RelayURL, a.config.RelayAnonKey).rpc(ctx, "warnetku_relay_publish", map[string]any{
		"p_bridge_id": a.config.BridgeID,
		"p_secret":    secret,
		"p_snapshot":  snap,
	})
	a.mu.Lock()
	if err != nil {
		a.relayStatus = "Relay gagal: " + err.Error()
	} else {
		a.relayStatus = "Relay aktif, snapshot terkirim " + time.Now().Format("15:04:05")
	}
	a.mu.Unlock()
	return err
}

func (a *App) relayRegisterDevice(ctx context.Context, tokenHash string) {
	if !a.relayConfigured() {
		return
	}
	secret := a.ensureRelaySecret()
	_, err := newRelayClient(a.config.RelayURL, a.config.RelayAnonKey).rpc(ctx, "warnetku_relay_register_device", map[string]any{
		"p_bridge_id":  a.config.BridgeID,
		"p_secret":     secret,
		"p_token_hash": tokenHash,
	})
	if err != nil {
		a.logf("Registrasi device ke relay gagal: %v", err)
	}
}

func (a *App) relayRevokeDevices(ctx context.Context) {
	if !a.relayConfigured() {
		return
	}
	secret := a.relaySecret()
	_, err := newRelayClient(a.config.RelayURL, a.config.RelayAnonKey).rpc(ctx, "warnetku_relay_revoke_devices", map[string]any{
		"p_bridge_id": a.config.BridgeID,
		"p_secret":    secret,
	})
	if err != nil {
		a.logf("Cabut device relay gagal: %v", err)
	}
}

func (a *App) relayLoop() {
	ticker := time.NewTicker(5 * time.Second)
	defer ticker.Stop()
	for range ticker.C {
		a.mu.Lock()
		running := a.running
		a.mu.Unlock()
		if running && a.relayConfigured() {
			_ = a.relayPublish(context.Background())
		}
	}
}
