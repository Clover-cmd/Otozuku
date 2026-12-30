package bridge

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestCommandLockedWhenLiveUnverified(t *testing.T) {
	app := &App{simulate: false}
	req := httptest.NewRequest(http.MethodPost, "/api/command",
		strings.NewReader(`{"command":"start","pc":"PC 1","minutes":60}`))
	rec := httptest.NewRecorder()
	app.handleCommand(rec, req)
	if rec.Code != http.StatusLocked {
		t.Fatalf("live belum terverifikasi harus 423, dapat %d", rec.Code)
	}
}

func TestSimCommandStartExtendStop(t *testing.T) {
	app := &App{simulate: true}
	for _, body := range []string{
		`{"command":"start","pc":"PC 2","minutes":60}`,
		`{"command":"extend","pc":"PC 2","minutes":60}`,
		`{"command":"lock","pc":"PC 2"}`,
		`{"command":"move","pc":"PC 2","targetPc":"PC 4"}`,
		`{"command":"stop","pc":"PC 4"}`,
	} {
		req := httptest.NewRequest(http.MethodPost, "/api/command", strings.NewReader(body))
		rec := httptest.NewRecorder()
		app.handleCommand(rec, req)
		if rec.Code != http.StatusOK {
			t.Fatalf("%s gagal: %d %s", body, rec.Code, rec.Body.String())
		}
	}
	snap := app.simulationSnapshotLocked()
	if !snap.CommandsEnabled || len(snap.Health) != 7 {
		t.Fatalf("snapshot simulasi harus commandsEnabled + health 7 PC")
	}
	if snap.Health[0].TemperatureC != -1 {
		t.Fatalf("suhu belum terbaca harus -1, bukan karangan")
	}
}
