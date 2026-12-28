//go:build windows

package bridge

import (
	"os/exec"
	"strings"

	"golang.org/x/sys/windows/registry"
)

func regString(root registry.Key, path, name string) string {
	key, err := registry.OpenKey(root, path, registry.QUERY_VALUE)
	if err != nil {
		return ""
	}
	defer key.Close()
	value, _, err := key.GetStringValue(name)
	if err != nil {
		return ""
	}
	return value
}

func regDWord(root registry.Key, path, name string) (uint32, bool) {
	key, err := registry.OpenKey(root, path, registry.QUERY_VALUE)
	if err != nil {
		return 0, false
	}
	defer key.Close()
	value, _, err := key.GetIntegerValue(name)
	if err != nil {
		return 0, false
	}
	return uint32(value), true
}

func discoverSQLInstancesWindows() []SQLInstanceInfo {
	seen := map[string]bool{}
	var out []SQLInstanceInfo
	bases := []string{
		`SOFTWARE\Microsoft\Microsoft SQL Server`,
		`SOFTWARE\WOW6432Node\Microsoft\Microsoft SQL Server`,
	}
	for _, base := range bases {
		key, err := registry.OpenKey(registry.LOCAL_MACHINE, base+`\Instance Names\SQL`, registry.QUERY_VALUE)
		if err != nil {
			continue
		}
		names, _ := key.ReadValueNames(-1)
		for _, name := range names {
			id, _, err := key.GetStringValue(name)
			if err != nil || seen[strings.ToUpper(name)] {
				continue
			}
			seen[strings.ToUpper(name)] = true
			info := SQLInstanceInfo{Name: name, RegistryID: id, ServiceName: serviceNameForInstance(name)}
			tcpBase := base + `\` + id + `\MSSQLServer\SuperSocketNetLib\Tcp`
			if enabled, ok := regDWord(registry.LOCAL_MACHINE, tcpBase, "Enabled"); ok {
				v := enabled != 0
				info.TCPEnabled = &v
			}
			info.StaticPort = parsePort(regString(registry.LOCAL_MACHINE, tcpBase+`\IPAll`, "TcpPort"))
			info.DynamicPort = parsePort(regString(registry.LOCAL_MACHINE, tcpBase+`\IPAll`, "TcpDynamicPorts"))
			if info.StaticPort == 0 {
				info.StaticPort = parsePort(regString(registry.LOCAL_MACHINE, tcpBase, "TcpPort"))
			}
			if info.DynamicPort == 0 {
				info.DynamicPort = parsePort(regString(registry.LOCAL_MACHINE, tcpBase, "TcpDynamicPorts"))
			}
			if output, err := exec.Command("sc.exe", "query", info.ServiceName).Output(); err == nil {
				info.ServiceState = parseServiceState(string(output))
			}
			out = append(out, info)
		}
		key.Close()
	}
	// Fallback: services present without Instance Names entries.
	for _, svc := range []string{"MSSQLSERVER", "MSSQL$SQLEXPRESS"} {
		name := "MSSQLSERVER"
		if strings.Contains(svc, "$") {
			name = strings.SplitN(svc, "$", 2)[1]
		}
		if seen[strings.ToUpper(name)] {
			continue
		}
		if output, err := exec.Command("sc.exe", "query", svc).Output(); err == nil {
			if state := parseServiceState(string(output)); state != "" {
				seen[strings.ToUpper(name)] = true
				out = append(out, SQLInstanceInfo{Name: name, ServiceName: svc, ServiceState: state})
			}
		}
	}
	return out
}
