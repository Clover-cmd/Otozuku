package bridge

import (
	"os"
	"sort"
	"strconv"
	"strings"
)

// parseServiceState parses `sc.exe query <service>` output.
func parseServiceState(output string) string {
	for _, line := range strings.Split(output, "\n") {
		upper := strings.ToUpper(line)
		if strings.Contains(upper, "STATE") {
			switch {
			case strings.Contains(upper, "RUNNING"):
				return "running"
			case strings.Contains(upper, "STOPPED"):
				return "stopped"
			case strings.Contains(upper, "START_PENDING"):
				return "starting"
			case strings.Contains(upper, "STOP_PENDING"):
				return "stopping"
			}
		}
	}
	return ""
}

func serviceNameForInstance(name string) string {
	if name == "" || strings.EqualFold(name, "MSSQLSERVER") {
		return "MSSQLSERVER"
	}
	return "MSSQL$" + strings.ToUpper(name)
}

func parsePort(value string) int {
	value = strings.TrimSpace(strings.Split(value, ",")[0])
	p, err := strconv.Atoi(value)
	if err != nil || p < 1 || p > 65535 {
		return 0
	}
	return p
}

// sqlTargetsForInstances builds read-only connection candidates from registry
// instance data. Known static/dynamic ports are tried directly; named
// instances without a known port are resolved through SQL Browser by the
// driver (instance parameter, no forced 1433).
func sqlTargetsForInstances(instances []SQLInstanceInfo, hostname string) []sqlTarget {
	hosts := []string{"127.0.0.1", "localhost"}
	if hostname != "" {
		hosts = append(hosts, hostname)
	}
	var out []sqlTarget
	seen := map[string]bool{}
	add := func(t sqlTarget) {
		key := t.Host + "|" + strconv.Itoa(t.Port) + "|" + strings.ToUpper(t.Instance)
		if !seen[key] {
			seen[key] = true
			out = append(out, t)
		}
	}
	sorted := append([]SQLInstanceInfo(nil), instances...)
	sort.Slice(sorted, func(i, j int) bool {
		// Running services and known ports first.
		score := func(in SQLInstanceInfo) int {
			s := 0
			if in.ServiceState == "running" {
				s += 4
			}
			if in.StaticPort != 0 || in.DynamicPort != 0 {
				s += 2
			}
			if in.TCPEnabled != nil && *in.TCPEnabled {
				s += 1
			}
			return s
		}
		return score(sorted[i]) > score(sorted[j])
	})
	for _, in := range sorted {
		ports := []int{}
		if in.StaticPort != 0 {
			ports = append(ports, in.StaticPort)
		}
		if in.DynamicPort != 0 && in.DynamicPort != in.StaticPort {
			ports = append(ports, in.DynamicPort)
		}
		for _, host := range hosts {
			for _, port := range ports {
				add(sqlTarget{Host: host, Port: port})
			}
		}
		if len(ports) == 0 {
			for _, host := range hosts {
				if strings.EqualFold(in.Name, "MSSQLSERVER") || in.Name == "" {
					add(sqlTarget{Host: host, Port: 1433})
				} else {
					add(sqlTarget{Host: host, Port: 0, Instance: in.Name})
				}
			}
		}
	}
	return out
}

func defaultSQLTargets(hostname string) []sqlTarget {
	hosts := []string{"127.0.0.1", "localhost"}
	if hostname != "" {
		hosts = append(hosts, hostname)
	}
	var out []sqlTarget
	for _, host := range hosts {
		out = append(out,
			sqlTarget{Host: host, Port: 1433},
			sqlTarget{Host: host, Port: 0, Instance: "SQLEXPRESS"},
		)
	}
	return out
}

func classifySQLError(err error) string {
	if err == nil {
		return ""
	}
	msg := strings.ToLower(err.Error())
	switch {
	case strings.Contains(msg, "login failed"), strings.Contains(msg, "password"), strings.Contains(msg, "18456"):
		return "login ditolak: isi user/password SQL read-only di bridge"
	case strings.Contains(msg, "actively refused"), strings.Contains(msg, "connection refused"):
		return "port ditolak: service SQL berhenti, TCP/IP nonaktif, atau port instance berbeda"
	case strings.Contains(msg, "timeout"), strings.Contains(msg, "deadline"):
		return "timeout: SQL Browser/service tidak merespons"
	case strings.Contains(msg, "no such host"), strings.Contains(msg, "server does not exist"):
		return "instance/host tidak ditemukan"
	default:
		return err.Error()
	}
}

func sqlDiagnostic(instances []SQLInstanceInfo, smartBillingFound bool) string {
	for _, in := range instances {
		if in.ServiceState == "stopped" {
			return "Service SQL Server " + in.ServiceName + " terdeteksi tetapi berhenti. Nyalakan service tersebut di Windows Services, lalu klik Mulai lagi. Bridge tidak mengubah konfigurasi SQL."
		}
	}
	for _, in := range instances {
		if in.TCPEnabled != nil && !*in.TCPEnabled {
			return "Instance SQL Server " + in.Name + " terdeteksi tetapi protokol TCP/IP nonaktif. Aktifkan TCP/IP di SQL Server Configuration Manager dan restart service SQL, lalu klik Mulai lagi. Bridge tidak mengubah konfigurasi SQL."
		}
	}
	if len(instances) > 0 {
		names := []string{}
		for _, in := range instances {
			names = append(names, in.Name)
		}
		return "Instance SQL Server terdeteksi (" + strings.Join(names, ", ") + ") tetapi database belum dapat dibuka. Periksa log percobaan di bawah; bila login ditolak, isi kredensial SQL read-only di bridge."
	}
	if smartBillingFound {
		return "Instalasi Smart Billing terdeteksi, tetapi instance SQL Server tidak ditemukan di registry/service Windows. Pastikan bridge dijalankan di PC counter/server Smart Billing, bukan PC client."
	}
	return "Smart Billing/SQL Server lokal belum terdeteksi. Pastikan bridge dijalankan di PC counter dan SQL Server berjalan."
}

func machineHostname() string {
	host, _ := os.Hostname()
	return host
}
