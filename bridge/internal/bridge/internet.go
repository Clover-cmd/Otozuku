package bridge

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"time"
)

// Pantau internet warnet dari PC kasir.
// Pengukuran jujur: ping = waktu sambung TCP ke resolver publik (bukan ICMP),
// download/upload = transfer HTTP kecil ke endpoint speed test publik.
// Bila endpoint tidak terjangkau, nilai dibiarkan 0 dan status menjelaskan,
// tidak ada angka karangan.

type InternetStatus struct {
	Status        string          `json:"status"` // online, slow, offline, unknown
	PingMs        float64         `json:"pingMs,omitempty"`
	JitterMs      float64         `json:"jitterMs,omitempty"`
	DNSOk         bool            `json:"dnsOk"`
	DownloadMbps  float64         `json:"downloadMbps,omitempty"`
	UploadMbps    float64         `json:"uploadMbps,omitempty"`
	CheckedAt     string          `json:"checkedAt,omitempty"`
	Detail        string          `json:"detail,omitempty"`
	History       []InternetProbe `json:"history,omitempty"`
	Method        string          `json:"method,omitempty"`
}

type InternetProbe struct {
	At           string  `json:"at"`
	Status       string  `json:"status"`
	PingMs       float64 `json:"pingMs,omitempty"`
	DownloadMbps float64 `json:"downloadMbps,omitempty"`
	UploadMbps   float64 `json:"uploadMbps,omitempty"`
}

var (
	internetPingTargets = []string{"1.1.1.1:443", "8.8.8.8:53", "9.9.9.9:53"}
	internetDownloadURL = "https://speed.cloudflare.com/__down?bytes=200000"
	internetUploadURL   = "https://speed.cloudflare.com/__up"
	internetDNSHost     = "one.one.one.one"
)

const internetHistoryMax = 50

func classifyInternet(pingMs, downloadMbps float64, reachable bool) string {
	if !reachable {
		return "offline"
	}
	if pingMs > 250 || (downloadMbps > 0 && downloadMbps < 2) {
		return "slow"
	}
	return "online"
}

func probePing(ctx context.Context) (float64, float64, bool) {
	var samples []float64
	dialer := net.Dialer{Timeout: 3 * time.Second}
	for _, target := range internetPingTargets {
		start := time.Now()
		conn, err := dialer.DialContext(ctx, "tcp", target)
		if err != nil {
			continue
		}
		_ = conn.Close()
		samples = append(samples, float64(time.Since(start).Microseconds())/1000.0)
	}
	if len(samples) == 0 {
		return 0, 0, false
	}
	sort.Float64s(samples)
	median := samples[len(samples)/2]
	jitter := samples[len(samples)-1] - samples[0]
	return median, jitter, true
}

func probeDownload(ctx context.Context) float64 {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, internetDownloadURL, nil)
	if err != nil {
		return 0
	}
	client := &http.Client{Timeout: 15 * time.Second}
	start := time.Now()
	resp, err := client.Do(req)
	if err != nil {
		return 0
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return 0
	}
	n, err := io.Copy(io.Discard, io.LimitReader(resp.Body, 2_000_000))
	elapsed := time.Since(start).Seconds()
	if err != nil || n == 0 || elapsed <= 0 {
		return 0
	}
	return float64(n) * 8 / elapsed / 1_000_000
}

func probeUpload(ctx context.Context) float64 {
	payload := bytes.Repeat([]byte("otozuku"), 15000) // ~100 KB
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, internetUploadURL,
		bytes.NewReader(payload))
	if err != nil {
		return 0
	}
	req.Header.Set("Content-Type", "application/octet-stream")
	client := &http.Client{Timeout: 15 * time.Second}
	start := time.Now()
	resp, err := client.Do(req)
	if err != nil {
		return 0
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 65536))
	elapsed := time.Since(start).Seconds()
	if resp.StatusCode >= 400 || elapsed <= 0 {
		return 0
	}
	return float64(len(payload)) * 8 / elapsed / 1_000_000
}

func probeInternet(ctx context.Context, withSpeed bool) InternetStatus {
	ping, jitter, reachable := probePing(ctx)
	_, dnsErr := net.DefaultResolver.LookupHost(ctx, internetDNSHost)
	status := InternetStatus{
		PingMs:    ping,
		JitterMs:  jitter,
		DNSOk:     dnsErr == nil,
		CheckedAt: time.Now().Format(time.RFC3339),
		Method:    "Ping TCP ke resolver publik; unduh/unggah HTTP kecil (Cloudflare). Hasil perkiraan, bukan jaminan kecepatan paket ISP.",
	}
	if reachable && withSpeed {
		status.DownloadMbps = probeDownload(ctx)
		status.UploadMbps = probeUpload(ctx)
	}
	status.Status = classifyInternet(ping, status.DownloadMbps, reachable)
	switch status.Status {
	case "offline":
		status.Detail = "PC kasir tidak menjangkau internet (semua target ping gagal)."
	case "slow":
		status.Detail = "Internet terhubung tetapi lemot (ping tinggi atau unduh di bawah 2 Mbps)."
	default:
		status.Detail = "Internet PC kasir terhubung."
	}
	if reachable && !status.DNSOk {
		status.Detail += " DNS bermasalah."
	}
	return status
}

func (a *App) internetLoop() {
	// Probe ringan tiap menit, speed test tiap 10 menit agar tidak boros kuota.
	tick := 0
	for {
		ctx, cancel := context.WithTimeout(context.Background(), 40*time.Second)
		result := probeInternet(ctx, tick%10 == 0)
		cancel()
		a.mu.Lock()
		prev := a.internet.Status
		a.internet = result
		a.internetHistory = append(a.internetHistory, InternetProbe{
			At: result.CheckedAt, Status: result.Status, PingMs: result.PingMs,
			DownloadMbps: result.DownloadMbps, UploadMbps: result.UploadMbps,
		})
		if len(a.internetHistory) > internetHistoryMax {
			a.internetHistory = a.internetHistory[len(a.internetHistory)-internetHistoryMax:]
		}
		history := append([]InternetProbe(nil), a.internetHistory...)
		a.mu.Unlock()
		a.saveInternetHistory(history)
		if prev != "" && prev != result.Status {
			a.logf("Status internet berubah: %s -> %s", prev, result.Status)
		}
		tick++
		time.Sleep(time.Minute)
	}
}

func (a *App) internetSnapshot() InternetStatus {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.internet.CheckedAt == "" {
		return InternetStatus{
			Status: "unknown",
			Detail: "Belum diukur. Bridge mengukur otomatis tiap menit dari PC kasir.",
			Method: "Ping TCP ke resolver publik; unduh/unggah HTTP kecil (Cloudflare).",
		}
	}
	out := a.internet
	out.History = append([]InternetProbe(nil), a.internetHistory...)
	return out
}

func (a *App) internetHistoryPath() string {
	return filepath.Join(a.configDir, "internet-history.json")
}

func (a *App) loadInternetHistory() {
	data, err := os.ReadFile(a.internetHistoryPath())
	if err != nil {
		return
	}
	var history []InternetProbe
	if json.Unmarshal(data, &history) == nil {
		if len(history) > internetHistoryMax {
			history = history[len(history)-internetHistoryMax:]
		}
		a.internetHistory = history
	}
}

func (a *App) saveInternetHistory(history []InternetProbe) {
	data, err := json.Marshal(history)
	if err != nil {
		return
	}
	_ = os.WriteFile(a.internetHistoryPath(), data, 0o600)
}
