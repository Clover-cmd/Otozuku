package bridge

import (
	"context"
	"database/sql"
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"time"

	qrcode "github.com/skip2/go-qrcode"
)

type App struct {
	options    Options
	configDir  string
	configPath string
	config     Config

	mu                sync.Mutex
	running           bool
	simulate          bool
	pairingCode       string
	pairingExpires    time.Time
	pairAttempts      map[string][]time.Time
	logs              []string
	smartBillingFound bool
	databaseStatus    string
	schemaRecognized  bool
	diagnostic        string
	db                *sql.DB
	sqlTarget         sqlTarget
	database          string
	tables            []TableSchema
	sqlInstances      []SQLInstanceInfo
	sqlAttempts       []string
	relayStatus       string
	mapping           Mapping
	simPCs            []PCStatus
	internet          InternetStatus
	internetHistory   []InternetProbe
	server            *http.Server
	udpConn           *net.UDPConn
}

func New(options Options) (*App, error) {
	if options.Port == 0 {
		options.Port = 8765
	}
	dir := options.ConfigDir
	if dir == "" {
		var err error
		dir, err = defaultConfigDir()
		if err != nil {
			return nil, err
		}
	}
	app := &App{
		options: options, configDir: dir, simulate: options.Simulate,
		pairAttempts:   map[string][]time.Time{},
		databaseStatus: "Belum dimulai",
	}
	if err := app.loadConfig(); err != nil {
		return nil, err
	}
	return app, nil
}

func (a *App) Run() error {
	mux := http.NewServeMux()
	mux.HandleFunc("/", a.handleUI)
	mux.HandleFunc("/api/health", a.handleHealth)
	mux.HandleFunc("/api/pair", a.handlePair)
	mux.HandleFunc("/api/snapshot", a.requireDevice(a.handleSnapshot))
	mux.HandleFunc("/api/command", a.requireDevice(a.handleCommand))
	mux.HandleFunc("/api/events", a.requireDevice(a.handleEvents))
	mux.HandleFunc("/api/diagnostics", a.requireDevice(a.handleDiagnostics))
	mux.HandleFunc("/api/admin/status", a.requireLoopback(a.handleAdminStatus))
	mux.HandleFunc("/api/admin/start", a.requireLoopback(a.handleAdminStart))
	mux.HandleFunc("/api/admin/stop", a.requireLoopback(a.handleAdminStop))
	mux.HandleFunc("/api/admin/simulate", a.requireLoopback(a.handleAdminSimulate))
	mux.HandleFunc("/api/admin/credentials", a.requireLoopback(a.handleAdminCredentials))
	mux.HandleFunc("/api/admin/diagnostics", a.requireLoopback(a.handleAdminDiagnostics))
	mux.HandleFunc("/api/admin/revoke", a.requireLoopback(a.handleAdminRevoke))
	mux.HandleFunc("/api/admin/autostart", a.requireLoopback(a.handleAdminAutoStart))
	mux.HandleFunc("/api/admin/firewall", a.requireLoopback(a.handleAdminFirewall))
	mux.HandleFunc("/api/admin/qr.png", a.requireLoopback(a.handleQR))

	addr := fmt.Sprintf("0.0.0.0:%d", a.config.Port)
	listener, err := net.Listen("tcp", addr)
	if err != nil {
		return fmt.Errorf("port %d tidak dapat dipakai: %w", a.config.Port, err)
	}
	a.server = &http.Server{Handler: securityHeaders(mux), ReadHeaderTimeout: 5 * time.Second}
	a.loadInternetHistory()
	go a.internetLoop()
	go a.runUDPDiscovery()
	go a.relayLoop()
	localURL := fmt.Sprintf("http://127.0.0.1:%d/", a.config.Port)
	a.logf("WarnetKu Bridge %s siap di %s", Version, localURL)
	if a.options.OpenBrowser {
		go func() {
			time.Sleep(350 * time.Millisecond)
			openBrowser(localURL)
		}()
	}
	if a.simulate {
		a.startLocked(true)
	}
	return a.server.Serve(listener)
}

func securityHeaders(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("Cache-Control", "no-store")
		// No CORS: Android uses direct HTTP, browsers from other origins are not trusted.
		next.ServeHTTP(w, r)
	})
}

func writeJSON(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(value)
}

func (a *App) requireLoopback(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !isLoopbackRequest(r.RemoteAddr) {
			writeJSON(w, http.StatusForbidden, map[string]string{"error": "admin hanya dari PC counter"})
			return
		}
		next(w, r)
	}
}

func (a *App) requireDevice(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !isLANRequest(r.RemoteAddr) {
			writeJSON(w, http.StatusForbidden, map[string]string{"error": "hanya jaringan lokal"})
			return
		}
		token := strings.TrimSpace(strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer "))
		a.mu.Lock()
		authorized := false
		for i := range a.config.Devices {
			if tokenMatches(token, a.config.Devices[i].TokenHash) {
				authorized = true
				a.config.Devices[i].LastSeen = time.Now()
				_ = a.saveConfigLocked()
				break
			}
		}
		running := a.running
		a.mu.Unlock()
		if !authorized {
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "token ditolak"})
			return
		}
		if !running {
			writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "bridge belum dimulai"})
			return
		}
		next(w, r)
	}
}

func (a *App) startLocked(simulate bool) {
	a.mu.Lock()
	a.running = true
	a.simulate = simulate
	a.pairingCode = pairingCode()
	a.pairingExpires = time.Now().Add(10 * time.Minute)
	if simulate {
		a.databaseStatus = "Mode simulasi eksplisit"
		a.diagnostic = "Data simulasi untuk pengujian, bukan Smart Billing nyata."
		a.schemaRecognized = false
	} else {
		a.databaseStatus = "Mencari Smart Billing/SQL Server..."
		a.diagnostic = ""
	}
	a.mu.Unlock()
	a.logf("Bridge dimulai, mode simulasi=%v", simulate)
	if !simulate {
		go a.discoverSQL(context.Background())
	}
}

func (a *App) status() Status {
	a.mu.Lock()
	defer a.mu.Unlock()
	devices := append([]Device(nil), a.config.Devices...)
	for i := range devices {
		devices[i].TokenHash = ""
	}
	hosts := networkCandidates()
	st := Status{
		Running: a.running, Simulate: a.simulate, BridgeID: a.config.BridgeID,
		Name: a.config.Name, Host: hosts[0].IP, Hosts: hosts, SQLInstances: append([]SQLInstanceInfo(nil), a.sqlInstances...), Port: a.config.Port,
		SmartBillingFound: a.smartBillingFound, DatabaseStatus: a.databaseStatus,
		SchemaRecognized: a.schemaRecognized, Diagnostic: a.diagnostic,
		Devices: devices, Logs: append([]string(nil), a.logs...), AutoStart: a.config.AutoStart,
		RelayConfigured: a.relayConfigured(), RelayStatus: a.relayStatus,
	}
	if a.running && time.Now().Before(a.pairingExpires) {
		st.PairingCode = a.pairingCode
		st.PairingExpiresAt = a.pairingExpires.Format(time.RFC3339)
	}
	return st
}

func (a *App) pairingPayload() string { return a.pairingPayloadFor("") }

func (a *App) pairingPayloadFor(selectedHost string) string {
	st := a.status()
	hosts := []string{}
	if selectedHost != "" {
		hosts = append(hosts, selectedHost)
	}
	for _, h := range st.Hosts {
		if h.IP != selectedHost {
			hosts = append(hosts, h.IP)
		}
	}
	q := url.Values{}
	q.Set("v", "2")
	q.Set("host", hosts[0])
	q.Set("hosts", strings.Join(hosts, ","))
	q.Set("port", strconv.Itoa(st.Port))
	q.Set("code", st.PairingCode)
	q.Set("bridge", st.BridgeID)
	q.Set("name", st.Name)
	if a.relayConfigured() {
		q.Set("relay", a.config.RelayURL)
		q.Set("relayKey", a.config.RelayAnonKey)
	}
	return "warnetku://pair?" + q.Encode()
}

func (a *App) handleHealth(w http.ResponseWriter, r *http.Request) {
	if !isLANRequest(r.RemoteAddr) {
		writeJSON(w, http.StatusForbidden, map[string]string{"error": "hanya jaringan lokal"})
		return
	}
	st := a.status()
	writeJSON(w, http.StatusOK, map[string]any{
		"ok": true, "version": Version, "bridgeId": st.BridgeID, "name": st.Name,
		"running": st.Running, "simulate": st.Simulate, "readOnly": true,
	})
}

func (a *App) handlePair(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost || !isLANRequest(r.RemoteAddr) {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "pairing tidak valid"})
		return
	}
	var body struct {
		Code       string `json:"code"`
		DeviceName string `json:"deviceName"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "data pairing rusak"})
		return
	}
	host, _, _ := net.SplitHostPort(r.RemoteAddr)
	now := time.Now()
	a.mu.Lock()
	attempts := a.pairAttempts[host][:0]
	for _, at := range a.pairAttempts[host] {
		if now.Sub(at) < time.Minute {
			attempts = append(attempts, at)
		}
	}
	attempts = append(attempts, now)
	a.pairAttempts[host] = attempts
	if len(attempts) > 8 {
		a.mu.Unlock()
		writeJSON(w, http.StatusTooManyRequests, map[string]string{"error": "terlalu banyak percobaan pairing"})
		return
	}
	if !a.running {
		a.mu.Unlock()
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "bridge belum dimulai, klik Mulai di PC counter"})
		return
	}
	if body.Code == "" || body.Code != a.pairingCode || now.After(a.pairingExpires) {
		a.mu.Unlock()
		writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "kode pairing salah atau kedaluwarsa, scan QR terbaru"})
		return
	}
	token := randomHex(32)
	device := Device{
		ID: randomHex(8), Name: firstNonEmpty(body.DeviceName, "Otozuku"),
		TokenHash: hashToken(token), CreatedAt: now, LastSeen: now,
	}
	a.config.Devices = append(a.config.Devices, device)
	// One QR/code pairs one device, then rotate immediately.
	a.pairingCode = pairingCode()
	a.pairingExpires = now.Add(10 * time.Minute)
	_ = a.saveConfigLocked()
	a.mu.Unlock()
	a.logf("Perangkat %s berhasil pairing", device.Name)
	go a.relayRegisterDevice(context.Background(), device.TokenHash)
	writeJSON(w, http.StatusOK, map[string]any{
		"token": token, "deviceId": device.ID, "bridgeId": a.config.BridgeID,
		"bridgeName": a.config.Name, "version": Version, "readOnly": true,
		"relayUrl": a.config.RelayURL, "relayKey": a.config.RelayAnonKey,
	})
}

func (a *App) snapshot(ctx context.Context) Snapshot {
	a.mu.Lock()
	simulate := a.simulate
	a.mu.Unlock()
	if simulate {
		snap := a.simulationSnapshotLocked()
		internet := a.internetSnapshot()
		snap.Internet = &internet
		return snap
	}
	snap, _ := a.sqlSnapshot(ctx)
	snap.Health = healthFromPCs(snap.PCs)
	internet := a.internetSnapshot()
	snap.Internet = &internet
	snap.CommandsEnabled = snap.Source == "smart_billing" &&
		snap.SchemaRecognized && a.config.CommandsVerified
	snap.ReadOnly = !snap.CommandsEnabled
	return snap
}

func (a *App) handleSnapshot(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, a.snapshot(r.Context()))
}

func (a *App) handleEvents(w http.ResponseWriter, r *http.Request) {
	flusher, ok := w.(http.Flusher)
	if !ok {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "stream tidak didukung"})
		return
	}
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-cache")
	ticker := time.NewTicker(3 * time.Second)
	defer ticker.Stop()
	for {
		data, _ := json.Marshal(a.snapshot(r.Context()))
		fmt.Fprintf(w, "event: snapshot\ndata: %s\n\n", data)
		flusher.Flush()
		select {
		case <-r.Context().Done():
			return
		case <-ticker.C:
		}
	}
}

func (a *App) diagnostics() Diagnostics {
	a.mu.Lock()
	defer a.mu.Unlock()
	notes := []string{
		"Diagnostik hanya metadata tabel/kolom, tanpa isi data pelanggan.",
		"Bridge read-only dan tidak mengubah database Smart Billing.",
	}
	if a.diagnostic != "" {
		notes = append(notes, a.diagnostic)
	}
	return Diagnostics{
		BridgeVersion: Version, GeneratedAt: time.Now().Format(time.RFC3339),
		Database: a.database, Status: a.databaseStatus, Mapping: a.mapping,
		Tables: append([]TableSchema(nil), a.tables...), Notes: notes,
	}
}

func (a *App) handleDiagnostics(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, a.diagnostics())
}

func (a *App) handleAdminStatus(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminStart(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "POST saja"})
		return
	}
	a.startLocked(false)
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminStop(w http.ResponseWriter, r *http.Request) {
	a.mu.Lock()
	a.running = false
	a.pairingCode = ""
	a.databaseStatus = "Berhenti"
	a.mu.Unlock()
	a.logf("Bridge dihentikan dari halaman lokal")
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminSimulate(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Enabled bool `json:"enabled"`
	}
	_ = json.NewDecoder(r.Body).Decode(&body)
	if body.Enabled {
		a.startLocked(true)
	} else {
		a.startLocked(false)
	}
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminCredentials(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Host     string  `json:"host"`
		Port     int     `json:"port"`
		Instance string  `json:"instance"`
		Database string  `json:"database"`
		User     string  `json:"user"`
		Password string  `json:"password"`
		Mapping  Mapping `json:"mapping"`
		RelayURL string  `json:"relayUrl"`
		RelayKey string  `json:"relayKey"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 65536)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "data kredensial rusak"})
		return
	}
	a.mu.Lock()
	a.config.SQLHost = strings.TrimSpace(body.Host)
	a.config.SQLPort = body.Port
	a.config.SQLInstance = strings.TrimSpace(body.Instance)
	a.config.Database = strings.TrimSpace(body.Database)
	a.config.SQLUser = strings.TrimSpace(body.User)
	a.config.Mapping = body.Mapping
	if body.RelayURL != "" || body.RelayKey != "" {
		a.config.RelayURL = strings.TrimSpace(body.RelayURL)
		a.config.RelayAnonKey = strings.TrimSpace(body.RelayKey)
	}
	if body.Password != "" {
		encrypted, err := encryptSecret(body.Password)
		if err != nil {
			a.mu.Unlock()
			writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "kredensial tidak dapat disimpan aman"})
			return
		}
		a.config.EncryptedPassword = encrypted
	}
	_ = a.saveConfigLocked()
	a.mu.Unlock()
	a.logf("Pengaturan SQL read-only diperbarui")
	a.startLocked(false)
	if a.relayConfigured() {
		go func() {
			_ = a.relayPublish(context.Background())
			for _, d := range a.config.Devices {
				a.relayRegisterDevice(context.Background(), d.TokenHash)
			}
		}()
	}
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminDiagnostics(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Content-Disposition", "attachment; filename=warnetku-bridge-diagnostics.json")
	writeJSON(w, http.StatusOK, a.diagnostics())
}

func (a *App) handleAdminRevoke(w http.ResponseWriter, r *http.Request) {
	var body struct {
		DeviceID string `json:"deviceId"`
	}
	_ = json.NewDecoder(r.Body).Decode(&body)
	a.mu.Lock()
	kept := a.config.Devices[:0]
	for _, d := range a.config.Devices {
		if body.DeviceID == "" || d.ID != body.DeviceID {
			if body.DeviceID != "" {
				kept = append(kept, d)
			}
		}
	}
	if body.DeviceID == "" {
		a.config.Devices = nil
	} else {
		a.config.Devices = kept
	}
	_ = a.saveConfigLocked()
	a.mu.Unlock()
	if body.DeviceID == "" {
		go a.relayRevokeDevices(context.Background())
	}
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminAutoStart(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Enabled bool `json:"enabled"`
	}
	_ = json.NewDecoder(r.Body).Decode(&body)
	if err := setAutoStart(body.Enabled); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": err.Error()})
		return
	}
	a.mu.Lock()
	a.config.AutoStart = body.Enabled
	_ = a.saveConfigLocked()
	a.mu.Unlock()
	writeJSON(w, http.StatusOK, a.status())
}

func (a *App) handleAdminFirewall(w http.ResponseWriter, r *http.Request) {
	if err := requestFirewall(a.config.Port); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"message": "Permintaan izin Windows Firewall dibuka"})
}

func (a *App) handleQR(w http.ResponseWriter, r *http.Request) {
	st := a.status()
	if !st.Running || st.PairingCode == "" {
		writeJSON(w, http.StatusConflict, map[string]string{"error": "klik Mulai dulu"})
		return
	}
	selected := r.URL.Query().Get("host")
	valid := selected == ""
	for _, h := range st.Hosts {
		if h.IP == selected {
			valid = true
		}
	}
	if !valid {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "host tidak dikenal"})
		return
	}
	png, err := qrcode.Encode(a.pairingPayloadFor(selected), qrcode.Medium, 512)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": "QR gagal dibuat"})
		return
	}
	w.Header().Set("Content-Type", "image/png")
	_, _ = w.Write(png)
}

func (a *App) runUDPDiscovery() {
	addr := &net.UDPAddr{IP: net.IPv4zero, Port: 8766}
	conn, err := net.ListenUDP("udp4", addr)
	if err != nil {
		a.logf("Discovery LAN tidak aktif: %v", err)
		return
	}
	a.udpConn = conn
	buf := make([]byte, 512)
	for {
		n, remote, err := conn.ReadFromUDP(buf)
		if err != nil {
			return
		}
		if strings.TrimSpace(string(buf[:n])) != "WARNETKU_DISCOVER_V1" || !isLANRequest(remote.String()) {
			continue
		}
		st := a.status()
		payload, _ := json.Marshal(map[string]any{
			"type": "warnetku-bridge", "version": Version, "bridgeId": st.BridgeID,
			"name": st.Name, "host": st.Host, "hosts": st.Hosts, "port": st.Port, "running": st.Running,
		})
		_, _ = conn.WriteToUDP(payload, remote)
	}
}

func simulationSnapshot(config Config) Snapshot {
	now := time.Now()
	pcs := defaultPCs()
	for i := range pcs {
		pcs[i].Status = "free"
		pcs[i].IP = fmt.Sprintf("192.168.1.%d", 101+i)
	}
	active := []struct {
		idx int
		pkg string
		min int
		amt int64
	}{{0, "1 jam", 42, 3000}, {2, "2 jam", 87, 5000}, {5, "1 jam", 4, 3000}}
	for _, item := range active {
		end := now.Add(time.Duration(item.min) * time.Minute)
		pcs[item.idx].Status = "active"
		pcs[item.idx].PackageName = item.pkg
		pcs[item.idx].StartedAt = end.Add(-time.Hour).Format(time.RFC3339)
		pcs[item.idx].EndsAt = end.Format(time.RFC3339)
		pcs[item.idx].RemainingSeconds = int64(time.Until(end).Seconds())
		pcs[item.idx].Amount = item.amt
	}
	return Snapshot{
		BridgeVersion: Version, BridgeID: config.BridgeID, BridgeName: config.Name,
		Source: "simulation", SmartBillingFound: false,
		DatabaseStatus: "Mode simulasi eksplisit", SchemaRecognized: false,
		Diagnostic: "Data simulasi untuk pengujian, bukan Smart Billing nyata.",
		PCs:        pcs, ActiveSessions: len(active), TransactionsToday: 18,
		RevenueToday: 64000, Timestamp: now.Format(time.RFC3339), ReadOnly: true,
	}
}
