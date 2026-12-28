//go:build !windows

package bridge

import (
	"encoding/base64"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
)

func detectSmartBillingInstall() bool { return false }

func encryptSecret(plain string) (string, error) {
	// Non-Windows builds are for development/simulation. The file is 0600.
	return "dev:" + base64.StdEncoding.EncodeToString([]byte(plain)), nil
}

func decryptSecret(encoded string) (string, error) {
	if !strings.HasPrefix(encoded, "dev:") {
		return "", fmt.Errorf("kredensial dibuat di Windows dan hanya dapat dibuka di PC tersebut")
	}
	raw, err := base64.StdEncoding.DecodeString(strings.TrimPrefix(encoded, "dev:"))
	return string(raw), err
}

func openBrowser(url string) { _ = exec.Command("xdg-open", url).Start() }
func setAutoStart(enabled bool) error {
	return fmt.Errorf("auto-start hanya tersedia di Windows")
}
func requestFirewall(port int) error {
	return fmt.Errorf("firewall helper hanya tersedia di Windows")
}
func executableDir() string {
	exe, err := os.Executable()
	if err != nil {
		return "."
	}
	return filepath.Dir(exe)
}

func discoverSQLInstances() []SQLInstanceInfo { return nil }
