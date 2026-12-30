package bridge

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"time"
)

// healthFromPCs melaporkan yang benar-benar diketahui Bridge. Suhu, RAM,
// storage, dan uptime PC pelanggan tidak dapat dibaca Bridge dari PC kasir
// tanpa agent di tiap PC, jadi nilainya -1 (belum terbaca), bukan karangan.
func healthFromPCs(pcs []PCStatus) []PCHealth {
	now := time.Now().Format(time.RFC3339)
	health := make([]PCHealth, 0, len(pcs))
	for _, pc := range pcs {
		health = append(health, PCHealth{
			PCID: pc.ID, Name: pc.Name,
			Online:        pc.Status != "offline" && pc.Status != "unknown",
			TemperatureC:  -1,
			RAMPercent:    -1,
			StorageFreeGB: -1,
			UptimeHours:   -1,
			LastSeen:      now,
		})
	}
	return health
}

func (a *App) simulationSnapshotLocked() Snapshot {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.simPCs == nil {
		a.simPCs = simulationSnapshot(a.config).PCs
	}
	now := time.Now()
	pcs := make([]PCStatus, len(a.simPCs))
	copy(pcs, a.simPCs)
	active := 0
	for i := range pcs {
		if pcs[i].Status == "active" {
			active++
			if end, err := time.Parse(time.RFC3339, pcs[i].EndsAt); err == nil {
				pcs[i].RemainingSeconds = int64(time.Until(end).Seconds())
				if pcs[i].RemainingSeconds < 0 {
					pcs[i].RemainingSeconds = 0
				}
			}
		}
	}
	return Snapshot{
		BridgeVersion: Version, BridgeID: a.config.BridgeID, BridgeName: a.config.Name,
		Source: "simulation", SmartBillingFound: false,
		DatabaseStatus: "Mode simulasi eksplisit", SchemaRecognized: false,
		Diagnostic:        "Data simulasi untuk pengujian, bukan Smart Billing nyata.",
		PCs:               pcs,
		ActiveSessions:    active,
		TransactionsToday: 18,
		RevenueToday:      64000,
		Timestamp:         now.Format(time.RFC3339),
		ReadOnly:          false,
		CommandsEnabled:   true,
		Health:            healthFromPCs(pcs),
	}
}

// handleCommand adalah gerbang perintah kontrol PC dari HP.
//
//   - Mode simulasi: perintah diterapkan ke data simulasi saja.
//   - Live: ditolak 423 sampai koneksi dan skema Smart Billing diverifikasi
//     manual di PC kasir (config.CommandsVerified). Bridge tidak pernah
//     menulis ke database Smart Billing yang belum terbukti skemanya.
func (a *App) handleCommand(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "POST saja"})
		return
	}
	var body CommandRequest
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16384)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "perintah rusak"})
		return
	}
	command := strings.ToLower(strings.TrimSpace(body.Command))
	switch command {
	case "start", "extend", "stop", "move", "lock":
	default:
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "perintah tidak dikenal"})
		return
	}
	if body.Minutes < 0 || body.Minutes > 24*60 {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "durasi tidak valid"})
		return
	}

	a.mu.Lock()
	simulate := a.simulate
	verified := a.config.CommandsVerified
	a.mu.Unlock()

	if !simulate {
		if !verified {
			writeJSON(w, http.StatusLocked, map[string]string{
				"error": "Kontrol live terkunci: database dan skema Smart Billing " +
					"belum terverifikasi di PC kasir. Bridge tetap read-only.",
			})
			return
		}
		// Bahkan setelah verifikasi manual, penulisan SQL Smart Billing
		// belum diimplementasikan; jangan pura-pura berhasil.
		writeJSON(w, http.StatusNotImplemented, map[string]string{
			"error": "Skema terverifikasi, tetapi penulisan perintah ke Smart Billing " +
				"belum diimplementasikan di Bridge ini.",
		})
		return
	}

	message, err := a.applySimCommand(command, body)
	if err != nil {
		writeJSON(w, http.StatusConflict, map[string]string{"error": err.Error()})
		return
	}
	a.logf("Perintah simulasi %s %s", command, body.PC)
	writeJSON(w, http.StatusOK, map[string]any{
		"ok": true, "simulated": true, "message": message,
	})
}

func (a *App) applySimCommand(command string, body CommandRequest) (string, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.simPCs == nil {
		a.simPCs = simulationSnapshot(a.config).PCs
	}
	find := func(name string) int {
		for i := range a.simPCs {
			if strings.EqualFold(a.simPCs[i].Name, name) ||
				a.simPCs[i].ID == name {
				return i
			}
		}
		return -1
	}
	idx := find(body.PC)
	if idx < 0 {
		return "", fmt.Errorf("PC %s tidak ditemukan di simulasi", body.PC)
	}
	pc := &a.simPCs[idx]
	now := time.Now()
	minutes := body.Minutes
	if minutes == 0 {
		minutes = 60
	}
	switch command {
	case "start":
		if pc.Status == "active" {
			return "", fmt.Errorf("%s sedang dipakai di simulasi", pc.Name)
		}
		end := now.Add(time.Duration(minutes) * time.Minute)
		pc.Status = "active"
		pc.PackageName = fmt.Sprintf("%d jam", minutes/60)
		pc.StartedAt = now.Format(time.RFC3339)
		pc.EndsAt = end.Format(time.RFC3339)
		pc.RemainingSeconds = int64(minutes * 60)
		if minutes <= 60 {
			pc.Amount = 3000
		} else {
			pc.Amount = 5000
		}
		return fmt.Sprintf("Simulasi: %s dimulai %d menit.", pc.Name, minutes), nil
	case "extend":
		if pc.Status != "active" {
			return "", fmt.Errorf("%s tidak aktif di simulasi", pc.Name)
		}
		end, _ := time.Parse(time.RFC3339, pc.EndsAt)
		if end.Before(now) {
			end = now
		}
		end = end.Add(time.Duration(minutes) * time.Minute)
		pc.EndsAt = end.Format(time.RFC3339)
		pc.RemainingSeconds = int64(time.Until(end).Seconds())
		if minutes <= 60 {
			pc.Amount += 3000
		} else {
			pc.Amount += 5000
		}
		return fmt.Sprintf("Simulasi: %s ditambah %d menit.", pc.Name, minutes), nil
	case "stop":
		pc.Status = "free"
		pc.PackageName = ""
		pc.StartedAt = ""
		pc.EndsAt = ""
		pc.RemainingSeconds = 0
		pc.Amount = 0
		return fmt.Sprintf("Simulasi: %s dihentikan.", pc.Name), nil
	case "move":
		target := find(body.TargetPC)
		if target < 0 {
			return "", fmt.Errorf("PC tujuan %s tidak ditemukan", body.TargetPC)
		}
		if a.simPCs[target].Status == "active" {
			return "", fmt.Errorf("%s sedang dipakai di simulasi", a.simPCs[target].Name)
		}
		moved := *pc
		moved.ID = a.simPCs[target].ID
		moved.Name = a.simPCs[target].Name
		moved.IP = a.simPCs[target].IP
		a.simPCs[target] = moved
		pc.Status = "free"
		pc.PackageName = ""
		pc.StartedAt = ""
		pc.EndsAt = ""
		pc.RemainingSeconds = 0
		pc.Amount = 0
		return fmt.Sprintf("Simulasi: sesi dipindah ke %s.", moved.Name), nil
	case "lock":
		return fmt.Sprintf("Simulasi: layar %s dikunci.", pc.Name), nil
	}
	return "", fmt.Errorf("perintah tidak dikenal")
}
