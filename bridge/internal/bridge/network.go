package bridge

import (
	"net"
	"sort"
	"strings"
)

type interfaceAddress struct {
	Name string
	IP   net.IP
	Mask net.IPMask
	Up   bool
}

func scoreCandidate(name string, ip net.IP, defaultIP string) (int, string) {
	score := 0
	reasons := []string{}
	if ip.IsPrivate() {
		score += 50
		reasons = append(reasons, "IP privat LAN")
	} else {
		// Warnet billing LANs often use static non-RFC1918 ranges such as
		// 22.22.22.0/24. Keep them as candidates instead of rejecting them.
		score += 20
		reasons = append(reasons, "IP statis jaringan lokal")
	}
	if defaultIP != "" && ip.String() == defaultIP {
		score += 40
		reasons = append(reasons, "rute default aktif")
	}
	lower := strings.ToLower(name)
	for _, bad := range []string{"virtual", "vmware", "hyper-v", "vethernet", "docker", "wsl", "vpn", "tap", "tun", "tailscale", "zerotier", "loopback", "bluetooth"} {
		if strings.Contains(lower, bad) {
			score -= 45
			reasons = append(reasons, "adapter virtual/VPN")
			break
		}
	}
	for _, good := range []string{"ethernet", "wi-fi", "wifi", "wireless", "local area"} {
		if strings.Contains(lower, good) {
			score += 10
			reasons = append(reasons, "adapter fisik")
			break
		}
	}
	return score, strings.Join(reasons, ", ")
}

func rankCandidates(addrs []interfaceAddress, defaultIP string) []NetworkCandidate {
	seen := map[string]bool{}
	var out []NetworkCandidate
	for _, a := range addrs {
		ip4 := a.IP.To4()
		if !a.Up || ip4 == nil || ip4.IsLoopback() || ip4.IsLinkLocalUnicast() || ip4.IsMulticast() || ip4.IsUnspecified() {
			continue
		}
		if seen[ip4.String()] {
			continue
		}
		seen[ip4.String()] = true
		score, reason := scoreCandidate(a.Name, ip4, defaultIP)
		out = append(out, NetworkCandidate{IP: ip4.String(), Interface: a.Name, Score: score, Reason: reason})
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Score == out[j].Score {
			return out[i].IP < out[j].IP
		}
		return out[i].Score > out[j].Score
	})
	if len(out) == 0 {
		out = append(out, NetworkCandidate{IP: "127.0.0.1", Interface: "loopback", Reason: "tidak ada adapter LAN aktif"})
	}
	return out
}

func localInterfaceAddresses() []interfaceAddress {
	ifaces, err := net.Interfaces()
	if err != nil {
		return nil
	}
	var out []interfaceAddress
	for _, iface := range ifaces {
		addrs, _ := iface.Addrs()
		for _, addr := range addrs {
			switch v := addr.(type) {
			case *net.IPNet:
				out = append(out, interfaceAddress{Name: iface.Name, IP: v.IP, Mask: v.Mask, Up: iface.Flags&net.FlagUp != 0 && iface.Flags&net.FlagLoopback == 0})
			case *net.IPAddr:
				out = append(out, interfaceAddress{Name: iface.Name, IP: v.IP, Up: iface.Flags&net.FlagUp != 0 && iface.Flags&net.FlagLoopback == 0})
			}
		}
	}
	return out
}

func defaultRouteIP() string {
	conn, err := net.Dial("udp", "8.8.8.8:80")
	if err != nil {
		return ""
	}
	defer conn.Close()
	if addr, ok := conn.LocalAddr().(*net.UDPAddr); ok && addr.IP != nil {
		return addr.IP.String()
	}
	return ""
}

func networkCandidates() []NetworkCandidate {
	return rankCandidates(localInterfaceAddresses(), defaultRouteIP())
}

func lanIP() string { return networkCandidates()[0].IP }

func ipInLocalSubnet(ip net.IP, addrs []interfaceAddress) bool {
	ip4 := ip.To4()
	if ip4 == nil {
		return false
	}
	for _, a := range addrs {
		local := a.IP.To4()
		if !a.Up || local == nil || len(a.Mask) == 0 {
			continue
		}
		network := &net.IPNet{IP: local.Mask(a.Mask), Mask: a.Mask}
		if network.Contains(ip4) {
			return true
		}
	}
	return false
}

func isLANRequest(remote string) bool {
	host, _, err := net.SplitHostPort(remote)
	if err != nil {
		host = remote
	}
	ip := net.ParseIP(strings.Trim(host, "[]"))
	if ip == nil {
		return false
	}
	if ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast() {
		return true
	}
	// Accept non-RFC1918 static warnet LANs (e.g. 22.22.22.0/24) only when
	// the phone is in the same subnet as a counter-PC interface.
	return ipInLocalSubnet(ip, localInterfaceAddresses())
}
