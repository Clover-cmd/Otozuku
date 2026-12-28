package bridge

import (
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"testing"
	"time"
)

func TestRankCandidatesKeepsWarnetStaticLANAndDemotesVirtual(t *testing.T) {
	addrs := []interfaceAddress{
		{Name: "VMware Virtual Ethernet", IP: net.ParseIP("192.168.99.1"), Up: true},
		{Name: "Ethernet", IP: net.ParseIP("22.22.22.252"), Up: true},
		{Name: "Wi-Fi", IP: net.ParseIP("192.168.1.10"), Up: true},
		{Name: "Ethernet 2", IP: net.ParseIP("169.254.1.2"), Up: true},
	}
	got := rankCandidates(addrs, "22.22.22.252")
	if got[0].IP != "22.22.22.252" {
		t.Fatalf("default-route warnet LAN harus pertama: %+v", got)
	}
	found := map[string]bool{}
	for _, c := range got {
		found[c.IP] = true
	}
	if !found["192.168.1.10"] || found["169.254.1.2"] {
		t.Fatalf("kandidat salah: %+v", got)
	}
	if got[len(got)-1].IP != "192.168.99.1" {
		t.Fatalf("adapter virtual harus terakhir: %+v", got)
	}
}

func TestNonPrivateWarnetSubnetAccepted(t *testing.T) {
	addrs := []interfaceAddress{{Name: "Ethernet", IP: net.ParseIP("22.22.22.252"), Mask: net.CIDRMask(24, 32), Up: true}}
	if !ipInLocalSubnet(net.ParseIP("22.22.22.10"), addrs) {
		t.Fatal("HP 22.22.22.10 harus diterima sebagai LAN yang sama")
	}
	if ipInLocalSubnet(net.ParseIP("22.22.23.10"), addrs) {
		t.Fatal("subnet lain tidak boleh diterima lewat jalur ini")
	}
}

func TestSQLTargetsFromRegistryFixtures(t *testing.T) {
	enabled := true
	disabled := false
	instances := []SQLInstanceInfo{
		{Name: "SQLEXPRESS", ServiceName: "MSSQL$SQLEXPRESS", ServiceState: "running", TCPEnabled: &enabled, DynamicPort: 49172},
		{Name: "SMARTBILLING", ServiceName: "MSSQL$SMARTBILLING", ServiceState: "running", TCPEnabled: &enabled},
		{Name: "MSSQLSERVER", ServiceName: "MSSQLSERVER", ServiceState: "stopped", TCPEnabled: &disabled, StaticPort: 1433},
	}
	targets := sqlTargetsForInstances(instances, "COUNTER-PC")
	joined := fmt.Sprint(targets)
	for _, want := range []string{"49172", "SMARTBILLING", "COUNTER-PC", "localhost"} {
		if !strings.Contains(joined, want) {
			t.Fatalf("target %q hilang: %s", want, joined)
		}
	}
	for _, target := range targets {
		if target.Instance == "SMARTBILLING" && target.Port == 1433 {
			t.Fatalf("named instance tanpa port tidak boleh dipaksa 1433: %+v", target)
		}
	}
	if parseServiceState("STATE : 4 RUNNING") != "running" || parseServiceState("STATE : 1 STOPPED") != "stopped" {
		t.Fatal("parse state service salah")
	}
	if parsePort("49172") != 49172 || parsePort("") != 0 {
		t.Fatal("parse port registry salah")
	}
	if !strings.Contains(sqlDiagnostic(instances, true), "berhenti") {
		t.Fatal("diagnostik service berhenti hilang")
	}
}

// End-to-end acceptance simulation: QR payload (multi-host, first host
// unreachable) -> automatic pairing on the next host -> authenticated
// snapshot. This mirrors the Android client's scan-to-connect loop.
func TestScanToConnectEndToEndMultiIP(t *testing.T) {
	app, err := New(Options{Port: 18767, ConfigDir: t.TempDir(), Simulate: true})
	if err != nil {
		t.Fatal(err)
	}
	go func() { _ = app.Run() }()
	deadline := time.Now().Add(5 * time.Second)
	for {
		resp, err := http.Get("http://127.0.0.1:18767/api/health")
		if err == nil && resp.StatusCode == http.StatusOK {
			resp.Body.Close()
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("bridge tidak start")
		}
		time.Sleep(50 * time.Millisecond)
	}
	payload := app.pairingPayloadFor("192.0.2.1") // unreachable TEST-NET host first
	parsed, err := url.Parse(payload)
	if err != nil {
		t.Fatal(err)
	}
	hosts := strings.Split(parsed.Query().Get("hosts"), ",")
	code := parsed.Query().Get("code")
	if len(hosts) < 2 || hosts[0] != "192.0.2.1" || len(code) != 6 {
		t.Fatalf("payload QR multi-host salah: %s", payload)
	}
	// Replace the real candidate with loopback for the local simulation while
	// keeping the unreachable first host to prove automatic fallback.
	hosts[1] = "127.0.0.1"
	var token string
	client := &http.Client{Timeout: 1200 * time.Millisecond}
	for _, host := range hosts[:2] {
		resp, err := client.Post("http://"+host+":18767/api/pair", "application/json",
			strings.NewReader(`{"code":"`+code+`","deviceName":"HP Operator"}`))
		if err != nil {
			continue
		}
		body, _ := io.ReadAll(resp.Body)
		resp.Body.Close()
		if resp.StatusCode != http.StatusOK {
			t.Fatalf("pairing host %s gagal: %d %s", host, resp.StatusCode, body)
		}
		var out struct {
			Token string `json:"token"`
		}
		if err := json.Unmarshal(body, &out); err != nil || out.Token == "" {
			t.Fatalf("token pairing kosong: %s", body)
		}
		token = out.Token
		break
	}
	if token == "" {
		t.Fatal("pairing otomatis multi-IP gagal")
	}
	req, _ := http.NewRequest(http.MethodGet, "http://127.0.0.1:18767/api/snapshot", nil)
	req.Header.Set("Authorization", "Bearer "+token)
	resp, err := client.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != http.StatusOK || !strings.Contains(string(body), `"source":"simulation"`) {
		t.Fatalf("snapshot setelah pairing gagal: %d %s", resp.StatusCode, body)
	}
}
