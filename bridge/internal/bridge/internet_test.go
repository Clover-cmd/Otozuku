package bridge

import (
	"context"
	"net"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestClassifyInternet(t *testing.T) {
	if classifyInternet(0, 0, false) != "offline" {
		t.Fatal("unreachable must be offline")
	}
	if classifyInternet(300, 50, true) != "slow" {
		t.Fatal("high ping must be slow")
	}
	if classifyInternet(20, 1, true) != "slow" {
		t.Fatal("download under 2 Mbps must be slow")
	}
	if classifyInternet(20, 50, true) != "online" {
		t.Fatal("good ping/download must be online")
	}
	if classifyInternet(20, 0, true) != "online" {
		t.Fatal("unmeasured download must not force slow")
	}
}

func TestProbeInternetLocal(t *testing.T) {
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer listener.Close()
	go func() {
		for {
			conn, err := listener.Accept()
			if err != nil {
				return
			}
			_ = conn.Close()
		}
	}()
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(strings.Repeat("x", 50000)))
	}))
	defer server.Close()

	oldPing, oldDown, oldUp := internetPingTargets, internetDownloadURL, internetUploadURL
	defer func() {
		internetPingTargets, internetDownloadURL, internetUploadURL = oldPing, oldDown, oldUp
	}()
	internetPingTargets = []string{listener.Addr().String()}
	internetDownloadURL = server.URL
	internetUploadURL = server.URL

	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	result := probeInternet(ctx, true)
	if result.Status == "offline" || result.PingMs <= 0 {
		t.Fatalf("local probe should be reachable: %+v", result)
	}
	if result.DownloadMbps <= 0 || result.UploadMbps <= 0 {
		t.Fatalf("local speed probe should measure: %+v", result)
	}
	if result.CheckedAt == "" || result.Method == "" {
		t.Fatalf("probe must carry timestamp and method: %+v", result)
	}
}

func TestInternetHistoryRoundTrip(t *testing.T) {
	app := &App{configDir: t.TempDir()}
	history := []InternetProbe{{At: "2026-12-31T07:00:00+07:00", Status: "online", PingMs: 12}}
	app.saveInternetHistory(history)
	loaded := &App{configDir: app.configDir}
	loaded.loadInternetHistory()
	if len(loaded.internetHistory) != 1 || loaded.internetHistory[0].Status != "online" {
		t.Fatalf("history round trip failed: %+v", loaded.internetHistory)
	}
	if snap := loaded.internetSnapshot(); snap.Status != "unknown" {
		t.Fatalf("unmeasured snapshot must be unknown, got %s", snap.Status)
	}
}
